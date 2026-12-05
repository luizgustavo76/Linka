import io
import os
import urllib.parse
import uuid
import dotenv
from flask import Blueprint, Response, jsonify, redirect, request, send_from_directory

try:
    from PIL import Image, ImageDraw, ImageFont
    HAS_PIL = True
except ImportError:
    HAS_PIL = False

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
env_path = os.path.join(BASE_DIR, "backend.env")
if os.path.exists(env_path):
    dotenv.load_dotenv(env_path)

MEDIA_STORAGE_DIR = os.getenv("MEDIA_STORAGE_DIR", "/var/lib/linka/media")
os.makedirs(MEDIA_STORAGE_DIR, exist_ok=True)

MY_DOMINIO_PROXY = os.getenv("MY_DOMINIO_PROXY", "http://127.0.0.1:7711").rstrip("/")

image_bp = Blueprint("image_bp", __name__)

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

# Fallback PNG 1x1 caso Pillow não esteja instalado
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


def _save_local_file(filename: str, raw_bytes: bytes) -> str:
    clean_name, full_path = _safe_media_path(filename)
    if not clean_name or not full_path:
        raise ValueError("Invalid filename")
    with open(full_path, "wb") as f:
        f.write(raw_bytes)
    return full_path


def _build_backblaze_incident_image(filename: str) -> bytes:
    if not HAS_PIL:
        return TINY_PNG_BYTES

    width, height = 800, 450
    img = Image.new("RGB", (width, height), color=(24, 24, 28))
    draw = ImageDraw.Draw(img)

    # Faixa superior de aviso
    draw.rectangle([0, 0, width, 64], fill=(185, 28, 28))
    draw.rectangle([20, 84, width - 20, height - 20], outline=(75, 85, 99), width=2)

    font = ImageFont.load_default()

    lines = [
        "LINKA MEDIA // AVISO DE MIGRACAO",
        "",
        "O Backblaze B2 deu merda e travou os downloads (403 cap).",
        "Essa midia ainda nao foi salva no servidor local:",
        f"Arquivo: {filename[:65]}",
        "",
        "Estamos migrando tudo para o storage proprio do Linka.",
        "Tente novamente mais tarde.",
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
        brand = raw_bytes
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
    video_id = uuid.uuid4().hex[:12]
    file_name = f"vid_{video_id}{ext}"
    proxy_url = get_proxy_url(file_name)

    return jsonify({
        "status": "ok",
        "upload_url": f"{MY_DOMINIO_PROXY}/upload-video",
        "file_name": file_name,
        "content_type": content_type,
        "video_url": proxy_url,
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

    try:
        video_id = uuid.uuid4().hex[:12]
        file_name = f"vid_{video_id}{ext}"
        _save_local_file(file_name, raw_bytes)

        video_url = get_proxy_url(file_name)
        thumb_url = ""

        thumb_file = request.files.get("thumbnail")
        if thumb_file:
            thumb_bytes = thumb_file.read()
            if thumb_bytes:
                thumb_name = f"thumb_{video_id}.jpg"
                _save_local_file(thumb_name, thumb_bytes)
                thumb_url = get_proxy_url(thumb_name)

        return jsonify({
            "status": "ok",
            "video_url": video_url,
            "media_url": video_url,
            "thumbnail_url": thumb_url,
            "width": width,
            "height": height,
        }), 200
    except Exception as e:
        return jsonify({"error": str(e)}), 500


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