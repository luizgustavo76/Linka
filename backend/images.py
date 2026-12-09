from concurrent.futures import ThreadPoolExecutor
import io
import os
import subprocess
import urllib.parse
import uuid
import dotenv
from flask import Blueprint, Response, jsonify, redirect, request, send_from_directory
import psycopg2
from psycopg2.extras import RealDictCursor

try:
    from PIL import Image, ImageDraw, ImageFont
    HAS_PIL = True
except ImportError:
    HAS_PIL = False

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
env_path = os.path.join(BASE_DIR, "backend.env")
if os.path.exists(env_path):
    dotenv.load_dotenv(env_path)

DATABASE_URL = os.getenv("DATABASE_URL")


def get_db():
    return psycopg2.connect(DATABASE_URL, cursor_factory=RealDictCursor)


MEDIA_STORAGE_DIR = os.getenv("MEDIA_STORAGE_DIR", "/var/lib/linka/media")
VIDEOS_STORAGE_DIR = os.path.join(MEDIA_STORAGE_DIR, "videos")
os.makedirs(MEDIA_STORAGE_DIR, exist_ok=True)
os.makedirs(VIDEOS_STORAGE_DIR, exist_ok=True)

MY_DOMINIO_PROXY = os.getenv("MY_DOMINIO_PROXY", "http://127.0.0.1:7711").rstrip("/")

# Limita a 1 encode pesado por vez pra proteger CPU/RAM da VPS
VIDEO_EXECUTOR = ThreadPoolExecutor(max_workers=1)

VIDEO_QUALITIES = [
    ("144p", 144, "28", "64k"),
    ("360p", 360, "25", "96k"),
    ("720p", 720, "23", "128k"),
    ("1080p", 1080, "21", "192k"),
]
QUALITY_FALLBACK_ORDER = ["720p", "360p", "144p", "1080p"]

image_bp = Blueprint("image_bp", __name__)


def create_db():
    if not DATABASE_URL:
        return
    conn = get_db()
    try:
        with conn:
            with conn.cursor() as cur:
                cur.execute("""
                    CREATE EXTENSION IF NOT EXISTS "pgcrypto";

                    CREATE TABLE IF NOT EXISTS videos (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        user_id INTEGER,
                        title TEXT,
                        thumb_url TEXT NOT NULL,
                        thumb_path TEXT,
                        duration_sec NUMERIC(10,2),
                        status TEXT NOT NULL DEFAULT 'processing', -- processing | ready | failed
                        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
                    );

                    CREATE TABLE IF NOT EXISTS video_variants (
                        id SERIAL PRIMARY KEY,
                        video_id UUID NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
                        quality TEXT NOT NULL, -- '144p', '360p', '720p', '1080p'
                        file_url TEXT NOT NULL,
                        file_path TEXT,
                        width INTEGER,
                        height INTEGER,
                        file_size_bytes BIGINT,
                        UNIQUE(video_id, quality)
                    );

                    CREATE INDEX IF NOT EXISTS idx_video_variants_video_id
                        ON video_variants(video_id);
                """)
    finally:
        conn.close()


create_db()

ALLOWED_VIDEO_FORMATS = {
    ".mp4": "video/mp4",
    ".mov": "video/quicktime",
    ".webm": "video/webm",
    ".mkv": "video/x-matroska",
}

EXT_TO_MIME = {
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".png": "image/png",
    ".webp": "image/webp",
    ".mp4": "video/mp4",
    ".mov": "video/quicktime",
    ".webm": "video/webm",
    ".mkv": "video/x-matroska",
}

TINY_PNG_BYTES = (
    b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01"
    b"\x08\x02\x00\x00\x00\x90wS\xde\x00\x00\x00\x0cIDATx\x9cc```\xf8\x0f"
    b"\x00\x00\x01\x01\x00\x05\x18\xd8N\x00\x00\x00\x00IEND\xaeB`\x82"
)


def get_proxy_url(filename):
    return f"{MY_DOMINIO_PROXY}/midia/{filename}"


def _safe_media_path(filename: str):
    clean_name = os.path.basename(urllib.parse.unquote(filename or "")).strip()
    if not clean_name or clean_name in (".", ".."):
        return None, None
    full_path = os.path.abspath(os.path.join(MEDIA_STORAGE_DIR, clean_name))
    base_abs = os.path.abspath(MEDIA_STORAGE_DIR)
    if not full_path.startswith(base_abs + os.sep):
        return None, None
    return clean_name, full_path


def _safe_video_file_path(video_id: str, filename: str):
    try:
        vid_uuid = str(uuid.UUID(str(video_id)))
    except ValueError:
        return None
    clean_name = os.path.basename(filename or "").strip()
    if not clean_name or clean_name in (".", ".."):
        return None
    base_dir = os.path.abspath(os.path.join(VIDEOS_STORAGE_DIR, vid_uuid))
    full_path = os.path.abspath(os.path.join(base_dir, clean_name))
    if not full_path.startswith(base_dir + os.sep):
        return None
    return full_path


def _save_local_file(filename: str, raw_bytes: bytes) -> str:
    clean_name, full_path = _safe_media_path(filename)
    if not clean_name or not full_path:
        raise ValueError("Invalid filename")
    with open(full_path, "wb") as f:
        f.write(raw_bytes)
    return full_path


def _probe_video_meta(input_path: str):
    """Retorna (width, height, duration_sec) usando ffprobe."""
    try:
        res = subprocess.run(
            [
                "ffprobe", "-v", "error",
                "-select_streams", "v:0",
                "-show_entries", "stream=width,height:format=duration",
                "-of", "default=noprint_wrappers=1",
                input_path,
            ],
            capture_output=True,
            text=True,
            check=True,
            timeout=20,
        )
        w = h = None
        dur = None
        for line in res.stdout.splitlines():
            if "=" not in line:
                continue
            k, v = line.strip().split("=", 1)
            if k == "width" and v.isdigit():
                w = int(v)
            elif k == "height" and v.isdigit():
                h = int(v)
            elif k == "duration":
                try:
                    dur = round(float(v), 2)
                except ValueError:
                    pass
        return w, h, dur
    except Exception:
        return None, None, None

def _run_ffmpeg_encode(video_uuid: str, source_path: str, custom_thumb_path: str | None = None):
    out_dir = os.path.join(VIDEOS_STORAGE_DIR, video_uuid)
    os.makedirs(out_dir, exist_ok=True)

    thumb_path = os.path.join(out_dir, "thumb.jpg")
    _, src_h, duration_sec = _probe_video_meta(source_path)

    conn = get_db()
    try:
        # 1. Thumbnail (usa a enviada se existir, senão extrai com ffmpeg)
        if custom_thumb_path and os.path.isfile(custom_thumb_path):
            subprocess.run(
                ["ffmpeg", "-y", "-i", custom_thumb_path, "-q:v", "3", thumb_path],
                check=True,
                timeout=30,
            )
        else:
            subprocess.run(
                [
                    "ffmpeg", "-y", "-ss", "00:00:01", "-i", source_path,
                    "-frames:v", "1", "-q:v", "3", thumb_path,
                ],
                check=True,
                timeout=30,
            )

        with conn:
            with conn.cursor() as cur:
                cur.execute(
                    "UPDATE videos SET duration_sec = %s WHERE id = %s",
                    (duration_sec, video_uuid),
                )

        # 2. Gera 144p, 360p, 720p e 1080p
        for label, target_h, crf, ab in VIDEO_QUALITIES:
            if src_h and target_h > src_h:
                continue

            out_file = os.path.join(out_dir, f"{label}.mp4")
            file_url = f"{MY_DOMINIO_PROXY}/videos/{video_uuid}/{label}.mp4"

            # Perfil estrito para hardware legado (Android 2.3 / ARMv6) nas qualidades baixas
            if label in ("144p", "360p"):
                level = "1.3" if label == "144p" else "3.0"
                codec_flags = [
                    "-c:v", "libx264",
                    "-profile:v", "baseline",
                    "-level", level,
                    "-pix_fmt", "yuv420p",
                    "-preset", "veryfast",
                    "-crf", crf,
                    "-c:a", "aac",
                    "-ac", "2",
                    "-ar", "44100",
                    "-b:a", ab,
                ]
            else:
                codec_flags = [
                    "-c:v", "libx264",
                    "-pix_fmt", "yuv420p",
                    "-preset", "veryfast",
                    "-crf", crf,
                    "-c:a", "aac",
                    "-b:a", ab,
                ]

            subprocess.run(
                [
                    "ffmpeg", "-y", "-i", source_path,
                    "-vf", f"scale=-2:{target_h}",
                    *codec_flags,
                    "-movflags", "+faststart",
                    out_file,
                ],
                check=True,
                timeout=600,
            )

            out_w, out_h, _ = _probe_video_meta(out_file)
            size_bytes = os.path.getsize(out_file) if os.path.isfile(out_file) else None

            with conn:
                with conn.cursor() as cur:
                    cur.execute(
                        """
                        INSERT INTO video_variants (
                            video_id, quality, file_url, file_path, width, height, file_size_bytes
                        )
                        VALUES (%s, %s, %s, %s, %s, %s, %s)
                        ON CONFLICT (video_id, quality) DO UPDATE
                        SET file_url = EXCLUDED.file_url,
                            file_path = EXCLUDED.file_path,
                            width = EXCLUDED.width,
                            height = EXCLUDED.height,
                            file_size_bytes = EXCLUDED.file_size_bytes
                        """,
                        (video_uuid, label, file_url, out_file, out_w, out_h or target_h, size_bytes),
                    )

        with conn:
            with conn.cursor() as cur:
                cur.execute(
                    "UPDATE videos SET status = 'ready' WHERE id = %s",
                    (video_uuid,),
                )

    except Exception as e:
        print(f"[VIDEO_ENCODE_ERROR] video_id={video_uuid}: {e}")
        try:
            with conn:
                with conn.cursor() as cur:
                    cur.execute(
                        "UPDATE videos SET status = 'failed' WHERE id = %s",
                        (video_uuid,),
                    )
        except Exception:
            pass
    finally:
        conn.close()
        for temp_p in (source_path, custom_thumb_path):
            if temp_p and os.path.isfile(temp_p):
                try:
                    os.remove(temp_p)
                except OSError:
                    pass

def _build_backblaze_incident_image(filename: str) -> bytes:
    if not HAS_PIL:
        return TINY_PNG_BYTES

    width, height = 800, 450
    img = Image.new("RGB", (width, height), color=(24, 24, 28))
    draw = ImageDraw.Draw(img)

    draw.rectangle([0, 0, width, 64], fill=(185, 28, 28))
    draw.rectangle([20, 84, width - 20, height - 20], outline=(75, 85, 99), width=2)

    font = ImageFont.load_default()

    lines = [
        "LINKA MEDIA // MIGRATION NOTICE",
        "",
        "Backblaze B2 hit a snag and blocked downloads (403 cap).",
        "This media has not been saved to the local server yet:",
        f"File: {filename[:65]}",
        "",
        "We are migrating everything to Linka's own storage.",
        "Please try again later.",
    ]

    y = 32
    for idx, line in enumerate(lines):
        if idx == 0:
            draw.text((36, 26), line, fill=(255, 255, 255), font=font)
            y = 110
        else:
            color = (248, 113, 113) if "403" in line or "merda" in line else (229, 231, 235)
            draw.text((40, y), line, fill=color, font=font)
            y += 34

    buf = io.BytesIO()
    img.save(buf, format="PNG", optimize=True)
    return buf.getvalue()


def detect_video_format(raw_bytes: bytes, filename: str = "", content_type: str = ""):
    ext = os.path.splitext((filename or "").lower())[1]
    ct_lower = (content_type or "").lower()

    if len(raw_bytes) >= 12 and raw_bytes[4:8] == b"ftyp":
        brand = raw_bytes[8:12]
        if brand in (b"qt  ", b"MSNV", b"mmp4"):
            return "video/quicktime", ".mov"
        return "video/mp4", ".mp4"
    if len(raw_bytes) >= 4 and raw_bytes[:4] == b"\x1a\x45\xdf\xa3":
        if ext == ".mkv" or "matroska" in ct_lower:
            return "video/x-matroska", ".mkv"
        return "video/webm", ".webm"

    if ext == ".mp4" or "mp4" in ct_lower:
        return "video/mp4", ".mp4"
    if ext == ".mov" or "quicktime" in ct_lower:
        return "video/quicktime", ".mov"
    if ext == ".webm" or "webm" in ct_lower:
        return "video/webm", ".webm"
    if ext == ".mkv" or "matroska" in ct_lower:
        return "video/x-matroska", ".mkv"

    return None, None


@image_bp.route("/presign-video", methods=["POST"])
def presign_video():
    data = request.get_json(silent=True) or {}
    ext = (data.get("ext") or ".mp4").lower()
    if not ext.startswith("."):
        ext = "." + ext

    if ext not in ALLOWED_VIDEO_FORMATS:
        return jsonify({"error": "Unsupported video extension (expected .mp4, .mov, .webm, .mkv)"}), 400

    content_type = ALLOWED_VIDEO_FORMATS[ext]
    video_uuid = str(uuid.uuid4())
    file_name = f"vid_{video_uuid}{ext}"
    proxy_url = get_proxy_url(file_name)

    return jsonify({
        "status": "ok",
        "video_id": video_uuid,
        "upload_url": f"{MY_DOMINIO_PROXY}/upload-video",
        "file_name": file_name,
        "content_type": content_type,
        "video_url": f"{MY_DOMINIO_PROXY}/v/{video_uuid}",
        "media_url": proxy_url,
    }), 200


@image_bp.route("/upload-video", methods=["POST"])
def upload_video():
    if "file" not in request.files and "video" not in request.files and "image" not in request.files:
        return jsonify({"error": "No video file provided"}), 400

    video_file = (
        request.files.get("file")
        or request.files.get("video")
        or request.files.get("image")
    )
    if not video_file:
        return jsonify({"error": "Empty file"}), 400

    raw_bytes = video_file.read()
    if not raw_bytes:
        return jsonify({"error": "File is empty"}), 400

    ct, ext = detect_video_format(
        raw_bytes,
        filename=video_file.filename or "video.mp4",
        content_type=video_file.content_type or "",
    )
    if not ct or not ext:
        return jsonify({"error": "Unsupported or invalid video format (expected MP4/MOV/WebM/MKV)"}), 400

    width = request.form.get("width", "")
    height = request.form.get("height", "")
    title = request.form.get("title") or None
    user_id_raw = request.form.get("user_id")
    user_id = int(user_id_raw) if user_id_raw and user_id_raw.isdigit() else None

    try:
        video_uuid = str(uuid.uuid4())
        out_dir = os.path.join(VIDEOS_STORAGE_DIR, video_uuid)
        os.makedirs(out_dir, exist_ok=True)

        source_temp_path = os.path.join(out_dir, f"source_{video_uuid}{ext}")
        with open(source_temp_path, "wb") as f:
            f.write(raw_bytes)

        custom_thumb_temp = None
        thumb_file = request.files.get("thumbnail")
        if thumb_file:
            thumb_bytes = thumb_file.read()
            if thumb_bytes:
                custom_thumb_temp = os.path.join(out_dir, f"raw_thumb_{video_uuid}.jpg")
                with open(custom_thumb_temp, "wb") as tf:
                    tf.write(thumb_bytes)

        thumb_url = f"{MY_DOMINIO_PROXY}/videos/{video_uuid}/thumb.jpg"
        thumb_path = os.path.join(out_dir, "thumb.jpg")
        stream_router_url = f"{MY_DOMINIO_PROXY}/v/{video_uuid}"

        conn = get_db()
        try:
            with conn:
                with conn.cursor() as cur:
                    cur.execute(
                        """
                        INSERT INTO videos (id, user_id, title, thumb_url, thumb_path, status)
                        VALUES (%s, %s, %s, %s, %s, 'processing')
                        """,
                        (video_uuid, user_id, title, thumb_url, thumb_path),
                    )
        finally:
            conn.close()

        VIDEO_EXECUTOR.submit(_run_ffmpeg_encode, video_uuid, source_temp_path, custom_thumb_temp)

        return jsonify({
            "status": "ok",
            "video_id": video_uuid,
            "processing_status": "processing",
            "video_url": stream_router_url,
            "media_url": stream_router_url,
            "thumbnail_url": thumb_url,
            "variants_url": f"{MY_DOMINIO_PROXY}/api/videos/{video_uuid}",
            "width": width,
            "height": height,
        }), 202
    except Exception as e:
        return jsonify({"error": str(e)}), 500


@image_bp.route("/api/videos/<video_id>", methods=["GET"])
def get_video_info(video_id):
    try:
        vid_uuid = str(uuid.UUID(video_id))
    except ValueError:
        return jsonify({"error": "Invalid video_id"}), 400

    conn = get_db()
    try:
        with conn.cursor() as cur:
            cur.execute(
                """
                SELECT id, user_id, title, thumb_url, duration_sec, status, created_at
                FROM videos
                WHERE id = %s
                """,
                (vid_uuid,),
            )
            video = cur.fetchone()
            if not video:
                return jsonify({"error": "Video not found"}), 404

            cur.execute(
                """
                SELECT quality, file_url, width, height, file_size_bytes
                FROM video_variants
                WHERE video_id = %s
                ORDER BY height ASC NULLS LAST
                """,
                (vid_uuid,),
            )
            variants = cur.fetchall()

        return jsonify({
            "video_id": str(video["id"]),
            "user_id": video["user_id"],
            "title": video["title"],
            "status": video["status"],
            "duration_sec": float(video["duration_sec"]) if video["duration_sec"] is not None else None,
            "thumbnail_url": video["thumb_url"],
            "variants": {
                v["quality"]: {
                    "url": v["file_url"],
                    "width": v["width"],
                    "height": v["height"],
                    "size_bytes": v["file_size_bytes"],
                }
                for v in variants
            },
        }), 200
    finally:
        conn.close()


@image_bp.route("/v/<video_id>", methods=["GET"])
@image_bp.route("/v/<video_id>/<quality>", methods=["GET"])
def redirect_video_quality(video_id, quality=None):
    try:
        vid_uuid = str(uuid.UUID(video_id))
    except ValueError:
        return jsonify({"error": "Invalid video_id"}), 400

    requested_q = (quality or request.args.get("q") or "720p").lower().strip()
    if requested_q.isdigit():
        requested_q = f"{requested_q}p"

    conn = get_db()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT status, thumb_url FROM videos WHERE id = %s",
                (vid_uuid,),
            )
            video = cur.fetchone()
            if not video:
                return jsonify({"error": "Video not found"}), 404

            cur.execute(
                "SELECT quality, file_url FROM video_variants WHERE video_id = %s",
                (vid_uuid,),
            )
            available = {row["quality"]: row["file_url"] for row in cur.fetchall()}

        if not available:
            if video["status"] == "processing":
                return jsonify({"status": "processing", "thumbnail_url": video["thumb_url"]}), 202
            return jsonify({"error": "No encoded variants available yet"}), 404

        chosen_url = available.get(requested_q)
        if not chosen_url:
            for fb in QUALITY_FALLBACK_ORDER:
                if fb in available:
                    chosen_url = available[fb]
                    break
        if not chosen_url:
            chosen_url = next(iter(available.values()))

        return redirect(chosen_url, code=302)
    finally:
        conn.close()


@image_bp.route("/videos/<video_id>/<filename>", methods=["GET"])
def serve_video_asset(video_id, filename):
    full_path = _safe_video_file_path(video_id, filename)
    if not full_path or not os.path.isfile(full_path):
        return jsonify({"error": "File not found"}), 404

    parent_dir = os.path.dirname(full_path)
    clean_name = os.path.basename(full_path)
    ext = os.path.splitext(clean_name)[1].lower()
    mimetype = EXT_TO_MIME.get(ext, "application/octet-stream")

    resp = send_from_directory(parent_dir, clean_name, mimetype=mimetype, conditional=True)
    resp.headers["Cache-Control"] = "public, max-age=31536000, immutable"
    return resp


@image_bp.route("/midia/<filename>", methods=["GET"])
def proxy_midia(filename):
    clean_name, full_path = _safe_media_path(filename)
    if not clean_name or not full_path:
        return jsonify({"error": "Invalid filename"}), 400

    if os.path.isfile(full_path):
        ext = os.path.splitext(clean_name)[1].lower()
        mimetype = EXT_TO_MIME.get(ext, "application/octet-stream")
        resp = send_from_directory(MEDIA_STORAGE_DIR, clean_name, mimetype=mimetype, conditional=True)
        resp.headers["Cache-Control"] = "public, max-age=31536000"
        return resp

    notice_bytes = _build_backblaze_incident_image(clean_name)
    resp = Response(notice_bytes, status=200, mimetype="image/png")
    resp.headers["Cache-Control"] = "no-store, max-age=0"
    return resp


def clean_reddit_url(url_str):
    url_str = urllib.parse.unquote(url_str).replace("&amp;", "&").strip()
    if "i.redd.it" in url_str:
        return url_str.split("?")[0]
    if "redd.it" in url_str and url_str.count("?") > 1:
        base, rest = url_str.split("?", 1)
        url_str = f"{base}?{rest.replace('?', '&')}"
    return url_str


def normalize_url(url_str):
    if url_str.startswith("https//"):
        url_str = "https://" + url_str[7:]
    elif url_str.startswith("http//"):
        url_str = "http://" + url_str[6:]
    elif not url_str.startswith(("http://", "https://")):
        url_str = "https://" + url_str
    return url_str


def get_domain(url_str):
    parsed = urllib.parse.urlparse(url_str)
    return parsed.netloc.lower()


@image_bp.route("/lite-render", methods=["GET"])
def lite_render():
    raw_url = request.args.get("url")
    if not raw_url:
        return jsonify({"error": "URL missing"}), 400

    target_url = urllib.parse.unquote(raw_url).replace("&amp;", "&").strip()
    while "lite-render?url=" in target_url:
        target_url = target_url.split("lite-render?url=")[-1]
        target_url = urllib.parse.unquote(target_url)

    target_url = normalize_url(target_url)
    target_url = clean_reddit_url(target_url)

    if "/midia/" in target_url:
        filename = target_url.split("/midia/")[-1]
        return proxy_midia(filename)

    domain = get_domain(target_url)
    allowed_domains = [
        "backblazeb2.com",
        "onrender.com",
        "pythonanywhere.com",
        "i.redd.it",
        "preview.redd.it",
        "redd.it",
    ]
    is_allowed = any(domain.endswith(d) or domain == d for d in allowed_domains)

    if not is_allowed:
        return redirect(target_url, code=302)

    return redirect(target_url, code=302)


@image_bp.route("/upload-image", methods=["POST"])
def upload_image():
    if "image" not in request.files:
        return jsonify({"error": "Missing 'image' field in multipart request"}), 400

    file = request.files["image"]
    raw_bytes = file.read()
    if not raw_bytes or len(raw_bytes) == 0:
        return jsonify({"error": "File is empty"}), 400

    filename = (file.filename or "image.jpg").lower()
    file_ext = os.path.splitext(filename)[1]

    mime_types = {
        ".jpg": "image/jpeg",
        ".jpeg": "image/jpeg",
        ".png": "image/png",
        ".webp": "image/webp",
    }

    content_type = file.content_type or ""

    if file_ext in mime_types:
        ct = mime_types[file_ext]
        ext = ".jpg" if file_ext == ".jpeg" else file_ext
    elif "png" in content_type:
        ct, ext = "image/png", ".png"
    elif "webp" in content_type:
        ct, ext = "image/webp", ".webp"
    elif "jpeg" in content_type or "jpg" in content_type:
        ct, ext = "image/jpeg", ".jpg"
    else:
        if raw_bytes.startswith(b"\xff\xd8\xff"):
            ct, ext = "image/jpeg", ".jpg"
        elif raw_bytes.startswith(b"\x89PNG\r\n\x1a\n"):
            ct, ext = "image/png", ".png"
        elif raw_bytes.startswith(b"RIFF") and b"WEBP" in raw_bytes[:16]:
            ct, ext = "image/webp", ".webp"
        else:
            return jsonify({"status": "Nice try, little boy; Big Brother is watching you..."}), 400

    try:
        file_name = f"post_{uuid.uuid4().hex}{ext}"
        _save_local_file(file_name, raw_bytes)
        public_url = get_proxy_url(file_name)

        return jsonify({"status": "success", "image_url": public_url}), 200
    except Exception as e:
        return jsonify({"status": "error", "message": str(e)}), 500