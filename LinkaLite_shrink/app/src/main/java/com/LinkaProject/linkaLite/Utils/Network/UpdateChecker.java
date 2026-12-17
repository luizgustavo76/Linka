package com.LinkaProject.linkaLite; // ajuste para o package do seu app

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.AsyncTask;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class UpdateChecker {

    public static void check(final Activity activity, final String metaUrl) {
        new AsyncTask<Void, Void, JSONObject>() {
            @Override
            protected JSONObject doInBackground(Void... params) {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(metaUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(6000);
                    conn.setReadTimeout(6000);

                    if (conn.getResponseCode() == 200) {
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(conn.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        reader.close();
                        return new JSONObject(sb.toString());
                    }
                } catch (Exception e) {
                    // Falha silenciosa se estiver sem internet ou servidor offline
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
                return null;
            }

            @Override
            protected void onPostExecute(JSONObject json) {
                if (json == null || activity.isFinishing()) return;

                try {
                    PackageInfo pInfo = activity.getPackageManager()
                            .getPackageInfo(activity.getPackageName(), 0);
                    String installedVersion = pInfo.versionName; // ex: "2.5" ou "3.0"

                    String currentVersion = json.optString("current-version", "");
                    String minimumVersion = json.optString("minimum-version", "");
                    String minimumUrl = json.optString("minimum_url", "");
                    String currentUrl = json.optString("current_url", minimumUrl);

                    boolean belowMinimum = !minimumVersion.isEmpty()
                            && compareVersions(installedVersion, minimumVersion) < 0;
                    boolean belowCurrent = !currentVersion.isEmpty()
                            && compareVersions(installedVersion, currentVersion) < 0;

                    if (belowMinimum) {
                        showUpdateDialog(activity, currentVersion, minimumUrl, true);
                    } else if (belowCurrent) {
                        showUpdateDialog(activity, currentVersion, currentUrl, false);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }.execute();
    }

    private static void showUpdateDialog(final Activity activity, String targetVersion,
                                         final String downloadUrl, boolean mandatory) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(mandatory ? "Atualização Obrigatória" : "Nova Atualização Disponível");
        builder.setMessage("A versão " + targetVersion + " já está disponível. Deseja atualizar agora?");

        builder.setPositiveButton("Atualizar", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (downloadUrl != null && downloadUrl.length() > 0) {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl));
                    activity.startActivity(browserIntent);
                }
            }
        });

        if (!mandatory) {
            builder.setNegativeButton("Depois", null);
            builder.setCancelable(true);
        } else {
            builder.setCancelable(false);
        }

        builder.show();
    }

    // Retorna < 0 se v1 < v2, 0 se iguais, > 0 se v1 > v2
    private static int compareVersions(String v1, String v2) {
        String[] parts1 = v1.split("\\.");
        String[] parts2 = v2.split("\\.");
        int length = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < length; i++) {
            int p1 = i < parts1.length ? parsePart(parts1[i]) : 0;
            int p2 = i < parts2.length ? parsePart(parts2[i]) : 0;
            if (p1 != p2) {
                return p1 - p2;
            }
        }
        return 0;
    }

    private static int parsePart(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}