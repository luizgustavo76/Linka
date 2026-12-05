package com.LinkaProject.linkaLite;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.util.DisplayMetrics;

import java.util.Arrays;
import java.util.List;

public class VideoQualityResolver {

    public static final String PREFS_NAME = "linka_video_prefs";
    public static final String KEY_QUALITY_MODE = "default_video_quality"; // "auto", "144p", "360p", "720p", "1080p"
    public static final List<String> SUPPORTED_QUALITIES = Arrays.asList("144p", "360p", "720p", "1080p");

    public static String getConfiguredMode(Context context) {
        if (context == null) return "auto";
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_QUALITY_MODE, "auto");
    }

    public static void setConfiguredMode(Context context, String mode) {
        if (context == null || mode == null) return;
        String normalized = mode.trim().toLowerCase();
        if (!"auto".equals(normalized) && !SUPPORTED_QUALITIES.contains(normalized)) {
            normalized = "auto";
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_QUALITY_MODE, normalized)
                .apply();
    }

    /**
     * Retorna a qualidade padrão recomendada para o dispositivo atual.
     */
    public static String resolveDefaultQuality(Context context) {
        if (context == null) return "360p";

        String mode = getConfiguredMode(context);
        if (!"auto".equalsIgnoreCase(mode) && SUPPORTED_QUALITIES.contains(mode.toLowerCase())) {
            return mode.toLowerCase();
        }

        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int minSidePx = Math.min(dm.widthPixels, dm.heightPixels);
        int maxSidePx = Math.max(dm.widthPixels, dm.heightPixels);

        long totalRamMb = getTotalRamMb(context);
        boolean isWifi = isConnectedToWifi(context);
        boolean isLowEndDevice = (totalRamMb > 0 && totalRamMb <= 1536) || minSidePx <= 480;

        if (isLowEndDevice) {
            return isWifi ? "360p" : "144p";
        }

        if (!isWifi) {
            // Dados móveis: prioriza economia sem virar borrão em telas médias/grandes
            return (minSidePx >= 720) ? "360p" : "144p";
        }

        // Wi-Fi em aparelho intermediário/bom: escolhe conforme resolução da tela
        if (maxSidePx >= 1920 && minSidePx >= 1080 && totalRamMb >= 3072) {
            return "1080p";
        }
        if (maxSidePx >= 1280 && minSidePx >= 720) {
            return "720p";
        }
        if (minSidePx >= 540) {
            return "360p";
        }
        return "144p";
    }

    /**
     * Aplica a qualidade escolhida em URLs do roteador de vídeo (/v/<uuid> ou /v/<uuid>/<q>).
     * Se for uma URL direta de arquivo (.mp4 etc.), retorna como está.
     */
    public static String applyQualityToVideoUrl(Context context, String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return rawUrl;
        String quality = resolveDefaultQuality(context);

        try {
            Uri uri = Uri.parse(rawUrl.trim());
            List<String> segments = uri.getPathSegments();
            int vIdx = segments.indexOf("v");
            if (vIdx != -1 && segments.size() > vIdx + 1) {
                String videoId = segments.get(vIdx + 1);
                Uri.Builder builder = uri.buildUpon().clearQuery();

                // Reconstrói o path substituindo ou anexando /<quality> após /v/<videoId>
                StringBuilder newPath = new StringBuilder();
                for (int i = 0; i < segments.size(); i++) {
                    if (i == vIdx + 2 && SUPPORTED_QUALITIES.contains(segments.get(i).toLowerCase())) {
                        continue; // remove qualidade antiga para substituir pela nova
                    }
                    newPath.append("/").append(segments.get(i));
                    if (i == vIdx + 1) {
                        newPath.append("/").append(quality);
                    }
                }
                if (segments.size() == vIdx + 2) {
                    newPath.append("/").append(quality);
                }

                builder.encodedPath(newPath.toString());
                return builder.build().toString();
            }
        } catch (Exception ignored) {}

        return rawUrl;
    }

    private static long getTotalRamMb(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return -1L;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                return mi.totalMem / (1024L * 1024L);
            }
        } catch (Exception ignored) {}
        return -1L;
    }

    private static boolean isConnectedToWifi(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo active = cm.getActiveNetworkInfo();
            return active != null && active.isConnected() && active.getType() == ConnectivityManager.TYPE_WIFI;
        } catch (Exception ignored) {}
        return false;
    }
}