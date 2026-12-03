import os
import psycopg2
from psycopg2.extras import RealDictCursor
from flask import Blueprint, request, jsonify

notifications_blueprint = Blueprint("notifications", __name__)


def get_database_url():
    return os.getenv("DATABASE_URL")


def get_db():
    db_url = get_database_url()
    if not db_url:
        raise RuntimeError("DATABASE_URL is not set")
    return psycopg2.connect(db_url, cursor_factory=RealDictCursor)


def create_db():
    db_url = get_database_url()
    if not db_url:
        return
    conn = None
    cur = None
    try:
        conn = psycopg2.connect(db_url, cursor_factory=RealDictCursor)
        cur = conn.cursor()
        cur.execute("""
            CREATE TABLE IF NOT EXISTS notifications (
                id SERIAL PRIMARY KEY,
                receiver TEXT NOT NULL,
                from_user TEXT,
                datetime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                type TEXT,
                content TEXT,
                read BOOLEAN DEFAULT FALSE
            )
        """)
        conn.commit()
    except Exception as e:
        if conn:
            try:
                conn.rollback()
            except Exception:
                pass
        print(f"[ERRO create_db notifications]: {repr(e)}", flush=True)
    finally:
        if cur:
            try:
                cur.close()
            except Exception:
                pass
        if conn:
            try:
                conn.close()
            except Exception:
                pass


def _parse_read_flag(val):
    if isinstance(val, bool):
        return val
    if isinstance(val, (int, float)):
        return val != 0
    if val is None:
        return False
    return str(val).strip().lower() in ("true", "1", "t", "yes")


@notifications_blueprint.route("/notifications", methods=["POST"])
def notifications():
    data = request.get_json(silent=True) or {}
    username = data.get("username")

    if not username:
        return jsonify([]), 200

    username = str(username).strip()
    if not username:
        return jsonify([]), 200

    conn = None
    cur = None
    try:
        conn = get_db()
        cur = conn.cursor()
        cur.execute(
            """
            SELECT id, receiver, from_user, datetime, type, content, read
            FROM notifications
            WHERE receiver = %s
              AND (
                  read IS NULL
                  OR LOWER(read::text) IN ('false', '0', 'f', 'no', '')
              )
            ORDER BY id DESC
            """,
            (username,)
        )
        result = cur.fetchall()

        notifications_list = []
        for row in result:
            notifications_list.append({
                #removed notifications for now
                "s": {
                    "id": row["id"],
                    "receiver": row["receiver"],
                    "from_user": row["from_user"],
                    "datetime": str(row["datetime"]) if row["datetime"] else None,
                    "type": row["type"],
                    "content": row["content"],
                    "read": _parse_read_flag(row["read"])
                }
            })

        return jsonify(notifications_list), 200
    except Exception as e:
        if conn:
            try:
                conn.rollback()
            except Exception:
                pass
        print(f"[ERRO /notifications]: {repr(e)}", flush=True)
        return jsonify({"error": "Server error", "details": str(e)}), 500
    finally:
        if cur:
            try:
                cur.close()
            except Exception:
                pass
        if conn:
            try:
                conn.close()
            except Exception:
                pass


@notifications_blueprint.route("/set-read-notification", methods=["POST"])
def set_read():
    data = request.get_json(silent=True) or {}
    id_notif = data.get("id")

    if id_notif is None:
        return jsonify({"error": "Missing notification id"}), 400

    try:
        id_notif = int(id_notif)
    except (ValueError, TypeError):
        return jsonify({"error": "Invalid ID format"}), 400

    conn = None
    cur = None
    try:
        conn = get_db()
        cur = conn.cursor()
        cur.execute("UPDATE notifications SET read = 'true' WHERE id = %s", (id_notif,))
        conn.commit()
        return jsonify({"status": "success"}), 200
    except Exception as e:
        if conn:
            try:
                conn.rollback()
            except Exception:
                pass
        print(f"[ERRO /set-read-notification]: {repr(e)}", flush=True)
        return jsonify({"error": "Server error", "details": str(e)}), 500
    finally:
        if cur:
            try:
                cur.close()
            except Exception:
                pass
        if conn:
            try:
                conn.close()
            except Exception:
                pass