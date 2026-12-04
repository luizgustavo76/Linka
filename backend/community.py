import os
import json
import psycopg2
from psycopg2.extras import RealDictCursor
from flask import Blueprint, request, jsonify, g

community_bp = Blueprint("community_bp", __name__)

DATABASE_URL = os.getenv("DATABASE_URL")


def get_db():
    return psycopg2.connect(DATABASE_URL, cursor_factory=RealDictCursor)


def create_db():
    conn = get_db()
    cur = conn.cursor()

    cur.execute("""
        CREATE TABLE IF NOT EXISTS community_index (
            id SERIAL PRIMARY KEY,
            name TEXT NOT NULL UNIQUE,
            description TEXT,
            banner_image TEXT,
            icon_image TEXT,
            reference_name TEXT UNIQUE,
            owner TEXT NOT NULL,
            members INTEGER DEFAULT 1,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
    """)
    cur.execute("""
        CREATE TABLE IF NOT EXISTS members (
            username TEXT,
            community_id INTEGER,
            datetime TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
    """)
    # Tabela exclusiva para posts de comunidades (evita colisão com a tabela 'posts' do feed)
    cur.execute("""
        CREATE TABLE IF NOT EXISTS community_posts (
            id SERIAL PRIMARY KEY,
            community_id INTEGER NOT NULL,
            username TEXT NOT NULL,
            media_attachments TEXT,
            media_type TEXT,
            text_post TEXT,
            parent_id INTEGER DEFAULT NULL,
            datetime TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
    """)
    # Tabela exclusiva para comentários de posts de comunidades
    cur.execute("""
        CREATE TABLE IF NOT EXISTS community_post_comments (
            id SERIAL PRIMARY KEY,
            post_id INTEGER NOT NULL,
            username TEXT NOT NULL,
            media_attachments TEXT,
            media_type TEXT,
            text_comment TEXT,
            datetime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            comments_level INTEGER DEFAULT 0,
            parent_comment INTEGER
        )
    """)
    cur.execute("""
        CREATE TABLE IF NOT EXISTS chat (
            id SERIAL PRIMARY KEY,
            username TEXT,
            text_message TEXT,
            media_attachments TEXT,
            media_type TEXT,
            datetime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            community_id INTEGER
        )
    """)
    cur.execute("""CREATE EXTENSION IF NOT EXISTS pg_trgm
        CREATE EXTENSION IF NOT EXISTS unaccent

        CREATE INDEX IF NOT EXISTS idx_community_name_trgm
            ON community_index USING gin (name gin_trgm_ops)

        CREATE INDEX IF NOT EXISTS idx_community_ref_trgm
    ON community_index USING gin (reference_name gin_trgm_ops)""")
    conn.commit()
    cur.close()
    conn.close()

@community_bp.route("/search-community", methods=["POST"])
def search_community():
    data = request.get_json(silent=True) or {}
    q = (data.get("query") or data.get("q") or "").strip()

    if not q:
        return jsonify({"results": []}), 200

    # Termos muito curtos (1-2 chars) geram ruído alto em similaridade de trigrama
    threshold = 0.15 if len(q) <= 3 else 0.25

    sql = """
        WITH scored AS (
            SELECT
                id,
                name,
                description,
                banner_image,
                icon_image,
                reference_name,
                owner,
                members,
                created_at,
                GREATEST(
                    similarity(unaccent(lower(COALESCE(name, ''))), unaccent(lower(%s))),
                    similarity(unaccent(lower(COALESCE(reference_name, ''))), unaccent(lower(%s)))
                ) AS sim_score,
                CASE
                    WHEN unaccent(lower(COALESCE(name, ''))) LIKE unaccent(lower(%s)) || '%%'
                      OR unaccent(lower(COALESCE(reference_name, ''))) LIKE unaccent(lower(%s)) || '%%'
                    THEN 1 ELSE 0
                END AS is_prefix
            FROM community_index
        )
        SELECT
            id,
            name,
            description,
            banner_image,
            icon_image,
            reference_name,
            owner,
            members,
            created_at
        FROM scored
        WHERE sim_score >= %s
           OR is_prefix = 1
        ORDER BY
            is_prefix DESC,
            sim_score DESC,
            members DESC
        LIMIT 30
    """

    params = (q, q, q, q, threshold)

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(sql, params)
        rows = cur.fetchall()
        columns = [desc[0] for desc in cur.description]
        results = [dict(zip(columns, row)) for row in rows]
        return jsonify({"results": results}), 200
    finally:
        cur.close()
        conn.close()
@community_bp.route("/check-reference-name", methods=["POST"])
def check_reference():
    data = request.get_json(silent=True) or {}
    reference_name = (data.get("reference_name") or "").strip()

    if not reference_name:
        return jsonify({
            "exists": False,
            "error": "reference_name is required"
        }), 400

    conn = None
    cur = None
    try:
        conn = get_db()
        cur = conn.cursor()
        cur.execute(
            """
            SELECT id, name, description, banner_image, icon_image,
                   reference_name, owner, members, created_at
            FROM community_index
            WHERE LOWER(reference_name) = LOWER(%s)
            """,
            (reference_name,)
        )
        result = cur.fetchone()

        if result:
            # Se o cursor retornar tupla em vez de dict, descomente a linha abaixo:
            # cols = ["id", "name", "description", "banner_image", "icon_image", "reference_name", "owner", "members", "created_at"]
            # result = dict(zip(cols, result))

            created_at = result.get("created_at")
            json_comm = {
                "id": result.get("id"),
                "name": result.get("name"),
                "description": result.get("description"),
                "banner_image": result.get("banner_image"),
                "icon_image": result.get("icon_image"),
                "reference_name": result.get("reference_name"),
                "owner": result.get("owner"),
                "members": result.get("members"),
                "created_at": created_at.isoformat() if created_at else None,
            }
            return jsonify({
                "exists": True,
                "community": json_comm
            }), 200

        return jsonify({
            "exists": False,
            "reference_name": reference_name
        }), 200

    except Exception as e:
        return jsonify({
            "exists": False,
            "error": str(e)
        }), 500
    finally:
        if cur:
            cur.close()
        if conn:
            conn.close()      
@community_bp.route("/new-message-community", methods=["POST"])
def new_message():
    data = request.get_json(silent=True) or {}
    username = data.get("username")

    if username == getattr(g, "username", None):
        text_message = data.get("text_message")
        community_id = data.get("community_id")
        media_attachment = data.get("media_attachment")
        media_type = data.get("media_type")

        if not community_id:
            return jsonify({"status": "missing group_id"}), 400

        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute(
                "SELECT 1 FROM members WHERE username = %s AND community_id = %s",
                (username, community_id)
            )
            if not cur.fetchone():
                return jsonify({"status": "not a community member"}), 403

            cur.execute("""
                INSERT INTO chat 
                (username, text_message, media_attachments, media_type, community_id) 
                VALUES (%s, %s, %s, %s, %s)
            """, (username, text_message, media_attachment, media_type, community_id))
            conn.commit()
            return jsonify({"status": "message was sent"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@community_bp.route("/view-chat-community", methods=["POST"])
def view_chat():
    data = request.get_json(silent=True) or {}
    username = data.get("username")

    if username == getattr(g, "username", None):
        community_id = data.get("community_id")
        if not community_id:
            return jsonify({"status": "missing community_id"}), 400

        conn = get_db()
        cur = conn.cursor()
        try:
            # 1. Verifica permissão de membro
            cur.execute(
                "SELECT 1 FROM members WHERE username = %s AND community_id = %s",
                (username, community_id)
            )
            if not cur.fetchone():
                return jsonify({"status": "not a community member"}), 403

            # 2. Busca o histórico de chat da comunidade
            cur.execute("""
                SELECT id, username, text_message, media_attachments, media_type
                FROM chat
                WHERE community_id = %s
                ORDER BY datetime ASC
            """, (community_id,))
            result = cur.fetchall()

            json_return = []
            for row in result:
                json_return.append({
                    "id": row["id"],
                    "username": row["username"],
                    "text_message": row["text_message"],
                    "media_attachment": row["media_attachments"],
                    "media_type": row["media_type"]
                })
            return jsonify(json_return), 200
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@community_bp.route("/new-community", methods=["POST"])
def new_community():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if username == getattr(g, "username", None):
        community_name = data.get("community_name")
        description = data.get("description")
        banner_image = data.get("banner_image")
        icon_image = data.get("icon_image")
        reference_name = data.get("reference_name")

        if None in (community_name, description):
            return jsonify({"status": "missing data"}), 400

        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute(
                """
                INSERT INTO community_index(name, description, banner_image, icon_image, owner, members, reference_name)
                VALUES(%s, %s, %s, %s, %s, 1, %s)
                RETURNING id
                """,
                (community_name, description, banner_image, icon_image, username, reference_name)
            )
            community_id = cur.fetchone()["id"]

            cur.execute(
                "INSERT INTO members(username, community_id) VALUES(%s, %s)",
                (username, community_id)
            )
            conn.commit()
            return jsonify({"status": "community created", "community_id": community_id}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@community_bp.route("/join-community", methods=["POST"])
def join_community():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if username != getattr(g, "username", None):
        return jsonify({"status": "forbidden"}), 403

    community_id = data.get("community_id")
    if not community_id:
        return jsonify({"status": "missing community_id"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("SELECT id FROM community_index WHERE id = %s", (community_id,))
        if not cur.fetchone():
            return jsonify({"status": "community not found"}), 404

        cur.execute(
            "SELECT 1 FROM members WHERE username = %s AND community_id = %s",
            (username, community_id)
        )
        if cur.fetchone():
            return jsonify({"status": "already a member"}), 200

        cur.execute(
            "INSERT INTO members(username, community_id) VALUES(%s, %s)",
            (username, community_id)
        )
        cur.execute(
            "UPDATE community_index SET members = COALESCE(members, 0) + 1 WHERE id = %s",
            (community_id,)
        )
        conn.commit()
        return jsonify({"status": "joined community"}), 200
    except Exception as e:
        conn.rollback()
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        cur.close()
        conn.close()


@community_bp.route("/leave-community", methods=["POST"])
def leave_community():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if username != getattr(g, "username", None):
        return jsonify({"status": "forbidden"}), 403

    community_id = data.get("community_id")
    if not community_id:
        return jsonify({"status": "missing community_id"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            "DELETE FROM members WHERE username = %s AND community_id = %s RETURNING 1",
            (username, community_id)
        )
        deleted = cur.fetchone()
        if deleted:
            cur.execute(
                """
                UPDATE community_index
                SET members = GREATEST(COALESCE(members, 1) - 1, 0)
                WHERE id = %s
                """,
                (community_id,)
            )
        conn.commit()
        return jsonify({"status": "left community"}), 200
    except Exception as e:
        conn.rollback()
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        cur.close()
        conn.close()


@community_bp.route("/view-communities", methods=["GET"])
def view_communities():
    conn = get_db()
    cur = conn.cursor()
    username = (request.args.get("username") or "").strip()
    try:
        cur.execute("""
            SELECT
                ci.id,
                ci.name,
                ci.description,
                ci.banner_image,
                ci.icon_image,
                ci.owner,
                COALESCE(ci.members, 0) AS members,
                ci.created_at,
                CASE
                    WHEN %s = '' THEN FALSE
                    ELSE (
                        ci.owner = %s
                        OR EXISTS (
                            SELECT 1
                            FROM members m
                            WHERE m.community_id = ci.id
                              AND m.username = %s
                        )
                    )
                END AS is_member
            FROM community_index ci
            ORDER BY ci.id DESC
        """, (username, username, username))
        result = cur.fetchall()

        json_return = []
        for comm in result:
            json_return.append({
                "id": comm["id"],
                "name": comm["name"],
                "description": comm["description"],
                "banner_image": comm["banner_image"],
                "icon_image": comm["icon_image"],
                "owner": comm["owner"],
                "is_member": bool(comm["is_member"]),
                "members": comm["members"],
                "created_at": str(comm["created_at"]) if comm["created_at"] else None
            })
        return jsonify(json_return), 200
    finally:
        cur.close()
        conn.close()


@community_bp.route("/new-post-community", methods=["POST"])
def new_post():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if username == getattr(g, "username", None):
        text_post = data.get("text_post")
        community_id = data.get("community_id")
        parent_id = data.get("parent_id")  # Suporte a replies encadeados
        media_attachments = data.get("media_attachments", [])

        if not community_id or (not text_post and not media_attachments):
            return jsonify({"status": "missing data"}), 400

        media_attachments_json = json.dumps(media_attachments)
        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute(
                """INSERT INTO community_posts(community_id, username, media_attachments, text_post, parent_id) 
                   VALUES(%s, %s, %s, %s, %s)""",
                (community_id, username, media_attachments_json, text_post, parent_id)
            )
            conn.commit()
            return jsonify({"status": "post created"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@community_bp.route("/view-posts", methods=["POST"])
def view_posts():
    data = request.get_json(silent=True) or {}
    community_id = data.get("community_id")
    if not community_id:
        return jsonify({"status": "missing data"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT id, community_id, username, media_attachments, media_type, text_post, parent_id, datetime 
            FROM community_posts 
            WHERE community_id = %s 
            ORDER BY datetime DESC
        """, (community_id,))
        result = cur.fetchall()

        json_return = []
        for post in result:
            media_att = []
            if post["media_attachments"]:
                try:
                    media_att = json.loads(post["media_attachments"])
                except Exception:
                    media_att = []

            media_tp = []
            if post["media_type"]:
                try:
                    media_tp = json.loads(post["media_type"])
                except Exception:
                    media_tp = []

            json_return.append({
                "id": post["id"],
                "community_id": post["community_id"],
                "username": post["username"],
                "media_attachments": media_att,
                "media_type": media_tp,
                "text_post": post["text_post"],
                "parent_id": post["parent_id"],
                "datetime": str(post["datetime"]) if post["datetime"] else None
            })
        return jsonify(json_return), 200
    finally:
        cur.close()
        conn.close()


@community_bp.route("/new-comment", methods=["POST"])
def new_comment():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if username == getattr(g, "username", None):
        post_id = data.get("post_id")
        text_comment = data.get("text_comment")
        parent_comment = data.get("parent_comment")
        comments_level = data.get("comments_level", 0)
        media_attachments = data.get("media_attachments", [])

        if not post_id or (not text_comment and not media_attachments):
            return jsonify({"status": "missing data"}), 400

        media_attachments_json = json.dumps(media_attachments)
        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute(
                """INSERT INTO community_post_comments
                   (post_id, username, media_attachments, text_comment, comments_level, parent_comment) 
                   VALUES(%s, %s, %s, %s, %s, %s)""",
                (post_id, username, media_attachments_json, text_comment, comments_level, parent_comment)
            )
            conn.commit()
            return jsonify({"status": "comment created"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()

    return jsonify({"status": "forbidden"}), 403


@community_bp.route("/view-comments", methods=["GET", "POST"])
def view_comments():
    data = request.get_json(silent=True) or {}
    post_id = data.get("post_id") or request.args.get("post_id")

    if not post_id:
        return jsonify({"status": "missing post_id"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            """
            SELECT 
                c.id,
                c.post_id,
                c.username,
                c.media_attachments,
                c.text_comment,
                c.comments_level,
                c.parent_comment,
                COALESCE(p."ProfilePicture", '') AS avatar_url
            FROM community_post_comments c
            LEFT JOIN profile p ON p.username = c.username
            WHERE c.post_id = %s
            ORDER BY c.id ASC
            """,
            (post_id,)
        )
        rows = cur.fetchall()

        comments = []
        for row in rows:
            media_raw = row.get("media_attachments")
            if isinstance(media_raw, str):
                try:
                    media_list = json.loads(media_raw) if media_raw.strip() else []
                except Exception:
                    media_list = []
            elif isinstance(media_raw, list):
                media_list = media_raw
            else:
                media_list = []

            comments.append({
                "id": row["id"],
                "post_id": row["post_id"],
                "username": row["username"],
                "text_comment": row["text_comment"],
                "text": row["text_comment"],
                "comments_level": row.get("comments_level", 0),
                "parent_comment": row.get("parent_comment"),
                "media_attachments": media_list,
                "media_list": media_list,
                "avatar_url": row.get("avatar_url", "")
            })

        return jsonify(comments), 200
    except Exception as e:
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        cur.close()
        conn.close()