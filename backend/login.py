import json
import os
import smtplib
from secrets import token_hex
from datetime import datetime
from email.mime.text import MIMEText
from email.mime.multipart import MIMEMultipart
import psycopg2
from psycopg2.extras import RealDictCursor
from flask import Blueprint, request, jsonify, current_app
from werkzeug.security import generate_password_hash, check_password_hash
import dotenv


BASE_DIR = os.path.dirname(os.path.abspath(__file__))
env_path = os.path.join(BASE_DIR, "backend.env")
if os.path.exists(env_path):
    dotenv.load_dotenv(env_path)

login_bp = Blueprint("login", __name__)

DATABASE_URL = os.getenv("DATABASE_URL")


def get_db():
    return psycopg2.connect(DATABASE_URL, cursor_factory=RealDictCursor)


def create_db():
    if not DATABASE_URL:
        return

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            CREATE TABLE IF NOT EXISTS login (
                id SERIAL PRIMARY KEY,
                username TEXT UNIQUE NOT NULL,
                name TEXT,
                entrance_date TEXT,
                account_id TEXT UNIQUE,
                password TEXT NOT NULL,
                email TEXT UNIQUE NOT NULL
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS fast_login (
                id SERIAL PRIMARY KEY,
                username TEXT UNIQUE NOT NULL,
                token TEXT NOT NULL
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS profile (
                id SERIAL PRIMARY KEY,
                username TEXT UNIQUE NOT NULL,
                bio TEXT,
                actual_badge TEXT,
                "ProfilePicture" TEXT,
                followers INTEGER DEFAULT 0,
                following INTEGER DEFAULT 0
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS linkos_table (
                id SERIAL PRIMARY KEY,
                username TEXT UNIQUE NOT NULL,
                linkos INTEGER DEFAULT 0
            )
        """)
        conn.commit()
    except Exception as e:
        conn.rollback()
        print(f"[ERRO create_db login]: {e}")
    finally:
        cur.close()
        conn.close()


def gerar_hash(senha):
    return generate_password_hash(senha)


def verificar_hash(senha, hash_salvo):
    return check_password_hash(hash_salvo, senha)


def enviar_email(destino, assunto, mensagem_html):
    remetente = "linka.plataform@gmail.com"
    senha_app = os.getenv("token_gmail")

    if not senha_app:
        print("[ERRO EMAIL] token_gmail não configurado no ambiente.")
        return

    try:
        msg = MIMEMultipart()
        msg["From"] = remetente
        msg["To"] = destino
        msg["Subject"] = assunto

        msg.attach(MIMEText(mensagem_html, "html"))

        servidor = smtplib.SMTP("smtp.gmail.com", 587)
        servidor.starttls()
        servidor.login(remetente, senha_app)
        servidor.sendmail(remetente, destino, msg.as_string())
        servidor.quit()

        print("Email enviado com sucesso!")
    except Exception as e:
        print(f"[ERRO EMAIL]: {e}")


def get_client_ip(req):
    forwarded = req.headers.get("X-Forwarded-For") or ""
    if forwarded:
        return forwarded.split(",")[0].strip()
    cf_ip = req.headers.get("CF-Connecting-IP") or ""
    if cf_ip:
        return cf_ip.strip()
    return (req.remote_addr or "").strip()


def _parse_list_field(raw_val):
    if not raw_val:
        return []
    if isinstance(raw_val, list):
        return raw_val
    try:
        parsed = json.loads(raw_val)
        return parsed if isinstance(parsed, list) else []
    except Exception:
        return [line.strip() for line in str(raw_val).splitlines() if line.strip()]


def _consultar_ban_tabela(conn, username, client_ip, device_uuid):
    helper = getattr(current_app, "view_functions", None)
    app_module = None
    try:
        import sys
        for mod_name, mod in sys.modules.items():
            if mod is not None and hasattr(mod, "get_active_ban") and getattr(mod, "app", None) is current_app._get_current_object():
                app_module = mod
                break
    except Exception:
        app_module = None

    if app_module is not None:
        return app_module.get_active_ban(conn, username=username, ip_address=client_ip, device_uuid=device_uuid)

    cur = conn.cursor()
    try:
        checks = []
        if username:
            checks.append(("username", "SELECT * FROM banned WHERE username = %s", (username.strip(),)))
        if device_uuid:
            checks.append(("device_uuid", "SELECT * FROM banned WHERE device_uuid = %s", (device_uuid.strip(),)))
        if client_ip:
            checks.append(("ip", "SELECT * FROM banned WHERE ip_address = %s", (client_ip.strip(),)))

        for match_type, query, params in checks:
            cur.execute(query, params)
            rows = cur.fetchall()
            for row in rows:
                is_perm = bool(row.get("is_permanent"))
                expires_at_str = row.get("expires_at")
                if not is_perm and expires_at_str:
                    try:
                        if datetime.now() >= datetime.fromisoformat(expires_at_str):
                            continue
                    except Exception:
                        pass
                return {
                    "matched_by": match_type,
                    "permanent": is_perm,
                    "time": row.get("time"),
                    "expires_at": expires_at_str,
                    "reason": row.get("reason") or "Violation of platform rules.",
                    "violation_links": _parse_list_field(row.get("violation_links")),
                    "evidence_images": _parse_list_field(row.get("evidence_images")),
                }
        return None
    finally:
        cur.close()


@login_bp.route("/register", methods=["POST"])
def register():
    try:
        today = datetime.now()
        day, month, year = today.day, today.month, today.year
        full_date = f"{month}/{day}/{year}"
        dados = request.get_json(silent=True) or request.form or {}
        if not dados:
            return jsonify({"status": "data is missing"}), 400

        username = dados.get("username")
        name = dados.get("name")
        password = dados.get("senha") or dados.get("password")
        email = dados.get("email")
        invite_code = dados.get("invite_code")

        if not all([username, password, email]):
            return jsonify({"status": "data is missing"}), 400

        conn = get_db()
        cur = conn.cursor()
        try:
            # 1. Trata convite se fornecido
            if invite_code:
                try:
                    cur.execute(
                        "UPDATE invites SET status = 'USED' WHERE invite_code = %s AND status = 'NOT USED'",
                        (invite_code,)
                    )
                except Exception:
                    pass

            # 2. Verifica se o nome de usuário já existe
            cur.execute("SELECT username FROM login WHERE username = %s OR email = %s", (username, email))
            if cur.fetchone():
                return jsonify({"status": "username or email exists"}), 400

            # 3. Insere a conta no login
            senha_com_hash = gerar_hash(password)
            account_id = token_hex(8)
            cur.execute(
                "INSERT INTO login (username, password, email, name, account_id, entrance_date) VALUES (%s, %s, %s, %s, %s, %s)",
                (username, senha_com_hash, email, name, account_id, full_date)
            )

            # 4. Cria o perfil base
            biography = f"Hi! my name is {username}, let's be friends?"
            cur.execute(
                """
                INSERT INTO profile (username, bio)
                VALUES (%s, %s)
                ON CONFLICT (username) DO NOTHING
                """,
                (username, biography)
            )

            # 5. Inicializa a conta na tabela de linkos
            cur.execute(
                """
                INSERT INTO linkos_table (username, linkos)
                VALUES (%s, 0)
                ON CONFLICT (username) DO NOTHING
                """,
                (username,)
            )

            conn.commit()
            return jsonify({"status": "account created with success!"}), 200

        except Exception as e:
            conn.rollback()
            return jsonify({"status": "an error has occurred", "error": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    except Exception as e:
        return jsonify({"status": "an error has occurred", "error": str(e)}), 500


@login_bp.route("/login", methods=["POST"])
def login():
    dados = request.get_json(silent=True) or {}
    username = dados.get("username")
    password = dados.get("senha") or dados.get("password")
    device_uuid = (dados.get("device_uuid") or dados.get("device_id") or dados.get("uuid") or request.headers.get("X-Device-UUID") or "").strip()
    client_ip = get_client_ip(request)

    if not username or not password:
        return jsonify({"status": "username and password required"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        # 1. Busca senha do usuário
        cur.execute("SELECT password FROM login WHERE username = %s", (username,))
        resultado = cur.fetchone()

        if not resultado:
            return jsonify({"status": "user not exists, please verify the username"}), 401

        if not verificar_hash(password, resultado["password"]):
            return jsonify({"status": "wrong password, check the password entry"}), 401

        # 2. Checa banimento ativo na tabela `banned` (conta, device_uuid ou IP)
        ban_info = _consultar_ban_tabela(conn, username=username, client_ip=client_ip, device_uuid=device_uuid)
        if ban_info:
            return jsonify({
                "status": "BANNED",
                "banned": True,
                "matched_by": ban_info.get("matched_by"),
                "ban_type": "perma" if ban_info.get("permanent") else "temp",
                "permanent": bool(ban_info.get("permanent")),
                "time": ban_info.get("time") or ("Permanent" if ban_info.get("permanent") else "Temporary"),
                "expires_at": ban_info.get("expires_at"),
                "reason": ban_info.get("reason") or "Violation of platform rules.",
                "violation_links": ban_info.get("violation_links") or [],
                "evidence_images": ban_info.get("evidence_images") or []
            }), 403

        # 3. Garante existência do perfil após o login bem-sucedido
        biography = f"Hi! my name is {username}, let's be friends?"
        cur.execute(
            """
            INSERT INTO profile (username, bio)
            VALUES (%s, %s)
            ON CONFLICT (username) DO NOTHING
            """,
            (username, biography)
        )
        conn.commit()

        return jsonify({"status": "login is sucessful"}), 200

    except Exception as e:
        conn.rollback()
        print(f"[ERRO /login]: {repr(e)}")
        return jsonify({"status": "an error has occurred", "error": str(e)}), 500
    finally:
        cur.close()
        conn.close()
