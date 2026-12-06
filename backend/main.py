import json
import os
import sys
import secrets
from datetime import datetime, timedelta
import psycopg2
from psycopg2.extras import RealDictCursor
from werkzeug.security import check_password_hash
from flask import Flask, Blueprint, request, jsonify, g, Response
from flask_cors import CORS
import dotenv
import markdown

base_dir = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, base_dir)
os.chdir(base_dir)

env_path = os.path.join(base_dir, "backend.env")
if os.path.exists(env_path):
    dotenv.load_dotenv(env_path)
else:
    dotenv.load_dotenv()

DATABASE_URL = os.getenv("DATABASE_URL")
MOD_PANEL_PASSWORD = os.getenv("MOD_PANEL_PASSWORD") or os.getenv("ADMIN_PASSWORD") or ""

json_path = os.path.join(base_dir, "backend.json")
with open(json_path, "r") as f:
    modules_flags = json.load(f)
root_flags = modules_flags["modules-flags"]

from mentions import mentions_bp
if root_flags["feeds-slots"]:
    from feeds_slots import feeds_slots_bp
if root_flags["twitter"]:
    from twitter_federation.posts import twitter_bp
if root_flags["threads"]:
    from threads_federation.app import threads_bp
if root_flags["communities"]:
    from community import community_bp
if root_flags["reddit-federation"]:
    from reddit_federation.posts import post_bp as reddit_post_bp
if root_flags["mastodon-federation"]:
    from mastodon_federation.posts import post_bp as mastodon_post_bp
if root_flags["bluesky-federation"]:
    from bluesky_federation.posts import post_bp as bluesky_post_bp
if root_flags["post"]:
    from post import post_bp
if root_flags["chat"]:
    from chat import chat_bp
if root_flags["bookmarks"]:
    from bookmarks import bookmarks_bp
if root_flags["poll"]:
    from poll import poll_bp

tos_content = ""
if root_flags.get("automoderator"):
    import threading
    import time
    from pathlib import Path
    BASE_DIR = Path(__file__).resolve().parent.parent
    AUTOMOD_DIR = BASE_DIR / "bots" / "Automoderator"
    SDK_DIR = BASE_DIR / "SDKs" / "linkaBotsSdk"
    for path_to_add in [AUTOMOD_DIR, SDK_DIR, BASE_DIR]:
        if path_to_add.exists() and str(path_to_add) not in sys.path:
            sys.path.insert(0, str(path_to_add))
    TOS_PATH = AUTOMOD_DIR / "terms_of_service.txt"
    if TOS_PATH.exists():
        with open(TOS_PATH, "r", encoding="utf-8") as f:
            tos_content = f.read()
    import AutoModerator
    def start_automod_loop():
        time.sleep(5)
        print("[AutoMod] Daemon iniciado. Rodando varredura a cada 2 minutos...")
        try:
            AutoModerator.main()
        except Exception as e:
            print(f"[AutoMod Error] Falha na execução da thread: {e}")
    threading.Thread(target=start_automod_loop, daemon=True).start()

if root_flags["friends"]:
    from friends import friends_bp
from login import login_bp
if root_flags["profiles"]:
    from profiles import profile_bp
if root_flags["search"]:
    from search import search_bp
if root_flags["status"]:
    from status import status_bp
from meta import meta_bp
from invites import invites_bp
if root_flags["chat_global"]:
    from chat_global import chat_global_bp
if root_flags["federations"]:
    from federations import federations_bp
if root_flags["notifications"]:
    from notifications import notifications_blueprint
if root_flags["images"]:
    from images import image_bp
if root_flags["federation_index"]:
    from federation_index import federation_index_bp
if root_flags["sincronizer"]:
    from sincronizer import sincronizer_bp
if root_flags["themes"]:
    from themes import theme_bp
from chat_group import chat_group_bp

app = Flask(__name__)

def get_db():
    conn = psycopg2.connect(DATABASE_URL, cursor_factory=RealDictCursor)
    return conn

def init_tables():
    conn = get_db()
    cur = conn.cursor()
    cur.execute("""
        CREATE TABLE IF NOT EXISTS tokens (
            username TEXT,
            token TEXT,
            emission_date TEXT,
            expire_date TEXT,
            ip_address TEXT,
            device_uuid TEXT
        );
    """)
    cur.execute("ALTER TABLE tokens ADD COLUMN IF NOT EXISTS ip_address TEXT;")
    cur.execute("ALTER TABLE tokens ADD COLUMN IF NOT EXISTS device_uuid TEXT;")
    cur.execute("""
        CREATE INDEX IF NOT EXISTS idx_tokens_token ON tokens(token);
    """)
    cur.execute("""
        CREATE TABLE IF NOT EXISTS banned (
            id SERIAL PRIMARY KEY,
            username TEXT UNIQUE,
            ip_address TEXT,
            device_uuid TEXT,
            time TEXT,
            reason TEXT,
            is_permanent BOOLEAN DEFAULT FALSE,
            expires_at TEXT,
            violation_links TEXT DEFAULT '[]',
            evidence_images TEXT DEFAULT '[]'
        );
    """)
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS id SERIAL;")
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS ip_address TEXT;")
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS device_uuid TEXT;")
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS is_permanent BOOLEAN DEFAULT FALSE;")
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS expires_at TEXT;")
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS violation_links TEXT DEFAULT '[]';")
    cur.execute("ALTER TABLE banned ADD COLUMN IF NOT EXISTS evidence_images TEXT DEFAULT '[]';")
    conn.commit()
    cur.close()
    conn.close()

try:
    init_tables()
except Exception as e:
    print(f"[DB Init Warning] {e}")

def verificar_hash(senha, hash_salvo):
    return check_password_hash(hash_salvo, senha)

def gerar_token():
    return secrets.token_hex(16)

def get_client_ip(req):
    forwarded = req.headers.get("X-Forwarded-For") or ""
    if forwarded:
        return forwarded.split(",")[0].strip()
    return (req.remote_addr or "").strip()

def get_client_device_uuid(req):
    header_uuid = (req.headers.get("X-Device-UUID") or req.headers.get("X-Device-Id") or "").strip()
    if header_uuid:
        return header_uuid
    if req.is_json:
        body = req.get_json(silent=True) or {}
        for key in ("device_uuid", "device_id", "uuid"):
            val = str(body.get(key) or "").strip()
            if val:
                return val
    return ""

def _parse_json_list(raw_val):
    if not raw_val:
        return []
    if isinstance(raw_val, list):
        return raw_val
    try:
        parsed = json.loads(raw_val)
        return parsed if isinstance(parsed, list) else []
    except Exception:
        return [line.strip() for line in str(raw_val).splitlines() if line.strip()]

def _serialize_ban_row(row, matched_by=None):
    return {
        "id": row.get("id"),
        "username": row.get("username"),
        "ip_address": row.get("ip_address"),
        "device_uuid": row.get("device_uuid"),
        "matched_by": matched_by,
        "time": row.get("time"),
        "reason": row.get("reason") or "Violation of platform rules.",
        "permanent": bool(row.get("is_permanent")),
        "expires_at": row.get("expires_at"),
        "violation_links": _parse_json_list(row.get("violation_links")),
        "evidence_images": _parse_json_list(row.get("evidence_images")),
    }

def _is_ban_expired(conn, row):
    is_perm = bool(row.get("is_permanent"))
    expires_at_str = row.get("expires_at")
    if not is_perm and expires_at_str:
        try:
            exp_dt = datetime.fromisoformat(expires_at_str)
            if datetime.now() >= exp_dt:
                cur = conn.cursor()
                if row.get("id") is not None:
                    cur.execute("DELETE FROM banned WHERE id = %s", (row["id"],))
                elif row.get("username"):
                    cur.execute("DELETE FROM banned WHERE username = %s", (row["username"],))
                conn.commit()
                cur.close()
                return True
        except Exception:
            pass
    return False

def get_active_ban(conn, username=None, ip_address=None, device_uuid=None):
    cur = conn.cursor()
    effective_uuid = (device_uuid or "").strip()

    if username and not effective_uuid:
        cur.execute("""
            SELECT device_uuid FROM tokens
            WHERE username = %s AND device_uuid IS NOT NULL AND device_uuid <> ''
            ORDER BY emission_date DESC LIMIT 1
        """, (username,))
        tok_row = cur.fetchone()
        if tok_row and tok_row.get("device_uuid"):
            effective_uuid = tok_row["device_uuid"].strip()

    checks = []
    if username:
        checks.append(("username", "SELECT * FROM banned WHERE username = %s", (username.strip(),)))
    if effective_uuid:
        checks.append(("device_uuid", "SELECT * FROM banned WHERE device_uuid = %s", (effective_uuid,)))
    if ip_address:
        checks.append(("ip", "SELECT * FROM banned WHERE ip_address = %s", (ip_address.strip(),)))

    for match_type, query, params in checks:
        cur.execute(query, params)
        rows = cur.fetchall()
        for row in rows:
            if _is_ban_expired(conn, row):
                continue
            cur.close()
            return _serialize_ban_row(row, matched_by=match_type)

    cur.close()
    return None

def _check_mod_auth(req):
    if not MOD_PANEL_PASSWORD:
        return False
    auth_header = req.headers.get("X-Mod-Password") or req.headers.get("Authorization") or ""
    token = auth_header.replace("Bearer ", "").strip()
    if not token and req.is_json:
        body = req.get_json(silent=True) or {}
        token = str(body.get("password") or "").strip()
    return secrets.compare_digest(token, MOD_PANEL_PASSWORD)

@app.route("/privacy")
def privacy():
    privacy_path = os.path.join(base_dir, "privacy.md")
    try:
        with open(privacy_path, "r", encoding="utf-8") as f:
            md_text = f.read()
    except FileNotFoundError:
        return Response("Privacy policy not found.", status=404, mimetype="text/plain")

    html_body = markdown.markdown(md_text)

    html_page = f"""<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Linka Privacy Policy</title>
    <style>
        body {{
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
            max-width: 720px;
            margin: 40px auto;
            padding: 0 20px;
            line-height: 1.6;
            color: #222;
            background: #fafafa;
        }}
        h1, h2 {{ color: #111; border-bottom: 1px solid #ddd; padding-bottom: 6px; }}
        code {{ background: #eee; padding: 2px 6px; border-radius: 4px; }}
    </style>
</head>
<body>
    {html_body}
</body>
</html>"""

    return Response(html_page, mimetype="text/html; charset=utf-8")

@app.route("/tos")
def tos_route():
    html = f"""
    <!DOCTYPE html>
    <html>
    <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <title>Linka - Terms of Service</title>
        <style>
            body {{
                background-color: #121212;
                color: #e0e0e0;
                font-family: monospace;
                padding: 20px;
            }}
            pre {{
                white-space: pre-wrap;
                word-wrap: break-word;
            }}
        </style>
    </head>
    <body>
        <pre>{tos_content}</pre>
    </body>
    </html>
    """
    return html

@app.route("/new-session", methods=["POST"])
def new_session():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    password = data.get("password")
    if None in (username, password):
        return jsonify({"status": "the json is empty or is missing data"}), 401

    client_ip = get_client_ip(request)
    client_uuid = get_client_device_uuid(request)

    conn = get_db()
    ban_info = get_active_ban(conn, username=username, ip_address=client_ip, device_uuid=client_uuid)
    if ban_info:
        conn.close()
        return jsonify({
            "status": "BANNED",
            "matched_by": ban_info["matched_by"],
            "permanent": ban_info["permanent"],
            "reason": ban_info["reason"],
            "time": ban_info["time"],
            "expires_at": ban_info["expires_at"],
            "violation_links": ban_info["violation_links"],
            "evidence_images": ban_info["evidence_images"]
        }), 403

    cur = conn.cursor()
    cur.execute("SELECT password FROM login WHERE username = %s", (username,))
    result = cur.fetchone()
    
    if not result:
        conn.close()
        return jsonify({"status": "user not found"}), 401
    
    if verificar_hash(password, result["password"]):
        emission_date = datetime.now().isoformat()
        expire_date = (datetime.now() + timedelta(hours=2)).isoformat()
        token = gerar_token()
        
        cur.execute("""
            INSERT INTO tokens(username, token, emission_date, expire_date, ip_address, device_uuid)
            VALUES(%s, %s, %s, %s, %s, %s)
        """, (username, token, emission_date, expire_date, client_ip or None, client_uuid or None))
        conn.commit()
        conn.close()
        return jsonify({"status": "the session has created", "token": token}), 200
    
    conn.close()
    return jsonify({"status": "wrong password"}), 401

public_routes = [
    "post.feed",
    "meta.return_version",
    "new_session",
    "search.search",
    "post.view_comments",
    "login.register",
    "login.login",
    "post.return_stars",
    "None",
    "profile.create",
    "images.upload_image",
    "images.lite_render",
    "profile.get_profile_pic",
    "post.view_post"
]

@app.before_request
def valide():
    if request.path in ["/receiveToken", "/sendToken", "/upload-image", "/view-post", "/lite-render", "/tos", "/mod"] or request.path.startswith("/api/mod/"):
        return None

    token = request.headers.get("Authorization")
    client_ip = get_client_ip(request)
    client_uuid = get_client_device_uuid(request)

    if request.method == "GET":
        return None
    if request.endpoint in public_routes:
        conn = get_db()
        if token:
            token = token.replace("Bearer ", "").strip()
            cur = conn.cursor()
            cur.execute("SELECT username FROM tokens WHERE token = %s", (token,))
            result = cur.fetchone()
            cur.close()
            g.username = result["username"] if result else None
        else:
            g.username = None

        ban_info = get_active_ban(conn, username=g.username, ip_address=client_ip, device_uuid=client_uuid)
        conn.close()
        if ban_info:
            return jsonify({
                "status": "BANNED",
                "matched_by": ban_info["matched_by"],
                "permanent": ban_info["permanent"],
                "reason": ban_info["reason"],
                "time": ban_info["time"],
                "expires_at": ban_info["expires_at"],
                "violation_links": ban_info["violation_links"],
                "evidence_images": ban_info["evidence_images"]
            }), 403
        return None

    if not token:
        conn = get_db()
        ban_info = get_active_ban(conn, ip_address=client_ip, device_uuid=client_uuid)
        conn.close()
        if ban_info:
            return jsonify({
                "status": "BANNED",
                "matched_by": ban_info["matched_by"],
                "permanent": ban_info["permanent"],
                "reason": ban_info["reason"],
                "time": ban_info["time"],
                "expires_at": ban_info["expires_at"],
                "violation_links": ban_info["violation_links"],
                "evidence_images": ban_info["evidence_images"]
            }), 403
        return jsonify({"status": "the token is empty"}), 403
        
    token = token.replace("Bearer ", "").strip()
    conn = get_db()
    cur = conn.cursor()
    cur.execute("SELECT username, expire_date, token, device_uuid FROM tokens WHERE token = %s", (token,))
    result = cur.fetchone()
    
    if not result:
        ban_info = get_active_ban(conn, ip_address=client_ip, device_uuid=client_uuid)
        cur.close()
        conn.close()
        if ban_info:
            return jsonify({
                "status": "BANNED",
                "matched_by": ban_info["matched_by"],
                "permanent": ban_info["permanent"],
                "reason": ban_info["reason"],
                "time": ban_info["time"],
                "expires_at": ban_info["expires_at"],
                "violation_links": ban_info["violation_links"],
                "evidence_images": ban_info["evidence_images"]
            }), 403
        return jsonify({"status": "invalid token"}), 403
        
    g.username = result["username"]
    effective_uuid = client_uuid or (result.get("device_uuid") or "")
    if client_uuid and client_uuid != (result.get("device_uuid") or ""):
        cur.execute("UPDATE tokens SET device_uuid = %s, ip_address = %s WHERE token = %s", (client_uuid, client_ip, token))
        conn.commit()

    ban_info = get_active_ban(conn, username=g.username, ip_address=client_ip, device_uuid=effective_uuid)
    cur.close()
    conn.close()
    
    if ban_info:
        return jsonify({
            "status": "BANNED",
            "matched_by": ban_info["matched_by"],
            "permanent": ban_info["permanent"],
            "reason": ban_info["reason"],
            "time": ban_info["time"],
            "expires_at": ban_info["expires_at"],
            "violation_links": ban_info["violation_links"],
            "evidence_images": ban_info["evidence_images"]
        }), 403
        
    if result["expire_date"]:
        expire_date = datetime.fromisoformat(result["expire_date"])
        if datetime.now() > expire_date:
            return jsonify({"status": "the token has been expired"}), 403

    return None

@app.route("/valide-session", methods=["POST"])
def valideManual():
    public_paths = ["/login", "/register", "/new-session", "/create-profile", "/tos"]
    if request.path in public_paths:
        return None

    client_ip = get_client_ip(request)
    client_uuid = get_client_device_uuid(request)
    token = request.headers.get("Authorization")

    if token is None:
        conn = get_db()
        ban_info = get_active_ban(conn, ip_address=client_ip, device_uuid=client_uuid)
        conn.close()
        if ban_info:
            return jsonify({
                "status": "BANNED",
                "matched_by": ban_info["matched_by"],
                "permanent": ban_info["permanent"],
                "reason": ban_info["reason"],
                "time": ban_info["time"],
                "expires_at": ban_info["expires_at"],
                "violation_links": ban_info["violation_links"],
                "evidence_images": ban_info["evidence_images"]
            }), 403
        return jsonify({"status": "the token is empty"}), 403
    else:
        token = token.replace("Bearer ", "").strip()
        
    conn = get_db()
    cur = conn.cursor()
    cur.execute("SELECT username, expire_date, token, device_uuid FROM tokens WHERE token = %s", (token,))
    result = cur.fetchone()
    
    if not result:
        ban_info = get_active_ban(conn, ip_address=client_ip, device_uuid=client_uuid)
        cur.close()
        conn.close()
        if ban_info:
            return jsonify({
                "status": "BANNED",
                "matched_by": ban_info["matched_by"],
                "permanent": ban_info["permanent"],
                "reason": ban_info["reason"],
                "time": ban_info["time"],
                "expires_at": ban_info["expires_at"],
                "violation_links": ban_info["violation_links"],
                "evidence_images": ban_info["evidence_images"]
            }), 403
        return jsonify({"status": "invalid token"}), 403
        
    token_db = result["token"]
    g.username = result["username"]
    effective_uuid = client_uuid or (result.get("device_uuid") or "")
    ban_info = get_active_ban(conn, username=g.username, ip_address=client_ip, device_uuid=effective_uuid)
    expire_date = datetime.fromisoformat(result["expire_date"])
    cur.close()
    conn.close()

    if ban_info:
        return jsonify({
            "status": "BANNED",
            "matched_by": ban_info["matched_by"],
            "permanent": ban_info["permanent"],
            "reason": ban_info["reason"],
            "time": ban_info["time"],
            "expires_at": ban_info["expires_at"],
            "violation_links": ban_info["violation_links"],
            "evidence_images": ban_info["evidence_images"]
        }), 403
    
    if token_db == token:
        if datetime.now() > expire_date:
            return jsonify({"status": "the token has been expired"}), 403
        else:
            return jsonify({"status": "the token is valid"}), 200
    else:
        return jsonify({"status": "the token is invalid"}), 403

@app.route("/api/mod/banned", methods=["GET"])
def api_list_banned():
    if not _check_mod_auth(request):
        return jsonify({"status": "unauthorized"}), 401
    conn = get_db()
    cur = conn.cursor()
    cur.execute("SELECT * FROM banned ORDER BY id DESC")
    rows = cur.fetchall()
    active_list = []
    for row in rows:
        if _is_ban_expired(conn, row):
            continue
        active_list.append(_serialize_ban_row(row))
    cur.close()
    conn.close()
    return jsonify({"banned": active_list}), 200

@app.route("/api/mod/ban", methods=["POST"])
def api_apply_ban():
    if not _check_mod_auth(request):
        return jsonify({"status": "unauthorized"}), 401

    data = request.get_json(silent=True) or {}
    username = str(data.get("username") or "").strip() or None
    ip_address = str(data.get("ip_address") or data.get("ip") or "").strip() or None
    device_uuid = str(data.get("device_uuid") or data.get("uuid") or data.get("device_id") or "").strip() or None
    reason = str(data.get("reason") or "").strip()
    permanent = bool(data.get("permanent", False))
    duration_hours = data.get("duration_hours")

    raw_links = data.get("violation_links", [])
    raw_images = data.get("evidence_images", [])

    if isinstance(raw_links, str):
        violation_links = [x.strip() for x in raw_links.replace(",", "\n").splitlines() if x.strip()]
    else:
        violation_links = [str(x).strip() for x in (raw_links or []) if str(x).strip()]

    if isinstance(raw_images, str):
        evidence_images = [x.strip() for x in raw_images.replace(",", "\n").splitlines() if x.strip()]
    else:
        evidence_images = [str(x).strip() for x in (raw_images or []) if str(x).strip()]

    if not reason:
        return jsonify({"status": "reason is required"}), 400
    if not any([username, ip_address, device_uuid]):
        return jsonify({"status": "provide at least username, ip_address, or device_uuid"}), 400

    now = datetime.now()
    expires_at_iso = None
    time_label = "PERMANENT"

    if not permanent:
        try:
            hours = float(duration_hours)
            if hours <= 0:
                return jsonify({"status": "duration_hours must be > 0 for temporary ban"}), 400
        except (TypeError, ValueError):
            return jsonify({"status": "invalid duration_hours"}), 400
        exp_dt = now + timedelta(hours=hours)
        expires_at_iso = exp_dt.isoformat()
        time_label = f"{hours:g}h (until {exp_dt.strftime('%Y-%m-%d %H:%M')})"

    conn = get_db()
    cur = conn.cursor()

    existing = None
    if username:
        cur.execute("SELECT * FROM banned WHERE username = %s", (username,))
        existing = cur.fetchone()
    if not existing and device_uuid:
        cur.execute("SELECT * FROM banned WHERE device_uuid = %s", (device_uuid,))
        existing = cur.fetchone()
    if not existing and ip_address:
        cur.execute("SELECT * FROM banned WHERE ip_address = %s", (ip_address,))
        existing = cur.fetchone()

    if existing:
        cur.execute("""
            UPDATE banned
            SET username = %s,
                ip_address = %s,
                device_uuid = %s,
                time = %s,
                reason = %s,
                is_permanent = %s,
                expires_at = %s,
                violation_links = %s,
                evidence_images = %s
            WHERE id = %s
            RETURNING *;
        """, (
            username or existing.get("username"),
            ip_address or existing.get("ip_address"),
            device_uuid or existing.get("device_uuid"),
            time_label,
            reason,
            permanent,
            expires_at_iso,
            json.dumps(violation_links),
            json.dumps(evidence_images),
            existing["id"],
        ))
    else:
        cur.execute("""
            INSERT INTO banned (username, ip_address, device_uuid, time, reason, is_permanent, expires_at, violation_links, evidence_images)
            VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)
            RETURNING *;
        """, (
            username,
            ip_address,
            device_uuid,
            time_label,
            reason,
            permanent,
            expires_at_iso,
            json.dumps(violation_links),
            json.dumps(evidence_images),
        ))

    saved_row = cur.fetchone()
    conn.commit()
    cur.close()
    conn.close()

    resp_payload = _serialize_ban_row(saved_row)
    resp_payload["status"] = "banned"
    return jsonify(resp_payload), 200

@app.route("/api/mod/unban", methods=["POST"])
def api_remove_ban():
    if not _check_mod_auth(request):
        return jsonify({"status": "unauthorized"}), 401
    data = request.get_json(silent=True) or {}
    ban_id = data.get("id")
    username = str(data.get("username") or "").strip()
    ip_address = str(data.get("ip_address") or data.get("ip") or "").strip()
    device_uuid = str(data.get("device_uuid") or data.get("uuid") or "").strip()

    if not any([ban_id, username, ip_address, device_uuid]):
        return jsonify({"status": "provide id, username, ip_address, or device_uuid"}), 400

    conn = get_db()
    cur = conn.cursor()
    if ban_id is not None:
        cur.execute("DELETE FROM banned WHERE id = %s", (int(ban_id),))
    else:
        if username:
            cur.execute("DELETE FROM banned WHERE username = %s", (username,))
        if ip_address:
            cur.execute("DELETE FROM banned WHERE ip_address = %s", (ip_address,))
        if device_uuid:
            cur.execute("DELETE FROM banned WHERE device_uuid = %s", (device_uuid,))
    conn.commit()
    cur.close()
    conn.close()
    return jsonify({"status": "unbanned"}), 200

@app.route("/mod")
def mod_panel_page():
    html = """<!DOCTYPE html>
<html lang="pt-BR">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Linka — Moderation Panel</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #0f172a; color: #e2e8f0; margin: 0; padding: 24px; }
    .wrap { max-width: 780px; margin: 0 auto; }
    .card { background: #1e293b; border: 1px solid #334155; border-radius: 10px; padding: 18px; margin-bottom: 18px; }
    h1, h2 { margin-top: 0; color: #f8fafc; }
    label { display: block; font-size: 13px; color: #94a3b8; margin-top: 12px; margin-bottom: 4px; }
    input, textarea { width: 100%; box-sizing: border-box; background: #0f172a; color: #f8fafc; border: 1px solid #475569; border-radius: 6px; padding: 9px 10px; font-size: 14px; }
    textarea { min-height: 76px; resize: vertical; }
    .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
    @media (max-width: 600px) { .grid2 { grid-template-columns: 1fr; } }
    .chk { display: flex; align-items: center; gap: 8px; margin-top: 12px; }
    .chk input { width: auto; }
    button { background: #0284c7; color: #fff; border: none; border-radius: 6px; padding: 10px 16px; font-weight: 600; cursor: pointer; margin-top: 14px; }
    button:hover { background: #0369a1; }
    button.danger { background: #dc2626; padding: 6px 10px; margin-top: 0; font-size: 12px; }
    .msg { margin-top: 10px; font-size: 13px; color: #38bdf8; white-space: pre-wrap; }
    .ban-item { background: #0f172a; border: 1px solid #334155; border-radius: 8px; padding: 12px; margin-top: 10px; }
    .muted { color: #94a3b8; font-size: 12px; margin-top: 3px; }
  </style>
</head>
<body>
  <div class="wrap">
    <h1>Linka — Ban &amp; Evidence Panel</h1>

    <div class="card">
      <h2>Acesso</h2>
      <label for="pwd">Senha do painel (backend.env)</label>
      <input type="password" id="pwd" placeholder="Digite MOD_PANEL_PASSWORD" />
      <button type="button" onclick="loadBanned()">Carregar lista de banidos</button>
      <div id="authMsg" class="msg"></div>
    </div>

    <div class="card">
      <h2>Aplicar / Atualizar Ban</h2>
      <label for="username">Username (opcional se banir só por IP ou UUID)</label>
      <input type="text" id="username" placeholder="ex: usuario_spam" />

      <div class="grid2">
        <div>
          <label for="ipAddress">IP Address (opcional)</label>
          <input type="text" id="ipAddress" placeholder="ex: 189.40.12.88" />
        </div>
        <div>
          <label for="deviceUuid">UUID do Dispositivo (opcional)</label>
          <input type="text" id="deviceUuid" placeholder="ex: 550e8400-e29b-41d4-a716-446655440000" />
        </div>
      </div>

      <div class="chk">
        <input type="checkbox" id="permanent" onchange="toggleDuration()" />
        <label for="permanent" style="margin:0; color:#f8fafc;">Banimento permanente</label>
      </div>

      <div id="durationBox">
        <label for="durationHours">Duração temporária (em horas — ex: 24, 72, 168)</label>
        <input type="number" id="durationHours" step="0.5" min="0.5" value="24" />
      </div>

      <label for="reason">Motivo (Reason)</label>
      <textarea id="reason" placeholder="Descreva o motivo do banimento..."></textarea>

      <label for="links">Links das postagens com violação (1 por linha)</label>
      <textarea id="links" placeholder="https://.../post/123&#10;https://.../post/456"></textarea>

      <label for="images">Links / URLs das imagens de prova (1 por linha)</label>
      <textarea id="images" placeholder="https://.../print1.png&#10;https://.../print2.png"></textarea>

      <button type="button" onclick="submitBan()">Salvar Banimento</button>
      <div id="banMsg" class="msg"></div>
    </div>

    <div class="card">
      <h2>Usuários / IPs / Dispositivos Banidos</h2>
      <div id="bannedList"><p class="muted">Informe a senha e clique em "Carregar lista de banidos".</p></div>
    </div>
  </div>

  <script>
    function getPwd() {
      return document.getElementById("pwd").value.trim();
    }
    function toggleDuration() {
      const perm = document.getElementById("permanent").checked;
      document.getElementById("durationBox").style.display = perm ? "none" : "block";
    }
    async function submitBan() {
      const pwd = getPwd();
      const msgEl = document.getElementById("banMsg");
      if (!pwd) { msgEl.textContent = "Informe a senha primeiro."; return; }

      const payload = {
        password: pwd,
        username: document.getElementById("username").value.trim(),
        ip_address: document.getElementById("ipAddress").value.trim(),
        device_uuid: document.getElementById("deviceUuid").value.trim(),
        permanent: document.getElementById("permanent").checked,
        duration_hours: parseFloat(document.getElementById("durationHours").value),
        reason: document.getElementById("reason").value.trim(),
        violation_links: document.getElementById("links").value,
        evidence_images: document.getElementById("images").value
      };

      const res = await fetch("/api/mod/ban", {
        method: "POST",
        headers: { "Content-Type": "application/json", "X-Mod-Password": pwd },
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      msgEl.textContent = res.ok ? "Ban salvo com sucesso!" : ("Erro: " + (data.status || res.status));
      if (res.ok) loadBanned();
    }

    async function unbanById(id) {
      const pwd = getPwd();
      const res = await fetch("/api/mod/unban", {
        method: "POST",
        headers: { "Content-Type": "application/json", "X-Mod-Password": pwd },
        body: JSON.stringify({ id: id })
      });
      if (res.ok) loadBanned();
    }

    async function loadBanned() {
      const pwd = getPwd();
      const authMsg = document.getElementById("authMsg");
      const listEl = document.getElementById("bannedList");
      if (!pwd) { authMsg.textContent = "Digite a senha."; return; }

      const res = await fetch("/api/mod/banned", {
        headers: { "X-Mod-Password": pwd }
      });
      const data = await res.json();
      if (!res.ok) {
        authMsg.textContent = "Acesso negado (" + (data.status || res.status) + ").";
        return;
      }
      authMsg.textContent = "Autenticado.";
      const items = data.banned || [];
      if (!items.length) {
        listEl.innerHTML = '<p class="muted">Nenhum registro de banimento ativo no momento.</p>';
        return;
      }
      listEl.innerHTML = items.map(b => `
        <div class="ban-item">
          <div style="display:flex; justify-content:space-between; align-items:center;">
            <strong>${b.username ? "@" + b.username : "(sem username)"}</strong>
            <button class="danger" onclick="unbanById(${b.id})">Remover Ban</button>
          </div>
          <div class="muted">Tipo: ${b.permanent ? "PERMANENTE" : "TEMPORÁRIO"} — ${b.time || ""}</div>
          <div class="muted">IP: ${b.ip_address || "—"} | UUID: ${b.device_uuid || "—"}</div>
          <p style="margin:8px 0;">${b.reason}</p>
          <div class="muted">Links: ${(b.violation_links || []).join(", ") || "nenhum"}</div>
          <div class="muted">Provas: ${(b.evidence_images || []).join(", ") || "nenhuma"}</div>
        </div>
      `).join("");
    }
  </script>
</body>
</html>"""
    return Response(html, mimetype="text/html; charset=utf-8")

CORS(app, resources={r"/*": {"origins": "*"}})

if root_flags["status"]:
    app.register_blueprint(status_bp)
if root_flags["search"]:
    app.register_blueprint(search_bp)
if root_flags["profiles"]:
    app.register_blueprint(profile_bp)
app.register_blueprint(login_bp)
if root_flags["post"]:
    app.register_blueprint(post_bp)
if root_flags["chat"]:
    app.register_blueprint(chat_bp)
if root_flags["poll"]:
    app.register_blueprint(poll_bp)
if root_flags["sincronizer"]:
    app.register_blueprint(sincronizer_bp)
if root_flags["friends"]:
    app.register_blueprint(friends_bp)
app.register_blueprint(meta_bp)
app.register_blueprint(invites_bp)
if root_flags["reddit-federation"]:
    app.register_blueprint(reddit_post_bp)
if root_flags["mastodon-federation"]:
    app.register_blueprint(mastodon_post_bp)
if root_flags["bluesky-federation"]:
    app.register_blueprint(bluesky_post_bp)
if root_flags["chat_global"]:
    app.register_blueprint(chat_global_bp)
if root_flags["notifications"]:
    app.register_blueprint(notifications_blueprint)
if root_flags["chat_group"]:
    app.register_blueprint(chat_group_bp)
if root_flags["images"]:
    app.register_blueprint(image_bp)
if root_flags["themes"]:
    app.register_blueprint(theme_bp)
if root_flags["federations"]:
    app.register_blueprint(federations_bp)
if root_flags["threads"]:
    app.register_blueprint(threads_bp)
if root_flags["federation_index"]:
    app.register_blueprint(federation_index_bp)
if root_flags["communities"]:
    app.register_blueprint(community_bp)
if root_flags["bookmarks"]:
    app.register_blueprint(bookmarks_bp)
if root_flags["twitter"]:
    app.register_blueprint(twitter_bp)
if root_flags["feeds-slots"]:
    app.register_blueprint(feeds_slots_bp)
app.register_blueprint(mentions_bp)

if __name__ == "__main__":
    
    app.run(host='0.0.0.0', port=7711)