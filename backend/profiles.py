import os
import uuid
import dotenv
import psycopg2
from psycopg2.extras import RealDictCursor
from flask import Blueprint, g, jsonify, request
from datetime import datetime
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
env_path = os.path.join(BASE_DIR, "backend.env")
if os.path.exists(env_path):
    dotenv.load_dotenv(env_path)

MEDIA_STORAGE_DIR = os.getenv("MEDIA_STORAGE_DIR", "/var/lib/linka/media")
os.makedirs(MEDIA_STORAGE_DIR, exist_ok=True)
MY_DOMINIO_PROXY = os.getenv("MY_DOMINIO_PROXY", "").strip()


def get_optimized_url(filename):
    """Gera a URL final do wsrv.nl apontando para o endpoint /midia do Flask"""
    base_domain = MY_DOMINIO_PROXY or request.host_url.rstrip("/")
    proxy_url = f"{base_domain.rstrip('/')}/midia/{filename}"
    return f"https://wsrv.nl/?url={proxy_url}"


# ==========================================
# BANCO DE DADOS (POSTGRESQL LOCAL)
# ==========================================
DATABASE_URL = os.getenv("DATABASE_URL")

profile_bp = Blueprint("profile", __name__)


def get_db():
    return psycopg2.connect(DATABASE_URL, cursor_factory=RealDictCursor)


def create_table():
    if not DATABASE_URL:
        return
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            CREATE TABLE IF NOT EXISTS linkos_table (
                id SERIAL PRIMARY KEY,
                username TEXT UNIQUE NOT NULL,
                linkos INTEGER DEFAULT 0
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS badges (
                id SERIAL PRIMARY KEY,
                username TEXT NOT NULL,
                badge TEXT NOT NULL
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS profile (
                username TEXT PRIMARY KEY,
                bio TEXT,
                actual_badge TEXT,
                "ProfilePicture" TEXT,
                followers INTEGER DEFAULT 0,
                following INTEGER DEFAULT 0,
                hex_banner TEXT,
                dm_is_open INTEGER DEFAULT 1;
                profile_banner_color TEXT DEFAULT '#FF5722',
                dm_header_color TEXT
            )
        """)
        conn.commit()
    except Exception as e:
        conn.rollback()
        print(f"[ERRO create_table profile]: {e}")
    finally:
        cur.close()
        conn.close()

@profile_bp.route("/suggest-dm", methods=["POST"])
def suggest_dm():
    data = request.get_json(silent=True) or {}
    username = (data.get("username") or "").strip()
    current_user = getattr(g, "username", None)

    if not username or username != current_user:
        return jsonify({"status": "forbidden"}), 403

    days = data.get("days", 30)
    try:
        days = max(1, min(int(days), 365))
    except (ValueError, TypeError):
        days = 30

    limit = data.get("limit", 20)
    try:
        limit = max(1, min(int(limit), 50))
    except (ValueError, TypeError):
        limit = 20

    conn = None
    cur = None
    try:
        conn = get_db()
        cur = conn.cursor()

        # Usa atividade recente em posts/comments/stars como proxy de "ativo"
        # (não exige coluna last_active no banco).
        cur.execute(
            """
            WITH recent_activity AS (
                SELECT username, MAX(datetime) AS last_seen
                FROM posts
                WHERE username IS NOT NULL AND username <> ''
                GROUP BY username

                UNION ALL

                SELECT c.username, MAX(p.datetime) AS last_seen
                FROM comments c
                INNER JOIN posts p ON p.id = c.post_id
                WHERE c.username IS NOT NULL AND c.username <> ''
                GROUP BY c.username
            ),
            aggregated AS (
                SELECT username, MAX(last_seen) AS last_seen
                FROM recent_activity
                GROUP BY username
            )
            SELECT pr.username, a.last_seen
            FROM profiles pr
            INNER JOIN aggregated a ON a.username = pr.username
            WHERE pr.dm_is_open = 1
              AND pr.username <> %s
              AND a.last_seen >= NOW() - (%s || ' days')::interval
            ORDER BY a.last_seen DESC
            LIMIT %s
            """,
            (username, days, limit),
        )
        rows = cur.fetchall()

        suggestions = [
            {
                "username": row["username"],
                "last_seen": str(row["last_seen"]) if row.get("last_seen") else None,
            }
            for row in rows
        ]
        return jsonify({"suggestions": suggestions}), 200
    except Exception as e:
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        if cur:
            cur.close()
        if conn:
            conn.close()
@profile_bp.route("/suggest-follow", methods=["POST"])
def suggest_follow():
    data = request.get_json(silent=True) or {}
    username = data.get("username")

    if username != getattr(g, "username", None):
        return jsonify({"status": "forbidden"}), 403

    conn = get_db()
    cur = conn.cursor()
    try:
        query = """
        WITH meus_amigos AS (
            SELECT CASE WHEN receiver = %s THEN remittee ELSE receiver END AS friend_username
            FROM friends
            WHERE receiver = %s OR remittee = %s
        ),
        amigos_em_comum AS (
            SELECT 
                CASE WHEN f.receiver = ma.friend_username THEN f.remittee ELSE f.receiver END AS suggested_username,
                COUNT(DISTINCT ma.friend_username) AS mutual_count
            FROM friends f
            JOIN meus_amigos ma ON (f.receiver = ma.friend_username OR f.remittee = ma.friend_username)
            GROUP BY suggested_username
        ),
        atividade AS (
            SELECT 
                p.username AS user_name,
                (
                    COALESCE((SELECT COUNT(*) FROM posts WHERE username = p.username), 0) +
                    COALESCE((SELECT COUNT(*) FROM comments WHERE username = p.username), 0) +
                    COALESCE((SELECT COUNT(*) FROM chat_global WHERE sender = p.username), 0)
                ) AS total_activity
            FROM profile p
        )
        SELECT 
            p.username,
            p.bio,
            p.actual_badge,
            p."ProfilePicture" AS profile_picture,
            p.profile_banner_color,
            COALESCE(ac.mutual_count, 0) AS mutual_friends,
            COALESCE(at.total_activity, 0) AS activity_score
        FROM profile p
        LEFT JOIN amigos_em_comum ac ON ac.suggested_username = p.username
        LEFT JOIN atividade at ON at.user_name = p.username
        WHERE p.username != %s
          AND p.username NOT IN (SELECT friend_username FROM meus_amigos)
          AND (ac.mutual_count > 0 OR at.total_activity > 0)
        ORDER BY 
            ((COALESCE(ac.mutual_count, 0) * 3) + (COALESCE(at.total_activity, 0) * 0.5)) * RANDOM() DESC
        LIMIT 15;
        """

        cur.execute(query, (username, username, username, username))
        suggestions = cur.fetchall()
        return jsonify([dict(row) for row in suggestions]), 200
    except Exception as e:
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        cur.close()
        conn.close()


@profile_bp.route("/edit", methods=["POST"])
def edit():
    data = request.get_json(silent=True) or {}
    edit_mode = data.get("edit-mode")
    content = data.get("content")
    username = data.get("username")

    if username == getattr(g, "username", None):
        conn = get_db()
        cur = conn.cursor()
        try:
            if edit_mode == "bio":
                cur.execute("UPDATE profile SET bio = %s WHERE username = %s", (content, username))
            elif edit_mode == "dm_header_color":
                cur.execute("UPDATE profile SET dm_header_color = %s WHERE username = %s", (content, username))
            elif edit_mode == "profile_banner_color":
                cur.execute("UPDATE profile SET profile_banner_color = %s WHERE username = %s", (content, username))
            else:
                return jsonify({"status": "method not allowed"}), 401

            conn.commit()
            return jsonify({"status": "edit is sucessful"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@profile_bp.route("/create_profile", methods=["POST"])
def create():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    
    if not username:
        return jsonify({"status": "username is missing"}), 400

    bio_default = f"Hi! my name is {username} and im new in the Linka, let be friends?"
    
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            """
            INSERT INTO profile (username, bio) 
            VALUES (%s, %s)
            ON CONFLICT (username) DO NOTHING
            """,
            (username, bio_default)
        )
        conn.commit()
        return jsonify({"status": "Ok"}), 200
    except Exception as e:
        conn.rollback()
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        cur.close()
        conn.close()


@profile_bp.route("/view_profile/<username>")
def view(username):
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            '''
            SELECT 
                username, bio, dm_header_color, profile_banner_color, "ProfilePicture", login.name, login.account_id
            FROM profile
            LEFT JOIN login on profile.username = login.username
            WHERE LOWER(username) = LOWER(%s)
            ''',
            (username,)
        )
        response = cur.fetchone()

        if not response:
            return jsonify({"status": "profile not found"}), 404

        target_username = response["username"]
        is_friend = False
        is_following = False
        user_g = getattr(g, "username", None)

        if user_g:
            cur.execute("""
                SELECT 1 FROM friends 
                WHERE (LOWER(remittee) = LOWER(%s) AND LOWER(receiver) = LOWER(%s)) 
                   OR (LOWER(remittee) = LOWER(%s) AND LOWER(receiver) = LOWER(%s))
            """, (target_username, user_g, user_g, target_username))
            
            if cur.fetchone():
                is_friend = True

            # Verifica se o usuário logado já segue este perfil
            cur.execute("""
                SELECT 1 FROM followers
                WHERE LOWER(username) = LOWER(%s) AND LOWER(follow_username) = LOWER(%s)
            """, (user_g, target_username))
            if cur.fetchone():
                is_following = True

        # Quem segue este perfil (Seguidores)
        cur.execute("""
            SELECT username FROM followers 
            WHERE LOWER(follow_username) = LOWER(%s)
            ORDER BY date DESC
        """, (target_username,))
        followers_list = [r["username"] for r in cur.fetchall()]

        # Quem este perfil segue (Seguindo)
        cur.execute("""
            SELECT follow_username FROM followers 
            WHERE LOWER(username) = LOWER(%s)
            ORDER BY date DESC
        """, (target_username,))
        following_list = [r["follow_username"] for r in cur.fetchall()]

        row = {
            "username": target_username,
            "bio": response["bio"],
            "profile_banner_color": response["profile_banner_color"] if response["profile_banner_color"] else "#99D6FF",
            "profile_picture": response["ProfilePicture"],
            "is_friend": is_friend,
            "is_following": is_following,
            "followers_count": len(followers_list),
            "account_id":response["account_id"],
            "name":response["name"] if response["name"] else target_username,
            "following_count": len(following_list),
            "followers": followers_list,
            "following": following_list
        }
        return jsonify(row), 200

    finally:
        cur.close()
        conn.close()


@profile_bp.route("/update-hex-banner", methods=["POST"])
def update_hex_banner():
    data = request.get_json(silent=True) or {}
    username = data.get("username")

    if username == getattr(g, "username", None):
        hex_color = data.get("hex_color")
        if not hex_color:
            return jsonify({"status": "hex color not be null"}), 400

        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute("UPDATE profile SET profile_banner_color = %s WHERE username = %s", (hex_color, username))
            conn.commit()
            return jsonify({"status": "banner color updated"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@profile_bp.route("/upload-profile", methods=["POST"])
def upload_profile_pic():
    username = (getattr(g, "username", None) or request.form.get("username") or "").strip()
    print(f"[UPLOAD-PROFILE] username={username} | files={list(request.files.keys())} | form={dict(request.form)}")

    if not username:
        return jsonify({"status": "error", "message": "Username is required"}), 403

    if "image" not in request.files:
        return jsonify({"status": "error", "message": "No image field in request"}), 400

    file = request.files["image"]
    if not file or file.filename == "":
        return jsonify({"status": "error", "message": "Empty filename"}), 400

    try:
        extension = os.path.splitext(file.filename)[1].lower() or ".jpg"
        if extension not in (".jpg", ".jpeg", ".png", ".webp"):
            extension = ".jpg"
        unique_file_name = f"profile_{uuid.uuid4().hex}{extension}"
        file_data = file.read()

        if not file_data:
            return jsonify({"status": "error", "message": "Empty file bytes"}), 400

        # 0. Extrair medidas diretamente dos bytes da imagem antes de salvar
        img_width = ""
        img_height = ""
        try:
            with Image.open(io.BytesIO(file_data)) as img:
                w, h = img.size
                img_width = str(w)
                img_height = str(h)
        except Exception as img_err:
            print(f"[UPLOAD-PROFILE] Aviso ao ler dimensoes: {img_err}")

        # 1. Salvar direto no armazenamento local fora do repositório
        target_path = os.path.join(MEDIA_STORAGE_DIR, unique_file_name)
        with open(target_path, "wb") as f:
            f.write(file_data)

        # 2. Gerar URL com proxy
        public_url = get_optimized_url(unique_file_name)
        datetime_post = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        post_text = f"{username} changed their profile picture"

        conn = get_db()
        cur = conn.cursor()
        try:
            # Atualiza foto no perfil
            cur.execute(
                'UPDATE profile SET "ProfilePicture" = %s WHERE LOWER(username) = LOWER(%s)',
                (public_url, username)
            )
            if cur.rowcount == 0:
                cur.execute(
                    'INSERT INTO profile (username, "ProfilePicture") VALUES (%s, %s)',
                    (username, public_url)
                )

            # Cria o post já com media_type, datetime, width e heigth preenchidos
            cur.execute(
                """
                INSERT INTO posts (username, text_post, datetime, media, media_type, width, heigth)
                VALUES (%s, %s, %s, %s, %s, %s, %s)
                RETURNING id
                """,
                (username, post_text, datetime_post, public_url, "image", img_width, img_height)
            )
            post_id = cur.fetchone()["id"]

            # Insere também em post_media para compatibilidade com feeds que leem media_list
            cur.execute(
                """
                INSERT INTO post_media (post_id, media_url, media_type, width, heigth)
                VALUES (%s, %s, %s, %s, %s)
                """,
                (post_id, public_url, "image", img_width, img_height)
            )

            conn.commit()
        except Exception as e:
            conn.rollback()
            raise e
        finally:
            cur.close()
            conn.close()

        # Limpa cache da home para o post aparecer imediatamente (sem depender de root_flags)
        try:
            redis_client = globals().get("r")
            if redis_client is not None:
                redis_client.delete("feed:home:page_1")
        except Exception:
            pass

        print(f"[UPLOAD-PROFILE] Sucesso para {username}: {public_url} ({img_width}x{img_height})")
        return jsonify({
            "status": "success",
            "image_url": public_url,
            "post_id": post_id,
            "width": img_width,
            "height": img_height
        }), 200

    except Exception as e:
        print(f"[UPLOAD-PROFILE ERRO]: {e}")
        return jsonify({"status": "error", "message": str(e)}), 500
@profile_bp.route("/change-name",methods=["POST"])
def change_name():
    data = request.get_json()
    username = data.get("username")
    if username == g.username:
        new_name = data.get("new_name")
        if len(new_name) >= 100:
            return jsonify({"status":"name too long"}),400
        try:
            conn = get_db()
            cur = conn.cursor()
            cur.execute("""UPDATE login
                SET name = %s
            WHERE username = %s""",(new_name, username))
        except Exception as e:
            return jsonify({"status":"SERVER ERROR"}),500
        finally:
            conn.commit()
            cur.close()
            conn.close()
        return jsonify({"status":"Your name has updated, Good name!"}),200
    else:
        return jsonify({"status":"forbidden"}),403
@profile_bp.route("/view-profile-picture", methods=["POST"])
def get_profile_pic():
    data = request.get_json(silent=True) or {}
    username = data.get("username")

    if not username:
        return jsonify({"status": "profile picture has not founded"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute('SELECT "ProfilePicture" FROM profile WHERE LOWER(username) = LOWER(%s)', (username,))
        result = cur.fetchone()

        if result and result["ProfilePicture"]:
            return jsonify({"profile-picture": result["ProfilePicture"]}), 200

        return jsonify({"status": "profile picture has not founded"}), 400
    finally:
        cur.close()
        conn.close()
