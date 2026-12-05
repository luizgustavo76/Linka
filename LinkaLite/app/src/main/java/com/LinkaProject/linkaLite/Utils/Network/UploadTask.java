package com.LinkaProject.linkaLite;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class UploadTask {

    private static final String TAG = "Linka_UploadTask";

    public interface UploadUrlCallback {
        void onSuccess(String imageUrl, String rawResponse);
        void onError(String errorMessage);
    }

    public static String uploadProfilePicture(Context context, Uri imageUri, String requestUrl) {
        return uploadProfilePicture(context, imageUri, requestUrl, null, null);
    }

    public static String uploadProfilePicture(Context context, Uri imageUri, String requestUrl, String username) {
        return uploadProfilePicture(context, imageUri, requestUrl, username, null);
    }

    public static String uploadProfilePicture(Context context, Uri imageUri, String requestUrl, String username, String tokenSession) {
        return uploadMultipartFile(
                context,
                imageUri,
                requestUrl,
                username,
                tokenSession,
                "image",
                "profile.jpg",
                "image/jpeg",
                20000
        );
    }

    public static void uploadProfilePictureAndGetUrl(
            final Context context,
            final Uri imageUri,
            final String requestUrl,
            final String username,
            final String tokenSession,
            final UploadUrlCallback callback
    ) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String rawResponse = uploadProfilePicture(
                        context,
                        imageUri,
                        requestUrl,
                        username,
                        tokenSession
                );

                final String extractedUrl = extractUrlFromResponse(rawResponse, requestUrl);

                Handler mainHandler = new Handler(Looper.getMainLooper());
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (callback == null) return;
                        if (extractedUrl != null && !extractedUrl.isEmpty()) {
                            callback.onSuccess(extractedUrl, rawResponse);
                        } else {
                            String errMsg = "Falha ao obter URL da resposta: " + rawResponse;
                            try {
                                JSONObject obj = new JSONObject(rawResponse);
                                if (obj.has("error")) {
                                    errMsg = obj.optString("error", errMsg);
                                } else if (obj.has("message")) {
                                    errMsg = obj.optString("message", errMsg);
                                }
                            } catch (Exception ignored) {}
                            callback.onError(errMsg);
                        }
                    }
                });
            }
        }).start();
    }

    private static String extractUrlFromResponse(String rawResponse, String requestUrl) {
        if (rawResponse == null || rawResponse.trim().isEmpty()) {
            return null;
        }
        String trimmed = rawResponse.trim();
        try {
            JSONObject json = new JSONObject(trimmed);
            String[] keys = {
                    "avatar_url",
                    "profile_url",
                    "url",
                    "image_url",
                    "media_url",
                    "video_url",
                    "thumbnail_url",
                    "photo_url"
            };
            for (String key : keys) {
                String val = json.optString(key, "").trim();
                if (!val.isEmpty() && !"null".equalsIgnoreCase(val)) {
                    return val;
                }
            }
            if (json.has("data") && json.optJSONObject("data") != null) {
                JSONObject data = json.optJSONObject("data");
                for (String key : keys) {
                    String val = data.optString(key, "").trim();
                    if (!val.isEmpty() && !"null".equalsIgnoreCase(val)) {
                        return val;
                    }
                }
            }
            String fileName = json.optString("file_name", json.optString("filename", "")).trim();
            if (!fileName.isEmpty() && !"null".equalsIgnoreCase(fileName) && requestUrl != null) {
                String base = normalizeHttps(requestUrl.trim());
                int slash = base.indexOf('/', "https://".length());
                String origin = slash > 0 ? base.substring(0, slash) : base;
                return origin + "/midia/" + fileName;
            }
        } catch (Exception ignored) {
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                return trimmed;
            }
        }
        return null;
    }

    public static String uploadVideo(Context context, Uri videoUri, String requestUrl) {
        return uploadVideo(context, videoUri, requestUrl, null, null);
    }

    public static String uploadVideo(Context context, Uri videoUri, String requestUrl, String username) {
        return uploadVideo(context, videoUri, requestUrl, username, null);
    }

    public static String uploadVideo(Context context, Uri videoUri, String requestUrl, String username, String tokenSession) {
        if (context == null || videoUri == null || requestUrl == null || requestUrl.trim().isEmpty()) {
            return makeJsonError("UploadTask", "Parâmetros de entrada inválidos.");
        }

        String ext = guessExtension(context, videoUri);
        String contentType = guessVideoMimeType(ext);
        String uploadEndpoint = resolveUploadVideoUrl(normalizeHttps(requestUrl.trim()));

        long reportedSize = getFileSize(context, videoUri);
        Log.d(TAG, "Enviando vídeo via multipart para: " + uploadEndpoint + " | ext=" + ext + " | reportedSize=" + reportedSize);

        return uploadMultipartFile(
                context,
                videoUri,
                uploadEndpoint,
                username,
                tokenSession,
                "video",
                "upload" + ext,
                contentType,
                120000
        );
    }

    private static String uploadMultipartFile(
            Context context,
            Uri fileUri,
            String requestUrl,
            String username,
            String tokenSession,
            String fieldName,
            String fileName,
            String mimeType,
            int timeoutMs
    ) {
        if (context == null || fileUri == null || requestUrl == null || requestUrl.trim().length() == 0) {
            return makeJsonError("UploadTask", "Parâmetros de entrada inválidos.");
        }

        String[] resolvedAuth = resolveAuth(context, username, tokenSession);
        username = resolvedAuth[0];
        tokenSession = resolvedAuth[1];

        String boundary = "*****" + System.currentTimeMillis() + "*****";
        String lineEnd = "\r\n";
        String twoHyphens = "--";

        HttpURLConnection conn = null;
        DataOutputStream dos = null;
        InputStream inputStream = null;

        try {
            String finalUrl = normalizeHttps(requestUrl.trim());
            Log.d(TAG, "Iniciando upload para: " + finalUrl + " | file=" + fileName + " | mime=" + mimeType);

            URL url = new URL(finalUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("Connection", "Keep-Alive");
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

            if (tokenSession != null && !tokenSession.isEmpty()) {
                String authHeader = tokenSession.startsWith("Bearer ") ? tokenSession : "Bearer " + tokenSession;
                conn.setRequestProperty("Authorization", authHeader);
                conn.setRequestProperty("token_session", tokenSession);
            }

            OutputStream outStream = conn.getOutputStream();
            if (outStream == null) {
                return makeJsonError("UploadTask", "Não foi possível obter OutputStream HTTP.");
            }
            dos = new DataOutputStream(outStream);

            if (username != null && username.length() > 0) {
                String userPart = twoHyphens + boundary + lineEnd +
                        "Content-Disposition: form-data; name=\"username\"" + lineEnd + lineEnd +
                        username + lineEnd;
                dos.write(userPart.getBytes("UTF-8"));
            }

            if (tokenSession != null && !tokenSession.isEmpty()) {
                String tokenPart = twoHyphens + boundary + lineEnd +
                        "Content-Disposition: form-data; name=\"token_session\"" + lineEnd + lineEnd +
                        tokenSession + lineEnd;
                dos.write(tokenPart.getBytes("UTF-8"));
            }

            String fileHeader = twoHyphens + boundary + lineEnd +
                    "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + fileName + "\"" + lineEnd +
                    "Content-Type: " + mimeType + lineEnd + lineEnd;
            dos.write(fileHeader.getBytes("UTF-8"));

            inputStream = context.getContentResolver().openInputStream(fileUri);
            if (inputStream == null) {
                return makeJsonError("UploadTask", "Falha ao abrir InputStream do arquivo.");
            }

            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                dos.write(buffer, 0, bytesRead);
            }

            dos.write(lineEnd.getBytes("UTF-8"));
            String endBoundary = twoHyphens + boundary + twoHyphens + lineEnd;
            dos.write(endBoundary.getBytes("UTF-8"));
            dos.flush();

            int status = conn.getResponseCode();
            Log.d(TAG, "HTTP Response Code: " + status);

            InputStream responseStream = (status >= 200 && status < 300)
                    ? conn.getInputStream()
                    : conn.getErrorStream();

            if (responseStream == null) {
                return makeJsonError("UploadTask", "Servidor retornou HTTP " + status + " sem corpo de resposta.");
            }

            String responseStr = readStreamToString(responseStream);
            Log.d(TAG, "Resposta do servidor: " + responseStr);
            return responseStr;

        } catch (Exception e) {
            Log.e(TAG, "Erro no upload", e);
            return makeJsonError("UploadTask", e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            if (inputStream != null) { try { inputStream.close(); } catch (Exception ignored) {} }
            if (dos != null) { try { dos.close(); } catch (Exception ignored) {} }
            if (conn != null) { conn.disconnect(); }
        }
    }

    private static String[] resolveAuth(Context context, String username, String tokenSession) {
        if (tokenSession == null || tokenSession.trim().isEmpty()) {
            try {
                config cfg = new config();
                JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(context, "config.cfg"));
                JSONObject fastLogin = jsonCfg.optJSONObject("FAST_LOGIN");
                if (fastLogin != null) {
                    tokenSession = fastLogin.optString("token_session", "").trim();
                    if (username == null || username.trim().isEmpty()) {
                        username = fastLogin.optString("username", "").trim();
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Erro ao ler token_session do config.cfg", e);
            }
        }
        return new String[]{username, tokenSession};
    }

    private static String resolveUploadVideoUrl(String requestUrl) {
        if (requestUrl.endsWith("/upload-video")) {
            return requestUrl;
        }
        if (requestUrl.endsWith("/presign-video")) {
            return requestUrl.substring(0, requestUrl.length() - "/presign-video".length()) + "/upload-video";
        }
        int qIdx = requestUrl.indexOf('?');
        String base = qIdx >= 0 ? requestUrl.substring(0, qIdx) : requestUrl;
        if (base.endsWith("/")) {
            return base + "upload-video";
        }
        return base + "/upload-video";
    }

    private static String normalizeHttps(String url) {
        if (url.startsWith("http://")) {
            return "https://" + url.substring("http://".length());
        }
        return url;
    }

    private static long getFileSize(Context context, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    uri,
                    new String[]{OpenableColumns.SIZE},
                    null,
                    null,
                    null
            );
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Não foi possível obter tamanho do arquivo via ContentResolver", e);
        } finally {
            if (cursor != null) {
                try { cursor.close(); } catch (Exception ignored) {}
            }
        }
        return -1L;
    }

    private static String guessExtension(Context context, Uri uri) {
        String mime = null;
        try {
            mime = context.getContentResolver().getType(uri);
        } catch (Exception ignored) {}

        if (mime != null) {
            String m = mime.toLowerCase();
            if (m.contains("quicktime") || m.contains("mov")) return ".mov";
            if (m.contains("webm")) return ".webm";
            if (m.contains("matroska") || m.contains("mkv")) return ".mkv";
            if (m.contains("mp4")) return ".mp4";
        }

        String path = uri.toString().toLowerCase();
        if (path.endsWith(".mov")) return ".mov";
        if (path.endsWith(".webm")) return ".webm";
        if (path.endsWith(".mkv")) return ".mkv";
        return ".mp4";
    }

    private static String guessVideoMimeType(String ext) {
        if (".mov".equals(ext)) return "video/quicktime";
        if (".webm".equals(ext)) return "video/webm";
        if (".mkv".equals(ext)) return "video/x-matroska";
        return "video/mp4";
    }

    private static String readStreamToString(InputStream stream) throws Exception {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
        try {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } finally {
            try { reader.close(); } catch (Exception ignored) {}
        }
    }

    private static String makeJsonError(String source, String message) {
        try {
            JSONObject err = new JSONObject();
            err.put("error", source + " -> " + message);
            return err.toString();
        } catch (Exception e) {
            return "{\"error\":\"" + source + " -> " + message + "\"}";
        }
    }
}