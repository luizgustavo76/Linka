package com.LinkaProject.linkaLite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.util.DisplayMetrics;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

public class notificationManager {

    private static final String CHANNEL_ID = "linka_default_channel";

    public static void createNotification(Context context) {
        String url = "";
        String username = "";

        try {
            config cfg = new config();
            JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(context, "config.cfg"));
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");

            url = server.getString("url");
            if (url.endsWith("/")) {
                url = url.substring(0, url.length() - 1);
            }
            username = fastLogin.getString("username");

            JSONObject jsonNotifications = new JSONObject();
            jsonNotifications.put("username", username);

            String responseRaw = request.requestHTTP(url + "/notifications", "post", jsonNotifications, context);
            List<NotificationMessage> notifications = notificationsParser.parseJson(responseRaw);

            if (notifications == null || notifications.size() == 0) {
                return;
            }

            NotificationManager navManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (navManager == null) {
                return;
            }

            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        "Linka Notifications",
                        NotificationManager.IMPORTANCE_HIGH
                );
                navManager.createNotificationChannel(channel);
            }

            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            int avatarPx = Math.round(64 * metrics.density);
            if (avatarPx <= 0) {
                avatarPx = 128;
            }

            for (NotificationMessage msg : notifications) {
                int id = msg.getId();
                String fromUser = msg.getFromUser();
                String content = msg.getContent();

                if (fromUser == null || fromUser.trim().length() == 0 || "null".equalsIgnoreCase(fromUser.trim())) {
                    fromUser = "LinkaLite";
                } else {
                    fromUser = fromUser.trim();
                }

                Bitmap largeIcon = null;
                if (Build.VERSION.SDK_INT >= 11) {
                    largeIcon = loadUserAvatarBitmap(context, url, fromUser, avatarPx);
                }

                CharSequence tickerText = fromUser + ": " + content;
                long when = System.currentTimeMillis();

                Intent notificationIntent = new Intent(context, HomeActivity.class);
                notificationIntent.putExtra("NOTIFICATION_ID", id);

                int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) {
                    pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
                }

                PendingIntent contentIntent = PendingIntent.getActivity(
                        context,
                        id,
                        notificationIntent,
                        pendingFlags
                );

                Notification notification = buildNativeNotification(
                        context,
                        fromUser,
                        content,
                        tickerText,
                        when,
                        contentIntent,
                        largeIcon
                );

                int notifyId = (id > 0) ? id : (int) (System.currentTimeMillis() % 10000);
                navManager.notify(notifyId, notification);

                try {
                    JSONObject jsonRead = new JSONObject();
                    jsonRead.put("id", id);
                    request.requestHTTP(url + "/set-read-notification", "post", jsonRead, context);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }

        } catch (JSONException e) {
            e.printStackTrace();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @SuppressWarnings("deprecation")
    private static Notification buildNativeNotification(
            Context context,
            String title,
            String content,
            CharSequence tickerText,
            long when,
            PendingIntent contentIntent,
            Bitmap largeIcon
    ) {
        if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.icon)
                    .setTicker(tickerText)
                    .setWhen(when)
                    .setContentTitle(title)
                    .setContentText(content)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true);

            if (largeIcon != null && !largeIcon.isRecycled()) {
                builder.setLargeIcon(largeIcon);
            }
            return builder.build();
        } else if (Build.VERSION.SDK_INT >= 11) {
            Notification.Builder builder = new Notification.Builder(context)
                    .setSmallIcon(R.drawable.icon)
                    .setTicker(tickerText)
                    .setWhen(when)
                    .setContentTitle(title)
                    .setContentText(content)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);

            if (largeIcon != null && !largeIcon.isRecycled()) {
                builder.setLargeIcon(largeIcon);
            }

            if (Build.VERSION.SDK_INT >= 16) {
                builder.setPriority(Notification.PRIORITY_HIGH);
                return builder.build();
            } else {
                return builder.getNotification();
            }
        } else {
            // Android 2.0 - 2.3 (API 5 a 10)
            Notification notification = new Notification(R.drawable.icon, tickerText, when);
            notification.flags |= Notification.FLAG_AUTO_CANCEL;
            notification.defaults |= Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE;
            try {
                Method setLatestEventInfo = Notification.class.getMethod(
                        "setLatestEventInfo",
                        Context.class, CharSequence.class, CharSequence.class, PendingIntent.class
                );
                setLatestEventInfo.invoke(notification, context, title, content, contentIntent);
            } catch (Exception e) {
                e.printStackTrace();
            }
            return notification;
        }
    }

    private static Bitmap loadUserAvatarBitmap(Context context, String baseUrl, String targetUser, int avatarPx) {
        try {
            JSONObject body = new JSONObject();
            body.put("username", targetUser);

            String jsonResponse = request.requestHTTP(baseUrl + "/view-profile-picture", "POST", body, context);
            if (jsonResponse != null && jsonResponse.trim().length() > 0) {
                JSONObject respObj = new JSONObject(jsonResponse);
                if (!respObj.isNull("profile-picture")) {
                    String avatarUrl = respObj.optString("profile-picture", "");
                    if (avatarUrl != null && avatarUrl.trim().length() > 0 && !"null".equalsIgnoreCase(avatarUrl.trim())) {
                        String fetchUrl = prepareAvatarUrl(avatarUrl.trim(), avatarPx);
                        byte[] bytes = readCache(context, fetchUrl);
                        if (bytes == null || bytes.length == 0) {
                            bytes = fetchBytes(fetchUrl);
                            if (bytes != null && bytes.length > 0) {
                                writeCache(context, fetchUrl, bytes);
                            }
                        }
                        if (bytes != null && bytes.length > 0) {
                            Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                            if (decoded != null) {
                                return Bitmap.createScaledBitmap(decoded, avatarPx, avatarPx, true);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        try {
            Bitmap generated = AvatarGenerator.generateAvatar(targetUser, avatarPx);
            if (generated != null) {
                return generated;
            }
        } catch (Exception ignored) {
        }

        Bitmap appIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.icon);
        if (appIcon != null) {
            return Bitmap.createScaledBitmap(appIcon, avatarPx, avatarPx, true);
        }
        return null;
    }

    private static String prepareAvatarUrl(String rawUrl, int avatarPx) {
        String cleanUrl = rawUrl;
        while (cleanUrl.contains("wsrv.nl/?url=")) {
            try {
                int idx = cleanUrl.indexOf("url=") + 4;
                int endIdx = cleanUrl.indexOf("&", idx);
                cleanUrl = (endIdx != -1) ? cleanUrl.substring(idx, endIdx) : cleanUrl.substring(idx);
                cleanUrl = URLDecoder.decode(cleanUrl, "UTF-8");
            } catch (Exception e) {
                break;
            }
        }

        if (cleanUrl.toLowerCase().contains(".gif")
                || cleanUrl.contains("unavatar.io")
                || cleanUrl.contains("ui-avatars.com")
                || cleanUrl.contains("cdninstagram.com")
                || cleanUrl.contains("nitter")
                || cleanUrl.contains("twimg.com")) {
            return cleanUrl;
        }

        if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
            try {
                try {
                    cleanUrl = URLDecoder.decode(cleanUrl, "UTF-8");
                } catch (Exception ignored) {}
                return "http://wsrv.nl/?url=" + URLEncoder.encode(cleanUrl, "UTF-8")
                        + "&w=" + avatarPx + "&h=" + avatarPx + "&fit=cover&q=80&output=jpg";
            } catch (Exception e) {
                return cleanUrl;
            }
        }
        return cleanUrl;
    }

    private static byte[] fetchBytes(String targetUrl) {
        HttpURLConnection conn = null;
        InputStream is = null;
        ByteArrayOutputStream baos = null;
        try {
            URL u = new URL(targetUrl);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestMethod("GET");
            conn.connect();

            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                is = conn.getInputStream();
                baos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    baos.write(buf, 0, n);
                }
                return baos.toByteArray();
            }
        } catch (Exception ignored) {
        } finally {
            try { if (is != null) is.close(); } catch (Exception ignored) {}
            try { if (baos != null) baos.close(); } catch (Exception ignored) {}
            try { if (conn != null) conn.disconnect(); } catch (Exception ignored) {}
        }
        return null;
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                String h = Integer.toHexString(0xff & b);
                if (h.length() == 1) sb.append('0');
                sb.append(h);
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    private static byte[] readCache(Context context, String key) {
        try {
            File dir = new File(context.getCacheDir(), "linka_img_cache");
            File f = new File(dir, md5(key));
            if (!f.exists() || f.length() == 0) return null;
            FileInputStream fis = new FileInputStream(f);
            byte[] data = new byte[(int) f.length()];
            int off = 0, r;
            while (off < data.length && (r = fis.read(data, off, data.length - off)) != -1) {
                off += r;
            }
            fis.close();
            return data;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeCache(Context context, String key, byte[] data) {
        try {
            File dir = new File(context.getCacheDir(), "linka_img_cache");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, md5(key));
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(data);
            fos.flush();
            fos.close();
        } catch (Exception ignored) {}
    }
}