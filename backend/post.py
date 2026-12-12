import os
import re
import json
import random
import requests
from PIL import ImageFile
import psycopg2
from psycopg2.extras import RealDictCursor
from datetime import datetime
from urllib.parse import urlparse, parse_qs
from concurrent.futures import ThreadPoolExecutor, as_completed
from flask import Blueprint, request, jsonify, g, render_template
from dotenv import load_dotenv
import notificationsModule
import traceback
import linkosModule
import mentions_module
from embed_extractor import extract_embed_from_text

base_dir = os.path.dirname(os.path.abspath(__file__))
json_path = os.path.join(base_dir, "backend.json")

with open(json_path, "r") as f:
    modules_flags = json.load(f)

root_flags = modules_flags["modules-flags"]
redis = False
r = None

if root_flags.get("redis"):
    import redis as redis_lib
    redis = True
    REDIS_URL = os.getenv("REDIS_URL")
    if REDIS_URL:
        r = redis_lib.Redis.from_url(REDIS_URL, decode_responses=True)
if root_flags.get("twitter"):
    import twitter_federation.posts as twitter
if root_flags.get("threads"):
    import threads_federation.app as threads
if root_flags.get("bluesky-federation"):
    import bluesky_federation.posts as bluesky
if root_flags.get("reddit-federation"):
    import reddit_federation.posts as reddit
if root_flags.get("mastodon-federation"):
    import mastodon_federation.posts as mastodon

post_bp = Blueprint("post", __name__)
load_dotenv("backend.env")
DATABASE_URL = os.getenv("DATABASE_URL")
MY_DOMINIO_PROXY = os.getenv("MY_DOMINIO_PROXY", "http://luiz.nekomist.ovh").rstrip("/")

bg_executor = ThreadPoolExecutor(max_workers=5)


def get_db():
    db_url = os.getenv("DATABASE_URL")
    if not db_url:
        raise ValueError("[ERRO CRÍTICO] DATABASE_URL não está definida nas variáveis de ambiente!")
    return psycopg2.connect(db_url, cursor_factory=RealDictCursor)


def extract_video_uuid_from_url(media_url):
    if not media_url or not isinstance(media_url, str):
        return None
    m = re.search(r"/(?:v|videos)/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})", media_url)
    return m.group(1) if m else None


def resolve_video_thumbnail_url(media_url, existing_thumb=""):
    if existing_thumb and isinstance(existing_thumb, str) and existing_thumb.strip() and existing_thumb.strip().lower() != "null":
        return existing_thumb.strip()
    vid_uuid = extract_video_uuid_from_url(media_url)
    if vid_uuid:
        base = MY_DOMINIO_PROXY or "http://luiz.nekomist.ovh"
        return f"{base}/videos/{vid_uuid}/thumb.jpg"
    return ""


def get_image_dimensions(url):
    if not url or not isinstance(url, str) or not url.startswith(("http://", "https://")):
        return "", ""
    try:
        response = requests.get(url, stream=True, timeout=2.5, headers={"User-Agent": "LinkaBackend/1.0"})
        if response.status_code == 200:
            parser = ImageFile.Parser()
            for chunk in response.iter_content(chunk_size=1024):
                parser.feed(chunk)
                if parser.image:
                    w, h = parser.image.size
                    return str(w), str(h)
                if len(chunk) == 0:
                    break
    except Exception as e:
        print(f"[DEBUG MEDIA DIMENSIONS ERROR] {url}: {e}")
    return "", ""


def process_dimensions_in_background(post_id, main_media, media_items):
    if not DATABASE_URL:
        return
    conn = get_db()
    cur = conn.cursor()
    try:
        if main_media:
            w, h = get_image_dimensions(main_media)
            if w and h:
                cur.execute(
                    "UPDATE posts SET width = %s, heigth = %s WHERE id = %s",
                    (w, h, post_id)
                )

        if media_items and isinstance(media_items, list):
            for item in media_items:
                media_url = item.get("media_url")
                item_id = item.get("id")
                if media_url and item_id:
                    w, h = get_image_dimensions(media_url)
                    if w and h:
                        cur.execute(
                            "UPDATE post_media SET width = %s, heigth = %s WHERE id = %s",
                            (w, h, item_id)
                        )

        conn.commit()
    except Exception as e:
        conn.rollback()
        print(f"[BACKGROUND TASK ERROR] Falha ao processar post #{post_id}: {e}")
    finally:
        cur.close()
        conn.close()


def check_and_update_missing_dimensions():
    if not DATABASE_URL:
        return
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT id, media 
            FROM posts 
            WHERE media IS NOT NULL 
              AND media != '' 
              AND (width IS NULL OR width = '' OR heigth IS NULL OR heigth = '')
        """)
        missing_posts = cur.fetchall()

        for post in missing_posts:
            post_id = post["id"]
            media_url = post["media"]
            w, h = get_image_dimensions(media_url)
            if w and h:
                cur.execute(
                    "UPDATE posts SET width = %s, heigth = %s WHERE id = %s",
                    (w, h, post_id)
                )

        cur.execute("""
            SELECT id, media_url 
            FROM post_media 
            WHERE media_url IS NOT NULL 
              AND media_url != '' 
              AND (width IS NULL OR width = '' OR heigth IS NULL OR heigth = '')
        """)
        missing_media = cur.fetchall()

        for media in missing_media:
            media_id = media["id"]
            media_url = media["media_url"]
            w, h = get_image_dimensions(media_url)
            if w and h:
                cur.execute(
                    "UPDATE post_media SET width = %s, heigth = %s WHERE id = %s",
                    (w, h, media_id)
                )

        conn.commit()
        print("[INIT TASK] Dimensões das imagens antigas verificadas e atualizadas no banco com sucesso!")
    except Exception as e:
        conn.rollback()
        print(f"[INIT TASK ERROR] Erro na verificação inicial de dimensões: {e}")
    finally:
        cur.close()
        conn.close()


def create_db():
    if not DATABASE_URL:
        return
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            CREATE TABLE IF NOT EXISTS federated_posts(
                id SERIAL PRIMARY KEY,
                federation_name TEXT,
                text_post TEXT,
                username TEXT,
                post_id TEXT,
                created_at TEXT,
                platform TEXT
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS posts(
                id SERIAL PRIMARY KEY,
                username TEXT,
                media TEXT,
                media_type TEXT,
                width TEXT,
                heigth TEXT,
                thumbnail TEXT,
                text_post TEXT,
                datetime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                repost_id INTEGER,
                repost_username TEXT,
                repost_text TEXT,
                repost_datetime TEXT,
                repost_media_url TEXT,
                repost_media_width TEXT,
                repost_media_height TEXT
            )
        """)
        repost_columns = [
            ("repost_id", "INTEGER"),
            ("repost_username", "TEXT"),
            ("repost_text", "TEXT"),
            ("repost_datetime", "TEXT"),
            ("repost_media_url", "TEXT"),
            ("repost_media_width", "TEXT"),
            ("repost_media_height", "TEXT")
        ]
        for col_name, col_type in repost_columns:
            cur.execute(f"ALTER TABLE posts ADD COLUMN IF NOT EXISTS {col_name} {col_type}")

        cur.execute("""
            CREATE TABLE IF NOT EXISTS post_media(
                id SERIAL PRIMARY KEY,
                post_id INTEGER REFERENCES posts(id) ON DELETE CASCADE,
                media_url TEXT,
                media_type TEXT,
                thumbnail TEXT,
                width TEXT,
                heigth TEXT
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS stars(
                id SERIAL PRIMARY KEY,
                post_id INTEGER,
                username TEXT,
                UNIQUE(post_id, username)
            )
        """)
        cur.execute("""
            CREATE TABLE IF NOT EXISTS comments(
                id SERIAL PRIMARY KEY,
                text_comment TEXT,
                post_id INTEGER,
                level_comment INTEGER,
                image TEXT,
                width TEXT,
                height TEXT,
                replied_comment TEXT,
                username TEXT
            )
        """)
        conn.commit()
    except Exception as e:
        conn.rollback()
        print(f"[ERRO create_db posts]: {e}")
    finally:
        cur.close()
        conn.close()


bg_executor.submit(check_and_update_missing_dimensions)


def get_relative_time(post_date):
    if not post_date:
        return ""
    if isinstance(post_date, str):
        try:
            post_date = datetime.strptime(post_date, "%Y-%m-%d %H:%M:%S")
        except ValueError:
            try:
                post_date = datetime.fromisoformat(post_date)
            except ValueError:
                return post_date

    now = datetime.now()
    diff = now - post_date
    seconds = int(diff.total_seconds())

    if seconds < 60:
        return "just now"
    
    minutes = seconds // 60
    if minutes < 60:
        return f"{minutes} minutes ago"
    
    hours = minutes // 60
    if hours < 24:
        return f"{hours} hours ago"
    
    days = hours // 24
    if days < 30:
        return f"{days} days ago"
    
    months = days // 30
    if months < 12:
        return f"{months} month ago" if months == 1 else f"{months} months ago"
    
    years = days // 365
    return f"{years} year ago" if years == 1 else f"{years} years ago"


def parse_media_list(media_raw, media_type_raw, width_raw, height_raw, default_thumb=""):
    media_items = []
    if not media_raw:
        return media_items

    if isinstance(media_raw, str) and media_raw.strip().startswith("["):
        try:
            parsed = json.loads(media_raw)
            if isinstance(parsed, list):
                for item in parsed:
                    if isinstance(item, dict):
                        m_url = item.get("media_url", item.get("url", ""))
                        m_type = item.get("media_type", "image")
                        thumb = resolve_video_thumbnail_url(
                            m_url,
                            item.get("thumbnail") or item.get("thumbnail_url") or default_thumb
                        ) if (m_type == "video" or extract_video_uuid_from_url(m_url)) else (item.get("thumbnail") or default_thumb or "")
                        media_items.append({
                            "media_url": m_url,
                            "media_type": m_type,
                            "width": str(item.get("width", "")),
                            "heigth": str(item.get("heigth", item.get("height", ""))),
                            "thumbnail": thumb,
                            "thumbnail_url": thumb
                        })
                    elif isinstance(item, str):
                        thumb = resolve_video_thumbnail_url(item, default_thumb) if extract_video_uuid_from_url(item) else (default_thumb or "")
                        media_items.append({
                            "media_url": item,
                            "media_type": "image",
                            "width": "",
                            "heigth": "",
                            "thumbnail": thumb,
                            "thumbnail_url": thumb
                        })
                return media_items
        except Exception:
            pass

    if isinstance(media_raw, str) and "," in media_raw:
        urls = [u.strip() for u in media_raw.split(",") if u.strip()]
        for u in urls:
            m_type = media_type_raw or "image"
            thumb = resolve_video_thumbnail_url(u, default_thumb) if (m_type == "video" or extract_video_uuid_from_url(u)) else (default_thumb or "")
            media_items.append({
                "media_url": u,
                "media_type": m_type,
                "width": str(width_raw or ""),
                "heigth": str(height_raw or ""),
                "thumbnail": thumb,
                "thumbnail_url": thumb
            })
        return media_items

    m_type = media_type_raw or "image"
    thumb = resolve_video_thumbnail_url(media_raw, default_thumb) if (m_type == "video" or extract_video_uuid_from_url(media_raw)) else (default_thumb or "")
    media_items.append({
        "media_url": media_raw,
        "media_type": m_type,
        "width": str(width_raw or ""),
        "heigth": str(height_raw or ""),
        "thumbnail": thumb,
        "thumbnail_url": thumb
    })
    return media_items


def build_post_embed(text_content, has_media):
    if has_media or not text_content:
        return None
    clean_text = re.sub(r'\[IMAGE\]\s*.*', '', text_content).strip()
    if not clean_text or "http" not in clean_text:
        return None
    try:
        return extract_embed_from_text(clean_text, r if root_flags.get("redis") else None)
    except Exception as e:
        print(f"[EMBED EXTRACT ERROR]: {e}")
        return None


def build_repost_payload(row):
    repost_id = row.get("repost_id")
    if not repost_id:
        return None
    repost_dt = row.get("repost_datetime") or ""
    return {
        "original_id": repost_id,
        "username": row.get("repost_username") or "",
        "avatar_url": row.get("repost_avatar_url") or "",
        "text_post": row.get("repost_text") or "",
        "datetime": str(repost_dt) if repost_dt else "",
        "relative_datetime": get_relative_time(repost_dt),
        "media_url": row.get("repost_media_url") or "",
        "width": row.get("repost_media_width") or "",
        "heigth": row.get("repost_media_height") or ""
    }


@post_bp.route("/view-profile-posts", methods=["POST"])
def view_profile_posts():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    if isinstance(username, list) and len(username) > 0:
        username = username[0]
    username = str(username).strip() if username else ""
    
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT p.id, p.username, p.text_post, p.datetime,
                   p.repost_id, p.repost_username, p.repost_text, p.repost_datetime,
                   p.repost_media_url, p.repost_media_width, p.repost_media_height,
                   rm."ProfilePicture" AS repost_avatar_url
            FROM posts p
            LEFT JOIN profile rm ON p.repost_username = rm.username
            WHERE p.username = %s
            ORDER BY p.datetime DESC
        """, (username,))
        result = cur.fetchall()

        posts = []
        for single_posts in result:
            dt_val = str(single_posts["datetime"]) if single_posts["datetime"] else ""
            repost_obj = build_repost_payload(single_posts)
            posts.append({
                "id": single_posts["id"],
                "username": single_posts["username"],
                "text_post": single_posts["text_post"],
                "datetime": dt_val,
                "relative_datetime": get_relative_time(single_posts["datetime"]),
                "repost": repost_obj,
                "repost_id": single_posts.get("repost_id"),
                "repost_username": single_posts.get("repost_username") or "",
                "repost_text": single_posts.get("repost_text") or "",
                "repost_media_url": single_posts.get("repost_media_url") or "",
                "repost_avatar_url": single_posts.get("repost_avatar_url") or ""
            })
        return jsonify(posts), 200
    finally:
        cur.close()
        conn.close()


@post_bp.route("/view-post", methods=["POST"])
def view_post():
    data = request.get_json(silent=True) or {}
    post_id = data.get("post_id")
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT p.*, rm."ProfilePicture" AS repost_avatar_url
            FROM posts p
            LEFT JOIN profile rm ON p.repost_username = rm.username
            WHERE p.id = %s
        """, (post_id,))
        posts = cur.fetchall()
        
        result = []
        for row in posts:
            res = dict(row)
            if res.get("datetime"):
                res["datetime"] = str(res["datetime"])
            res["repost"] = build_repost_payload(res)
            result.append(res)
            
        return jsonify(result), 200
    finally:
        cur.close()
        conn.close()


@post_bp.route("/post/<int:post_id>", methods=["GET"])
def share_post_page(post_id):
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT 
                p.id, 
                p.username, 
                p.text_post, 
                p.datetime, 
                p.media,
                p.media_type,
                p.thumbnail,
                p.repost_username,
                p.repost_text,
                p.repost_media_url,
                m."ProfilePicture" AS avatar_url,
                (SELECT COUNT(*) FROM stars s WHERE s.post_id = p.id) AS star_count,
                (SELECT COUNT(*) FROM comments c WHERE c.post_id = p.id) AS comment_count
            FROM posts p
            LEFT JOIN profile m ON p.username = m.username
            WHERE p.id = %s
        """, (post_id,))
        post = cur.fetchone()

        if not post:
            return render_template("shared_post.html", post=None), 404

        cur.execute("""
            SELECT media_url, media_type, thumbnail
            FROM post_media
            WHERE post_id = %s
            ORDER BY id ASC
        """, (post_id,))
        media_rows = cur.fetchall()

        text_content = post["text_post"] or ""
        match = re.search(r'\[IMAGE\]\s*(.*)', text_content)
        clean_text = re.sub(r'\[IMAGE\]\s*.*', '', text_content).strip()

        main_media_url = match.group(1).strip() if match else (post["media"] or "")
        main_media_type = "image" if match else (post["media_type"] or "image")

        media_list = []
        if media_rows:
            for row in media_rows:
                m_type = row["media_type"] or "image"
                thumb = resolve_video_thumbnail_url(row["media_url"], row["thumbnail"] or "") if (m_type == "video" or extract_video_uuid_from_url(row["media_url"])) else (row["thumbnail"] or "")
                media_list.append({
                    "media_url": row["media_url"],
                    "media_type": m_type,
                    "thumbnail": thumb
                })
        elif main_media_url:
            media_list = parse_media_list(main_media_url, main_media_type, "", "", default_thumb=post["thumbnail"] or "")

        og_image = ""
        if media_list:
            first = media_list[0]
            og_image = first.get("thumbnail") or first.get("media_url") or ""
        if not og_image:
            og_image = post["avatar_url"] or ""

        post_data = {
            "id": post["id"],
            "username": post["username"],
            "avatar_url": post["avatar_url"] or "",
            "text_post": clean_text,
            "datetime": str(post["datetime"]) if post["datetime"] else "",
            "relative_datetime": get_relative_time(post["datetime"]),
            "star_count": post["star_count"] or 0,
            "comment_count": post["comment_count"] or 0,
            "media_list": media_list,
            "og_image": og_image,
            "share_url": request.url,
            "repost_username": post["repost_username"],
            "repost_text": post["repost_text"],
            "repost_media_url": post["repost_media_url"]
        }

        return render_template("shared_post.html", post=post_data), 200
    finally:
        cur.close()
        conn.close()


@post_bp.route("/comments", methods=["POST"])
def new_comment():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    current_user = getattr(g, "username", None)

    if username and username == current_user:
        text_comment = data.get("text_comment") or data.get("text_post")
        post_id = data.get("post_id")
        raw_replied = data.get("replied_comment")
        image = data.get("image")
        width = data.get("width")
        height = data.get("height")
        if not text_comment or not post_id:
            return jsonify({"status": "the informations is empty"}), 400

        replied_comment = None
        level_comment = 0

        if raw_replied is not None and str(raw_replied).strip() != "" and str(raw_replied).strip().lower() != "null":
            try:
                replied_comment = int(raw_replied)
                level_comment = 1
            except (ValueError, TypeError):
                return jsonify({"status": "invalid replied_comment"}), 400

        conn = get_db()
        cur = conn.cursor()
        try:
            if replied_comment is not None:
                cur.execute(
                    "SELECT id FROM comments WHERE id = %s AND post_id = %s",
                    (replied_comment, post_id)
                )
                parent = cur.fetchone()
                if not parent:
                    return jsonify({"status": "parent comment not found"}), 404

            cur.execute(
                """
                INSERT INTO comments
                (image, width, height, text_comment, username, post_id, level_comment, replied_comment)
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s)
                """,
                (image, width, height, text_comment, username, post_id, level_comment, replied_comment)
            )
            cur.execute("SELECT username FROM posts WHERE id = %s", (post_id,))
            op = cur.fetchone()
            conn.commit()

            linkosModule.add_linkos(username, 2)
            post_owner = op["username"] if op else None
            date = datetime.now()
            if post_owner:
                notificationsModule.CreateNotification(username, post_owner, date, "comment", text_comment)

            if root_flags.get("redis") and r:
                try:
                    r.delete("feed:home:page_1")
                except Exception:
                    pass

            return jsonify({"status": "the comment has been created with sucess!"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()
    else:
        return jsonify({"status": "forbidden"}), 403


@post_bp.route("/edit-post", methods=["POST"])
def edit_post():
    data = request.get_json(silent=True) or {}
    username = getattr(g, "username", None)
    if username and data.get("username") == username:
        text_post = data.get("text_post")
        post_id = data.get("post_id")
        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute(
                "UPDATE posts SET text_post = %s WHERE id = %s AND username = %s",
                (text_post, post_id, username)
            )
            if cur.rowcount == 0:
                conn.rollback()
                return jsonify({"status": "post not found"}), 404
            conn.commit()

            if root_flags.get("redis") and r:
                try:
                    r.delete("feed:home:page_1")
                except Exception:
                    pass

            return jsonify({"status": "the post has edited"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()
    else:
        return jsonify({"status": "forbidden"}), 403


@post_bp.route("/delete-post", methods=["POST"])
def delete_post():
    data = request.get_json(silent=True) or {}
    username = getattr(g, "username", None)
    if username and data.get("username") == username:
        post_id = data.get("post_id")
        conn = get_db()
        cur = conn.cursor()
        try:
            cur.execute("DELETE FROM posts WHERE id = %s AND username = %s", (post_id, username))
            if cur.rowcount == 0:
                conn.rollback()
                return jsonify({"status": "post not found"}), 404
            cur.execute("DELETE FROM post_media WHERE post_id = %s", (post_id,))
            conn.commit()

            if root_flags.get("redis") and r:
                try:
                    r.delete("feed:home:page_1")
                except Exception:
                    pass

            return jsonify({"status": "the post has deleted"}), 200
        except Exception as e:
            conn.rollback()
            return jsonify({"status": "error", "message": str(e)}), 500
        finally:
            cur.close()
            conn.close()
    else:
        return jsonify({"status": "forbidden"}), 403


@post_bp.route("/view-comments", methods=["POST"])
def view_comments():
    data = request.get_json(silent=True) or {}
    post_id = data.get("post_id")
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            """
            SELECT id, username, text_comment, post_id, level_comment, replied_comment, image, width, height
            FROM comments
            WHERE post_id = %s
            ORDER BY id ASC
            """,
            (post_id,)
        )
        rows = cur.fetchall()

        comments = []
        for row in rows:
            comments.append({
                "username": row["username"],
                "text_comment": row["text_comment"],
                "post_id": row["post_id"],
                "replied_comment": row["replied_comment"],
                "level_comment": row["level_comment"],
                "comment_id": row["id"],
                "image": row["image"] or "",
                "width": row["width"] or "",
                "height": row["height"] or ""
            })
        return jsonify({"comments": comments}), 200
    finally:
        cur.close()
        conn.close()


def get_internal_feed_posts():
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT p.id, p.username, p.text_post, p.datetime,
                   p.repost_id, p.repost_username, p.repost_text, p.repost_datetime,
                   p.repost_media_url, p.repost_media_width, p.repost_media_height,
                   rm."ProfilePicture" AS repost_avatar_url
            FROM posts p
            LEFT JOIN profile rm ON p.repost_username = rm.username
            ORDER BY p.id DESC
        """)
        posts = cur.fetchall()

        lista_posts = []
        for post in posts:
            repost_obj = build_repost_payload(post)
            lista_posts.append({
                "id": post["id"],
                "username": post["username"],
                "text_post": post["text_post"],
                "datetime": str(post["datetime"]) if post["datetime"] else "",
                "repost": repost_obj,
                "repost_id": post.get("repost_id"),
                "repost_username": post.get("repost_username") or "",
                "repost_text": post.get("repost_text") or "",
                "repost_media_url": post.get("repost_media_url") or "",
                "repost_avatar_url": post.get("repost_avatar_url") or ""
            })
        return lista_posts
    finally:
        cur.close()
        conn.close()


def fetch_single_federation(node_url):
    parsed = urlparse(node_url)
    netloc = parsed.netloc.lower()
    path = parsed.path.rstrip('/')

    is_local_node = any(domain in netloc for domain in [
        "linka-project.onrender.com",
        "linkaproject.pythonanywhere.com",
        "127.0.0.1",
        "localhost"
    ]) or netloc.startswith("192.168.")

    if is_local_node:
        try:
            if path == "/feed":
                return get_internal_feed_posts() 

            elif path.startswith("/feed/threads"):
                if root_flags.get("threads") and 'threads' in globals():
                    query_params = parse_qs(parsed.query)
                    
                    if "/search" in path:
                        search_term = query_params.get("q", query_params.get("g", ["brasil"]))[0]
                        if hasattr(threads, "fetch_threads_search_fast"):
                            return threads.fetch_threads_search_fast(query=search_term, limit=20)
                    else:
                        if hasattr(threads, "fetch_threads_posts"):
                            return threads.fetch_threads_posts(limit=20)

            elif path.startswith("/feed/twitter"):
                if (root_flags.get("twitter") or root_flags.get("twitter-federation")) and 'twitter' in globals():
                    query_params = parse_qs(parsed.query)
                    
                    if "/search" in path:
                        search_term = query_params.get("q", query_params.get("g", ["android"]))[0]
                        if hasattr(twitter, "fetch_twitter_search_fast"):
                            posts = twitter.fetch_twitter_search_fast(query=search_term, limit=20)
                            for p in (posts or []):
                                if isinstance(p, dict):
                                    p["platform"] = "twitter"
                            return posts
                    else:
                        user_target = query_params.get("user", query_params.get("username", ["choquei"]))[0]
                        if hasattr(twitter, "fetch_twitter_user_posts"):
                            posts = twitter.fetch_twitter_user_posts(username=user_target, limit=20)
                            for p in (posts or []):
                                if isinstance(p, dict):
                                    p["platform"] = "twitter"
                            return posts

            elif path.startswith("/feed/reddit/"):
                if root_flags.get("reddit-federation") and 'reddit' in globals():
                    sub_name = path.replace("/feed/reddit/", "")
                    if hasattr(reddit, "fetch_reddit_posts"):
                        posts = reddit.fetch_reddit_posts(subreddit=sub_name)
                        for p in (posts or []):
                            if isinstance(p, dict):
                                p["platform"] = "reddit"
                        return posts

            elif path.startswith("/feed/mastodon/"):
                if root_flags.get("mastodon-federation") and 'mastodon' in globals():
                    tag_name = path.replace("/feed/mastodon/", "")
                    if hasattr(mastodon, "fetch_mastodon_posts"):
                        posts = mastodon.fetch_mastodon_posts(tag=tag_name, limit=100)
                        for p in (posts or []):
                            if isinstance(p, dict):
                                p["platform"] = "mastodon"
                        return posts

            elif path.startswith("/feed/bluesky/"):
                if root_flags.get("bluesky-federation") and 'bluesky' in globals():
                    tag_name = path.replace("/feed/bluesky/", "")
                    if hasattr(bluesky, "fetch_bluesky_posts"):
                        posts = bluesky.fetch_bluesky_posts(query=tag_name, limit=100)
                        for p in (posts or []):
                            if isinstance(p, dict):
                                p["platform"] = "bluesky"
                        return posts

        except Exception as e:
            print(f"DEBUG - Erro na rota interna {path}: {e}")
            return None

        return None

    try:
        response = requests.get(node_url, timeout=2.5)
        if response.status_code == 200:
            return response.json()
    except Exception as e:
        print(f"DEBUG - Erro na requisição externa {node_url}: {e}")
        return None

    return None


def parse_datetime_flexible(dt_str):
    if not dt_str:
        return datetime.min
    if isinstance(dt_str, (int, float)):
        return datetime.fromtimestamp(dt_str)
    
    dt_clean = str(dt_str).replace('T', ' ').replace('Z', '')
    
    formats = [
        '%Y-%m-%d %H:%M:%S',
        '%Y-%m-%d %H:%M:%S.%f',
        '%Y-%m-%d'
    ]
    for fmt in formats:
        try:
            return datetime.strptime(dt_clean, fmt)
        except ValueError:
            pass
    return datetime.min


def sort_and_interleave_posts(all_posts):
    for post in all_posts:
        post['_dt_obj'] = parse_datetime_flexible(post.get('datetime'))
    sorted_posts = sorted(all_posts, key=lambda x: x['_dt_obj'], reverse=True)

    final_feed = []
    consecutive_count = 0
    last_platform = None

    while sorted_posts:
        chosen_idx = 0
        if consecutive_count >= 2 and len(sorted_posts) > 1:
            for idx in range(1, min(6, len(sorted_posts))):
                if sorted_posts[idx].get('platform') != last_platform:
                    chosen_idx = idx
                    break

        post = sorted_posts.pop(chosen_idx)
        current_platform = post.get('platform', 'unknown')

        del post['_dt_obj']
        final_feed.append(post)

        if current_platform == last_platform:
            consecutive_count += 1
        else:
            consecutive_count = 1
            last_platform = current_platform

    return final_feed


@post_bp.route("/view-external-posts", methods=["POST"])
def view_external_posts():
    data = request.get_json(silent=True) or {}
    urls = data.get("urls")
    filters = data.get("filters")
    if not urls or not isinstance(urls, list):
        return jsonify({"error": "url invalid or bad formatted"}), 400

    if len(urls) > 50:
        return jsonify({"status": "max limit with federation url"}), 400

    aggregated_posts = []

    with ThreadPoolExecutor(max_workers=20) as executor:
        futures = [executor.submit(fetch_single_federation, url) for url in urls]
        
        for future in as_completed(futures):
            try:
                result = future.result()
                if not result:
                    continue
                posts_list = []
                if isinstance(result, list):
                    posts_list = result
                elif isinstance(result, dict) and "posts" in result and isinstance(result["posts"], list):
                    posts_list = result["posts"]

                for post in posts_list:
                    if not isinstance(post, dict):
                        continue
                    text = post.get("text_post", "")
                    if filters:
                        if isinstance(filters, list) and any(f.lower() in text.lower() for f in filters if f):
                            continue
                        elif isinstance(filters, str) and filters.lower() in text.lower():
                            continue

                    aggregated_posts.append(post)

            except Exception as e:
                print(f"DEBUG - Erro na thread: {e}")

    if not aggregated_posts:
        return jsonify([]), 200

    aggregated_posts = sort_and_interleave_posts(aggregated_posts)
    formated_feed = []
    for index, post in enumerate(aggregated_posts, start=1):
        if isinstance(post, dict):
            post["id"] = index
            if not post.get("embed") and not post.get("media_list"):
                embed_obj = build_post_embed(post.get("text_post", ""), False)
                if embed_obj:
                    post["embed"] = embed_obj
            formated_feed.append(post)

    return jsonify(formated_feed), 200


@post_bp.route("/new", methods=["POST"])
def new_post():
    try:
        data = request.get_json(silent=True) or {}

        username = data.get("username")
        current_user = getattr(g, "username", None)
        if username == current_user:
            text_post = data.get("text_post", "")
            media = data.get("media")
            media_type = data.get("media_type")
            datetime_post = data.get("datetime") or datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            width = data.get("width", "")
            heigth = data.get("heigth", "")

            repost = data.get("repost")
            original_id = None
            username_repost = None
            text_post_repost = None
            datetime_repost = None
            media_url_repost = None
            width_repost = ""
            height_repost = ""

            if isinstance(repost, dict) and repost:
                original_id = repost.get("original_id")
                username_repost = repost.get("username")
                text_post_repost = repost.get("text_post")
                datetime_repost = repost.get("datetime") or None
                media_attachments_repost = repost.get("media_attachments")
                if isinstance(media_attachments_repost, dict):
                    width_repost = str(media_attachments_repost.get("width", ""))
                    height_repost = str(media_attachments_repost.get("height", ""))
                    media_url_repost = media_attachments_repost.get("media_url")

            poll_data = data.get("poll")
            media_list_input = data.get("media_list") or data.get("media_attachments")

            match = re.search(r'\[IMAGE\]\s*(.*)', text_post)
            if match:
                media = match.group(1).strip()
                media_type = "image"

            if not username:
                return jsonify({"status": "username not send"}), 400

            if not text_post and not media and not media_list_input and not original_id and not poll_data:
                return jsonify({"status": "its not possible create a post with no cotent"}), 400

            if "@" in text_post:
                users_mention = re.findall(r'@([^\s]+)', text_post)
                for user in users_mention:
                    date = datetime.now()
                    notificationsModule.CreateNotification(username, user, date, "mention", f"{username} mentioned you in a post")
                    mentions_module.createMention(username, user, text_post, None, None, "post")

            main_media = media
            main_thumb = data.get("thumbnail") or data.get("thumbnail_url") or ""
            if not main_media and media_list_input and len(media_list_input) > 0:
                first_item = media_list_input[0]
                if isinstance(first_item, dict):
                    main_media = first_item.get("media_url") or first_item.get("url")
                    media_type = first_item.get("media_type", "image")
                    width = first_item.get("width", "")
                    heigth = first_item.get("heigth") or first_item.get("height", "")
                    main_thumb = first_item.get("thumbnail") or first_item.get("thumbnail_url") or main_thumb
                elif isinstance(first_item, str):
                    main_media = first_item

            if media_type == "video" or extract_video_uuid_from_url(main_media):
                main_thumb = resolve_video_thumbnail_url(main_media, main_thumb)

            conn = get_db()
            cur = conn.cursor()
            try:
                repost_columns = [
                    ("repost_id", "INTEGER"),
                    ("repost_username", "TEXT"),
                    ("repost_text", "TEXT"),
                    ("repost_datetime", "TEXT"),
                    ("repost_media_url", "TEXT"),
                    ("repost_media_width", "TEXT"),
                    ("repost_media_height", "TEXT")
                ]
                for col_name, col_type in repost_columns:
                    cur.execute(f"ALTER TABLE posts ADD COLUMN IF NOT EXISTS {col_name} {col_type}")

                cur.execute(
                    """
                    INSERT INTO posts(
                        username, text_post, datetime, media, media_type, width, heigth, thumbnail,
                        repost_id, repost_username, repost_text, repost_datetime,
                        repost_media_url, repost_media_width, repost_media_height
                    ) 
                    VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s) 
                    RETURNING id
                    """,
                    (
                        username, text_post, datetime_post, main_media, media_type,
                        str(width or ""), str(heigth or ""), main_thumb or None,
                        original_id, username_repost, text_post_repost, datetime_repost,
                        media_url_repost, width_repost, height_repost
                    )
                )
                post_id = cur.fetchone()["id"]

                if isinstance(poll_data, dict):
                    options = poll_data.get("options", [])
                    if isinstance(options, list) and len(options) >= 2:
                        cur.execute("""
                            CREATE TABLE IF NOT EXISTS poll (
                                id SERIAL PRIMARY KEY,
                                post_id TEXT,
                                title TEXT,
                                expires_at TIMESTAMP
                            )
                        """)
                        cur.execute("""
                            CREATE TABLE IF NOT EXISTS poll_options (
                                id SERIAL PRIMARY KEY,
                                poll_id INTEGER REFERENCES poll(id) ON DELETE CASCADE,
                                option_text TEXT,
                                votes_count INTEGER DEFAULT 0
                            )
                        """)

                        poll_title = poll_data.get("title") or text_post or "Poll"
                        duration_hours = int(poll_data.get("duration_hours", 24))
                        cur.execute(
                            """
                            INSERT INTO poll (post_id, title, username, expires_at)
                            VALUES (%s, %s, %s, NOW() + (%s || ' hours')::interval)
                            RETURNING id
                            """,
                            (str(post_id), poll_title, username, duration_hours)
                        )
                        poll_id = cur.fetchone()["id"]

                        for opt in options:
                            opt_text = str(opt).strip()
                            if opt_text:
                                cur.execute(
                                    """
                                    INSERT INTO poll_options (poll_id, option_text, votes_count)
                                    VALUES (%s, %s, 0)
                                    """,
                                    (poll_id, opt_text)
                                )

                background_media_items = []

                if media_list_input and isinstance(media_list_input, list):
                    for item in media_list_input:
                        if isinstance(item, dict):
                            m_url = item.get("media_url") or item.get("url")
                            m_type = item.get("media_type", "image")
                            m_w = str(item.get("width", ""))
                            m_h = str(item.get("heigth", item.get("height", "")))
                            m_thumb = item.get("thumbnail") or item.get("thumbnail_url") or ""
                        else:
                            m_url = str(item)
                            m_type = "image"
                            m_w = ""
                            m_h = ""
                            m_thumb = ""

                        if m_type == "video" or extract_video_uuid_from_url(m_url):
                            m_thumb = resolve_video_thumbnail_url(m_url, m_thumb)

                        if m_url:
                            cur.execute(
                                """
                                INSERT INTO post_media(post_id, media_url, media_type, width, heigth, thumbnail) 
                                VALUES (%s, %s, %s, %s, %s, %s) 
                                RETURNING id
                                """,
                                (post_id, m_url, m_type, m_w, m_h, m_thumb or None)
                            )
                            item_id = cur.fetchone()["id"]
                            if (not m_w or not m_h) and m_type != "video":
                                background_media_items.append({"id": item_id, "media_url": m_url})

                conn.commit()
            except Exception as e:
                conn.rollback()
                print("DB ERROR /new:", traceback.format_exc())
                return jsonify({"status": "error", "message": str(e)}), 500
            finally:
                cur.close()
                conn.close()

            if (main_media and media_type != "video" and (not width or not heigth)) or background_media_items:
                bg_executor.submit(
                    process_dimensions_in_background,
                    post_id,
                    main_media if (media_type != "video" and (not width or not heigth)) else None,
                    background_media_items
                )

            if root_flags.get("redis") and r:
                try:
                    r.delete("feed:home:page_1")
                except Exception:
                    pass

            linkosModule.add_linkos(username, "5")
            return jsonify({"status": "post created with sucess", "post_id": post_id}), 200
        else:
            return jsonify({"status": "forbidden"}), 403
    except Exception as e:
        print("ERROR /new:", traceback.format_exc())
        return jsonify({"status": "error", "message": str(e)}), 500


@post_bp.route("/trending-feed", methods=["GET"])
def trending_feed():
    posts_id = []
    posts = []
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT post_id, COUNT(id) as total_stars 
            FROM stars 
            GROUP BY post_id 
            ORDER BY total_stars DESC;
        """)
        result = cur.fetchall()
        for row in result:
            posts_id.append(row["post_id"])
            
        for i in posts_id:
            cur.execute("""
                SELECT p.*, rm."ProfilePicture" AS repost_avatar_url
                FROM posts p
                LEFT JOIN profile rm ON p.repost_username = rm.username
                WHERE p.id = %s
            """, (i,))
            result = cur.fetchall()
            for row in result:
                repost_obj = build_repost_payload(row)
                posts.append({
                    "id": row["id"],
                    "username": row["username"],
                    "text_post": row["text_post"],
                    "datetime": str(row["datetime"]) if row["datetime"] else "",
                    "relative_datetime": get_relative_time(row["datetime"]),
                    "repost": repost_obj,
                    "repost_id": row.get("repost_id"),
                    "repost_username": row.get("repost_username") or "",
                    "repost_text": row.get("repost_text") or "",
                    "repost_media_url": row.get("repost_media_url") or "",
                    "repost_avatar_url": row.get("repost_avatar_url") or ""
                })
        return jsonify(posts), 200
    finally:
        cur.close()
        conn.close()


@post_bp.route("/feed", methods=["GET"])
def feed():
    current_user = getattr(g, "username", None) or (request.args.get("username") or "").strip()

    # Por padrão mistura posts normais + posts das comunidades do usuário ("all").
    # Opcionalmente aceita ?scope=feed ou ?scope=communities se quiser filtrar no futuro.
    scope = (request.args.get("scope") or "all").strip().lower()
    if scope not in ("feed", "communities", "all"):
        scope = "all"

    has_page_param = 'page' in request.args
    has_limit_param = 'limit' in request.args

    if has_page_param or has_limit_param:
        page = request.args.get('page', default=1, type=int)
        limit = request.args.get('limit', default=20, type=int)
        if page < 1:
            page = 1
        if limit < 1:
            limit = 20
        offset = (page - 1) * limit
        cache_key = f"feed:home:{current_user}:scope_{scope}:by_id:page_{page}_limit_{limit}"
        sql_pagination = " LIMIT %s OFFSET %s"
        pagination_params = (limit, offset)
    else:
        cache_key = f"feed:home:{current_user}:scope_{scope}:by_id:all"
        sql_pagination = ""
        pagination_params = ()

    if root_flags.get("redis") and r:
        try:
            cached_feed = r.get(cache_key)
            if cached_feed:
                return cached_feed, 200, {"Content-Type": "application/json"}
        except Exception:
            pass

    conn = get_db()
    cur = conn.cursor()
    try:
        regular_feed_sql = """
            SELECT
                'post'::text AS source_type,
                p.id AS item_id,
                p.id,
                p.username,
                p.text_post,
                p.datetime,
                p.media,
                p.media_type,
                p.width,
                p.heigth,
                p.thumbnail,
                p.repost_id,
                p.repost_username,
                p.repost_text,
                p.repost_datetime,
                p.repost_media_url,
                p.repost_media_width,
                p.repost_media_height,
                rm."ProfilePicture" AS repost_avatar_url,
                m."ProfilePicture" AS avatar_url,
                COUNT(c.id) AS comment_count,
                EXISTS (
                    SELECT 1
                    FROM followers fl
                    WHERE fl.username = %s AND fl.follow_username = p.username
                ) AS is_following,
                NULL::integer AS community_id,
                NULL::text AS community_name,
                NULL::text AS community_icon,
                NULL::text AS raw_media_attachments,
                CASE
                    WHEN poll.id IS NULL THEN NULL
                    ELSE json_build_object(
                        'poll_id', poll.id,
                        'title', poll.title,
                        'expires_at', poll.expires_at,
                        'user_voted_option_id', pv.option_id,
                        'options', COALESCE(
                            (
                                SELECT json_agg(
                                    json_build_object(
                                        'id', po.id,
                                        'text', po.option_text,
                                        'votes', po.votes_count
                                    ) ORDER BY po.id ASC
                                )
                                FROM poll_options po
                                WHERE po.poll_id = poll.id
                            ),
                            '[]'::json
                        )
                    )
                END AS poll
            FROM posts p
            LEFT JOIN profile m ON p.username = m.username
            LEFT JOIN profile rm ON p.repost_username = rm.username
            LEFT JOIN comments c ON c.post_id = p.id
            LEFT JOIN poll ON poll.post_id = p.id::text
            LEFT JOIN poll_votes pv ON pv.poll_id = poll.id AND pv.username = %s
            GROUP BY
                p.id, p.username, p.text_post, m."ProfilePicture", rm."ProfilePicture",
                p.thumbnail, p.datetime, p.media, p.media_type,
                p.width, p.heigth, p.repost_id, p.repost_username, p.repost_text,
                p.repost_datetime, p.repost_media_url, p.repost_media_width,
                p.repost_media_height, poll.id, pv.option_id
        """

        community_feed_sql = """
            SELECT
                'community_post'::text AS source_type,
                cp.id AS item_id,
                cp.id,
                cp.username,
                cp.text_post,
                cp.datetime,
                NULL::text AS media,
                cp.media_type,
                ''::text AS width,
                ''::text AS heigth,
                ''::text AS thumbnail,
                NULL::integer AS repost_id,
                ''::text AS repost_username,
                ''::text AS repost_text,
                ''::text AS repost_datetime,
                ''::text AS repost_media_url,
                ''::text AS repost_media_width,
                ''::text AS repost_media_height,
                ''::text AS repost_avatar_url,
                m."ProfilePicture" AS avatar_url,
                (
                    SELECT COUNT(*)
                    FROM community_post_comments cpc
                    WHERE cpc.post_id = cp.id
                ) AS comment_count,
                EXISTS (
                    SELECT 1
                    FROM followers fl
                    WHERE fl.username = %s AND fl.follow_username = cp.username
                ) AS is_following,
                ci.id AS community_id,
                ci.name AS community_name,
                ci.icon_image AS community_icon,
                cp.media_attachments AS raw_media_attachments,
                NULL::json AS poll
            FROM community_posts cp
            INNER JOIN community_index ci ON ci.id = cp.community_id
            LEFT JOIN profile m ON cp.username = m.username
            WHERE %s <> ''
              AND (
                  ci.owner = %s
                  OR EXISTS (
                      SELECT 1
                      FROM members mem
                      WHERE mem.community_id = cp.community_id
                        AND mem.username = %s
                  )
              )
        """

        if scope == "communities":
            union_sql = f"SELECT * FROM ({community_feed_sql}) combined"
            sql_params = (current_user, current_user, current_user, current_user) + pagination_params
        elif scope == "feed":
            union_sql = f"SELECT * FROM ({regular_feed_sql}) combined"
            sql_params = (current_user, current_user) + pagination_params
        else:
            union_sql = f"SELECT * FROM ({regular_feed_sql} UNION ALL {community_feed_sql}) combined"
            sql_params = (current_user, current_user, current_user, current_user, current_user, current_user) + pagination_params

        final_query = f"""
            {union_sql}
            ORDER BY id DESC, item_id DESC
            {sql_pagination}
        """

        cur.execute(final_query, sql_params)
        posts = cur.fetchall()

        if not posts:
            return json.dumps([]), 200, {"Content-Type": "application/json"}

        regular_post_ids = [p["id"] for p in posts if p.get("source_type") == "post"]
        media_by_post = {}

        if regular_post_ids:
            cur.execute("""
                SELECT id, post_id, media_url, media_type, width, heigth, thumbnail
                FROM post_media
                WHERE post_id = ANY(%s)
            """, (regular_post_ids,))
            all_media_rows = cur.fetchall()

            for row in all_media_rows:
                pid = row["post_id"]
                if pid not in media_by_post:
                    media_by_post[pid] = []
                m_url = row["media_url"]
                m_type = row["media_type"] or "image"
                thumb = resolve_video_thumbnail_url(m_url, row["thumbnail"] or "") if (m_type == "video" or extract_video_uuid_from_url(m_url)) else (row["thumbnail"] or "")
                media_by_post[pid].append({
                    "media_url": m_url,
                    "media_type": m_type,
                    "width": row["width"] or "",
                    "heigth": row["heigth"] or "",
                    "thumbnail": thumb,
                    "thumbnail_url": thumb
                })

        lista_posts = []

        for post in posts:
            is_community_post = post.get("source_type") == "community_post"
            post_id = post["id"]
            text_content = post["text_post"] or ""
            match = re.search(r'\[IMAGE\]\s*(.*)', text_content)
            avatar_url = post["avatar_url"] or ""
            is_following = bool(post.get("is_following"))

            if is_community_post:
                parsed_attachments = []
                raw_att = post.get("raw_media_attachments")
                if raw_att:
                    try:
                        loaded = json.loads(raw_att) if isinstance(raw_att, str) else raw_att
                        if isinstance(loaded, list):
                            for item in loaded:
                                if isinstance(item, dict):
                                    u = item.get("media_url") or item.get("url") or ""
                                    t = item.get("media_type") or "image"
                                    th = item.get("thumbnail") or item.get("thumbnail_url") or (u if t == "image" else "")
                                    parsed_attachments.append({
                                        "media_url": u,
                                        "media_type": t,
                                        "width": str(item.get("width") or ""),
                                        "heigth": str(item.get("heigth") or item.get("height") or ""),
                                        "thumbnail": th,
                                        "thumbnail_url": th
                                    })
                                elif isinstance(item, str) and item.strip():
                                    parsed_attachments.append({
                                        "media_url": item.strip(),
                                        "media_type": "image",
                                        "width": "",
                                        "heigth": "",
                                        "thumbnail": item.strip(),
                                        "thumbnail_url": item.strip()
                                    })
                    except Exception:
                        parsed_attachments = []

                media_list = parsed_attachments
                first_media = media_list[0] if media_list else {}
                media_url = first_media.get("media_url") or (match.group(1).strip() if match else "")
                media_type = first_media.get("media_type") or ("image" if match else (post["media_type"] or "image"))
                main_width = first_media.get("width") or ""
                main_heigth = first_media.get("heigth") or ""
                main_thumbnail = first_media.get("thumbnail") or (media_url if media_type == "image" else "")
            else:
                media_url = match.group(1).strip() if match else post["media"]
                media_type = "image" if match else post["media_type"]
                main_width = post["width"] or ""
                main_heigth = post["heigth"] or ""
                main_thumbnail = resolve_video_thumbnail_url(media_url, post["thumbnail"] or "") if (media_type == "video" or extract_video_uuid_from_url(media_url)) else (post["thumbnail"] or "")

                if post_id in media_by_post:
                    media_list = media_by_post[post_id]
                else:
                    media_list = parse_media_list(media_url, media_type, main_width, main_heigth, default_thumb=main_thumbnail)

            has_media = len(media_list) > 0 and bool(media_list[0].get("media_url"))
            embed_obj = build_post_embed(text_content, has_media)
            repost_obj = build_repost_payload(post)

            dt_val = str(post["datetime"]) if post["datetime"] else ""

            item_payload = {
                "id": post["id"],
                "username": post["username"],
                "text_post": text_content,
                "datetime": dt_val,
                "avatar_url": avatar_url,
                "relative_datetime": get_relative_time(post["datetime"]),
                "comment_count": post["comment_count"],
                "poll": post["poll"],
                "embed": embed_obj,
                "repost": repost_obj,
                "repost_id": post.get("repost_id"),
                "repost_username": post.get("repost_username") or "",
                "repost_text": post.get("repost_text") or "",
                "repost_datetime": post.get("repost_datetime") or "",
                "repost_media_url": post.get("repost_media_url") or "",
                "repost_media_width": post.get("repost_media_width") or "",
                "repost_media_height": post.get("repost_media_height") or "",
                "repost_avatar_url": post.get("repost_avatar_url") or "",
                "is_following": is_following,
                "is_community_post": is_community_post,
                "community_id": post.get("community_id"),
                "community_name": post.get("community_name") or "",
                "community_icon": post.get("community_icon") or "",
                "media": {
                    "media_url": media_url or "",
                    "media_type": media_type or "image",
                    "width": main_width,
                    "heigth": main_heigth,
                    "thumbnail": main_thumbnail,
                    "thumbnail_url": main_thumbnail
                },
                "media_list": media_list,
                "media_attachments": media_list,
                "platform": "linka",
                "origin_server": root_flags.get("url-server", "")
            }
            lista_posts.append(item_payload)

        payload_json = json.dumps(lista_posts, default=str)

        if root_flags.get("redis") and r:
            try:
                r.setex(cache_key, 60, payload_json)
            except Exception:
                pass

        return payload_json, 200, {"Content-Type": "application/json"}
    finally:
        cur.close()
        conn.close()
@post_bp.route("/star", methods=["POST"])
def star():
    data = request.get_json(silent=True) or {}

    post_id = data.get("post_id")
    username = getattr(g, "username", None)

    if not username:
        return jsonify({"status": "forbidden"}), 403

    if not post_id:
        return jsonify({"status": "post_id is missing"}), 400

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            "SELECT id FROM stars WHERE post_id = %s AND username = %s",
            (post_id, username)
        )
        existing = cur.fetchone()

        if existing:
            cur.execute(
                "DELETE FROM stars WHERE post_id = %s AND username = %s",
                (post_id, username)
            )
            conn.commit()
            return jsonify({"status": "removed"}), 200

        else:
            cur.execute(
                "INSERT INTO stars(post_id, username) VALUES (%s, %s)",
                (post_id, username)
            )
            
            cur.execute("SELECT username FROM posts WHERE id = %s", (post_id,))
            op = cur.fetchone()
            post_owner = op["username"] if op else None
            
            if post_owner:
                linkosModule.add_linkos(post_owner, "3")
                date = datetime.now()
                notificationsModule.CreateNotification(
                    username, 
                    post_owner, 
                    date, 
                    "star", 
                    f"{username} starred your post!"
                )
            
            conn.commit()
            return jsonify({"status": "added"}), 200
    except Exception as e:
        conn.rollback()
        return jsonify({"status": "error", "message": str(e)}), 500
    finally:
        cur.close()
        conn.close()


@post_bp.route("/return-stars/<int:post_id>", methods=["GET"])
def return_stars(post_id):
    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("SELECT COUNT(*) as count FROM stars WHERE post_id = %s", (post_id,))
        row = cur.fetchone()
        qtd = row["count"] if row else 0
        return str(qtd), 200
    finally:
        cur.close()
        conn.close()


@post_bp.route("/new-feed", methods=["POST"])
def new_feed():
    data = request.get_json(silent=True) or {}
    last_id = data.get("last_id", 0)

    try:
        last_id = int(last_id)
    except (ValueError, TypeError):
        last_id = 0

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute("""
            SELECT 
                p.id, 
                p.username, 
                p.text_post, 
                p.datetime, 
                p.media,
                p.media_type,
                p.width,
                p.heigth,
                p.repost_id,
                p.repost_username,
                p.repost_text,
                p.repost_datetime,
                p.repost_media_url,
                p.repost_media_width,
                p.repost_media_height,
                rm."ProfilePicture" AS repost_avatar_url,
                COUNT(c.id) AS comment_count
            FROM posts p
            LEFT JOIN profile rm ON p.repost_username = rm.username
            LEFT JOIN comments c ON c.post_id = p.id
            WHERE p.id > %s
            GROUP BY p.id, p.username, p.text_post, p.datetime, p.media, p.media_type, p.width, p.heigth,
                     p.repost_id, p.repost_username, p.repost_text, p.repost_datetime,
                     p.repost_media_url, p.repost_media_width, p.repost_media_height, rm."ProfilePicture"
            ORDER BY p.id ASC
        """, (last_id,))

        posts = cur.fetchall()

        lista_posts = []

        for post in posts:
            post_id = post["id"]
            text_content = post["text_post"] or ""
            match = re.search(r'\[IMAGE\]\s*(.*)', text_content)
            
            media_url = match.group(1).strip() if match else post["media"]
            media_type = "image" if match else post["media_type"]

            main_width = post["width"] or ""
            main_heigth = post["heigth"] or ""
            main_thumb = resolve_video_thumbnail_url(media_url, "") if (media_type == "video" or extract_video_uuid_from_url(media_url)) else ""

            cur.execute("SELECT id, media_url, media_type, width, heigth, thumbnail FROM post_media WHERE post_id = %s", (post_id,))
            media_rows = cur.fetchall()

            media_list = []
            if media_rows:
                for row in media_rows:
                    m_url = row["media_url"]
                    m_type = row["media_type"] or "image"
                    thumb = resolve_video_thumbnail_url(m_url, row["thumbnail"] or "") if (m_type == "video" or extract_video_uuid_from_url(m_url)) else (row["thumbnail"] or "")
                    media_list.append({
                        "media_url": m_url,
                        "media_type": m_type,
                        "width": row["width"] or "",
                        "heigth": row["heigth"] or "",
                        "thumbnail": thumb,
                        "thumbnail_url": thumb
                    })
            else:
                media_list = parse_media_list(media_url, media_type, main_width, main_heigth, default_thumb=main_thumb)

            has_media = len(media_list) > 0 and bool(media_list[0].get("media_url"))
            embed_obj = build_post_embed(text_content, has_media)
            repost_obj = build_repost_payload(post)

            dt_val = str(post["datetime"]) if post["datetime"] else ""

            lista_posts.append({
                "id": post["id"],
                "username": post["username"],
                "text_post": text_content,
                "datetime": dt_val,
                "relative_datetime": get_relative_time(post["datetime"]),
                "comment_count": post["comment_count"],
                "embed": embed_obj,
                "repost": repost_obj,
                "repost_id": post.get("repost_id"),
                "repost_username": post.get("repost_username") or "",
                "repost_text": post.get("repost_text") or "",
                "repost_datetime": post.get("repost_datetime") or "",
                "repost_media_url": post.get("repost_media_url") or "",
                "repost_media_width": post.get("repost_media_width") or "",
                "repost_media_height": post.get("repost_media_height") or "",
                "repost_avatar_url": post.get("repost_avatar_url") or "",
                "media": {
                    "media_url": media_url or "",
                    "media_type": media_type or "image",
                    "width": main_width,
                    "heigth": main_heigth,
                    "thumbnail": main_thumb,
                    "thumbnail_url": main_thumb
                },
                "media_list": media_list,
                "media_attachments": media_list,
                "platform": "linka",
                "origin_server": root_flags.get("url-server", "")
            })

        return jsonify(lista_posts), 200
    finally:
        cur.close()
        conn.close()


@post_bp.route("/friends-feed", methods=["POST"])
def friends_feed():
    data = request.get_json(silent=True) or {}
    username = data.get("username")
    current_user = getattr(g, "username", None)

    if not username or username != current_user:
        return jsonify({"error": "Unauthorized or invalid user"}), 401

    has_page_param = "page" in request.args
    has_limit_param = "limit" in request.args

    if has_page_param or has_limit_param:
        page = request.args.get("page", default=1, type=int)
        limit = request.args.get("limit", default=20, type=int)
        if page < 1:
            page = 1
        if limit < 1:
            limit = 20
        offset = (page - 1) * limit
        cache_key = f"feed:friends_following:{username}:page_{page}_limit_{limit}"
        sql_pagination = " LIMIT %s OFFSET %s"
        query_params = (username, username, username, username, limit, offset)
    else:
        cache_key = f"feed:friends_following:{username}:all"
        sql_pagination = ""
        query_params = (username, username, username, username)

    if root_flags.get("redis") and r:
        try:
            cached_feed = r.get(cache_key)
            if cached_feed:
                return cached_feed, 200, {"Content-Type": "application/json"}
        except Exception:
            pass

    conn = get_db()
    cur = conn.cursor()
    try:
        query = f"""
            WITH connected_users AS (
                SELECT DISTINCT other_user AS target_username
                FROM (
                    SELECT CASE
                        WHEN f.receiver = %s THEN f.remittee
                        ELSE f.receiver
                    END AS other_user
                    FROM friends f
                    WHERE f.receiver = %s OR f.remittee = %s

                    UNION

                    SELECT fl.follow_username AS other_user
                    FROM followers fl
                    WHERE fl.username = %s
                ) sub
                WHERE other_user IS NOT NULL AND other_user != ''
            )
            SELECT
                p.id,
                p.username,
                p.text_post,
                p.datetime,
                p.media,
                p.media_type,
                p.width,
                p.heigth,
                p.thumbnail,
                p.repost_id,
                p.repost_username,
                p.repost_text,
                p.repost_datetime,
                p.repost_media_url,
                p.repost_media_width,
                p.repost_media_height,
                rm."ProfilePicture" AS repost_avatar_url,
                m."ProfilePicture" AS avatar_url,
                COUNT(DISTINCT c.id) AS comment_count
            FROM posts p
            INNER JOIN connected_users cu ON p.username = cu.target_username
            LEFT JOIN profile m ON p.username = m.username
            LEFT JOIN profile rm ON p.repost_username = rm.username
            LEFT JOIN comments c ON c.post_id = p.id
            GROUP BY
                p.id, p.username, p.text_post, p.datetime, p.media, p.media_type,
                p.width, p.heigth, p.thumbnail, p.repost_id, p.repost_username,
                p.repost_text, p.repost_datetime, p.repost_media_url,
                p.repost_media_width, p.repost_media_height,
                rm."ProfilePicture", m."ProfilePicture"
            ORDER BY p.id DESC
            {sql_pagination}
        """
        
        cur.execute(query, query_params)
        posts = cur.fetchall()

        if not posts:
            empty_json = json.dumps([])
            if root_flags.get("redis") and r:
                try:
                    r.setex(cache_key, 60, empty_json)
                except Exception:
                    pass
            return empty_json, 200, {"Content-Type": "application/json"}

        post_ids = [p["id"] for p in posts]
        cur.execute(
            """
            SELECT id, post_id, media_url, media_type, width, heigth, thumbnail
            FROM post_media
            WHERE post_id = ANY(%s)
            ORDER BY id ASC
            """,
            (post_ids,)
        )
        all_media_rows = cur.fetchall()

        media_by_post = {}
        for row in all_media_rows:
            pid = row["post_id"]
            if pid not in media_by_post:
                media_by_post[pid] = []
            m_url = row["media_url"]
            m_type = row["media_type"] or "image"
            thumb = resolve_video_thumbnail_url(m_url, row["thumbnail"] or "") if (m_type == "video" or extract_video_uuid_from_url(m_url)) else (row["thumbnail"] or "")
            media_by_post[pid].append({
                "media_url": m_url,
                "media_type": m_type,
                "width": row["width"] or "",
                "heigth": row["heigth"] or "",
                "thumbnail": thumb,
                "thumbnail_url": thumb
            })

        lista_posts = []

        for post in posts:
            post_id = post["id"]
            text_content = post["text_post"] or ""
            match = re.search(r"\[IMAGE\]\s*(.*)", text_content)

            media_url = match.group(1).strip() if match else post["media"]
            media_type = "image" if match else post["media_type"]
            avatar_url = post["avatar_url"] or ""

            main_width = post["width"] or ""
            main_heigth = post["heigth"] or ""
            main_thumbnail = resolve_video_thumbnail_url(media_url, post["thumbnail"] or "") if (media_type == "video" or extract_video_uuid_from_url(media_url)) else (post["thumbnail"] or "")

            if post_id in media_by_post:
                media_list = media_by_post[post_id]
            else:
                media_list = parse_media_list(media_url, media_type, main_width, main_heigth, default_thumb=main_thumbnail)

            has_media = len(media_list) > 0 and bool(media_list[0].get("media_url"))
            embed_obj = build_post_embed(text_content, has_media)
            repost_obj = build_repost_payload(post)

            dt_val = str(post["datetime"]) if post["datetime"] else ""

            lista_posts.append({
                "id": post["id"],
                "username": post["username"],
                "text_post": text_content,
                "datetime": dt_val,
                "avatar_url": avatar_url,
                "relative_datetime": get_relative_time(post["datetime"]),
                "comment_count": post["comment_count"],
                "embed": embed_obj,
                "repost": repost_obj,
                "repost_id": post.get("repost_id"),
                "repost_username": post.get("repost_username") or "",
                "repost_text": post.get("repost_text") or "",
                "repost_datetime": post.get("repost_datetime") or "",
                "repost_media_url": post.get("repost_media_url") or "",
                "repost_media_width": post.get("repost_media_width") or "",
                "repost_media_height": post.get("repost_media_height") or "",
                "repost_avatar_url": post.get("repost_avatar_url") or "",
                "is_following": True,
                "media": {
                    "media_url": media_url or "",
                    "media_type": media_type or "image",
                    "width": main_width,
                    "heigth": main_heigth,
                    "thumbnail": main_thumbnail,
                    "thumbnail_url": main_thumbnail
                },
                "media_list": media_list,
                "media_attachments": media_list,
                "platform": "linka",
                "origin_server": root_flags.get("url-server", "")
            })

        payload_json = json.dumps(lista_posts, default=str)

        if root_flags.get("redis") and r:
            try:
                r.setex(cache_key, 60, payload_json)
            except Exception:
                pass

        return payload_json, 200, {"Content-Type": "application/json"}
    finally:
        cur.close()
        conn.close()


@post_bp.route("/has-star", methods=["POST"])
def has_star():
    data = request.get_json(silent=True) or {}

    post_id = data.get("post_id")
    username = getattr(g, "username", None)

    if not post_id or not username:
        return jsonify({"starred": False}), 200

    conn = get_db()
    cur = conn.cursor()
    try:
        cur.execute(
            "SELECT 1 FROM stars WHERE post_id = %s AND username = %s",
            (post_id, username)
        )
        exists = cur.fetchone()
        return jsonify({"starred": exists is not None}), 200
    finally:
        cur.close()
        conn.close()