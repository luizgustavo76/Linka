package com.LinkaProject.linkaLite;

import android.content.Context;
import android.net.Uri;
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

    public static String uploadVideo(Context context, Uri videoUri, String requestUrl) {
        return uploadVideo(context, videoUri, requestUrl, null, null);
    }

    public static String uploadVideo(Context context, Uri videoUri, String requestUrl, String username) {
        return uploadVideo(context, videoUri, requestUrl, username, null);
    }

    public static String uploadVideo(Context context, Uri videoUri, String requestUrl, String username, String tokenSession) {
        return uploadMultipartFile(
                context,
                videoUri,
                requestUrl,
                username,
                tokenSession,
                "file",
                "video.mp4",
                "video/mp4",
                60000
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

        String boundary = "*****" + System.currentTimeMillis() + "*****";
        String lineEnd = "\r\n";
        String twoHyphens = "--";

        HttpURLConnection conn = null;
        DataOutputStream dos = null;
        InputStream inputStream = null;

        try {
            Log.d(TAG, "Iniciando upload para: " + requestUrl + " | file=" + fileName + " | mime=" + mimeType);

            URL url = new URL(requestUrl);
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

            BufferedReader reader = new BufferedReader(new InputStreamReader(responseStream, "UTF-8"));
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
            reader.close();

            Log.d(TAG, "Resposta do servidor: " + response.toString());
            return response.toString();

        } catch (Exception e) {
            Log.e(TAG, "Erro no upload", e);
            return makeJsonError("UploadTask", e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            if (inputStream != null) { try { inputStream.close(); } catch (Exception ignored) {} }
            if (dos != null) { try { dos.close(); } catch (Exception ignored) {} }
            if (conn != null) { conn.disconnect(); }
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