import os
import dotenv
import psycopg2
from psycopg2.extras import RealDictCursor
from flask import Blueprint, g, jsonify, request
from datetime import datetime
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
env_path = os.path.join(BASE_DIR, "backend.env")
if os.path.exists(env_path):
    dotenv.load_dotenv(env_path)

os.makedirs(MEDIA_STORAGE_DIR, exist_ok=True)
MY_DOMINIO_PROXY = os.getenv("MY_DOMINIO_PROXY", "").strip()


DATABASE_URL = os.getenv("DATABASE_URL")
inbox_bp = Blueprint("inbox_bp", __name__)

def get_db():
    return psycopg2.connect(DATABASE_URL, cursor_factory=RealDictCursor)
def create_db():
    conn = get_db()
    cur = conn.cursor()
    cur.execute("""CREATE TABLE IF NOT EXISTS inbox_notifications(
        author TEXT NOT NULL,
        username TEXT NOT NULL,
        category TEXT NOT NULL,
        link_content TEXT,
        id SERIAL PRIMARY KEY)""")
    conn.commit()
    cur.close()
    conn.close()
create_db()
def register_action(author, username, category, link_content):
    try:
        conn = get_db()
        cur = conn.cursor()
        cur.execute("""INSERT INTO inbox_notifications(
                author, username, category, link_content)
                VALUES(%s, %s, %s, %s)""",(author, username, category, link_content))
        return "action registred in inbox"
    except:
        return "error in database"
    finally:
        conn.commit()
        cur.close()
        conn.close()
@inbox_bp.route("/inbox-notification", methods=["POST"])
def inbox_notifications():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if not username or username != getattr(g, "username", None):
        return jsonify({"error": "unauthorized"}), 401

    try:
        page = int(data.get("page") or 1)
        if page < 1:
            page = 1
    except (TypeError, ValueError):
        page = 1

    limit = 20
    offset = (page - 1) * limit

    conn = None
    cur = None
    try:
        conn = get_db()
        cur = conn.cursor()

        cur.execute(
            """
            SELECT id, author, username, category, link_content
            FROM inbox_notifications
            WHERE username = %s
            ORDER BY id DESC
            LIMIT %s OFFSET %s
            """,
            (username, limit, offset),
        )
        notifications = cur.fetchall()

        cur.execute(
            "SELECT COUNT(*) AS total FROM inbox_notifications WHERE username = %s",
            (username,),
        )
        total_row = cur.fetchone()
        total = total_row["total"] if total_row else 0

        return jsonify({
            "page": page,
            "limit": limit,
            "total": total,
            "has_more": (offset + len(notifications)) < total,
            "notifications": notifications,
        }), 200
    except Exception as e:
        return jsonify({"error": "error in database", "details": str(e)}), 500
    finally:
        if cur:
            cur.close()
        if conn:
            conn.close()
