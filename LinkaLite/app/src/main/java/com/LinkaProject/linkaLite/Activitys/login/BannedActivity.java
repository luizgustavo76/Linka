package com.linkaProject.linkaLite; // ajuste para o pacote real do seu projeto

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class BannedActivity extends Activity {

    public static final String EXTRA_BAN_JSON = "ban_json";
    public static final String EXTRA_BAN_TYPE = "ban_type";
    public static final String EXTRA_BAN_TIME = "ban_time";
    public static final String EXTRA_REASON = "reason";
    public static final String EXTRA_PERMANENT = "permanent";
    public static final String EXTRA_VIOLATION_LINKS = "violation_links";
    public static final String EXTRA_EVIDENCE_IMAGES = "evidence_images";

    private TextView txtBanBadge;
    private TextView txtBanTitle;
    private TextView txtBanSubtitle;
    private TextView txtBanType;
    private TextView txtBanTime;
    private TextView txtReason;
    private TextView txtNoScreenshots;
    private LinearLayout containerScreenshots;
    private Button btnViewViolation;
    private Button btnChangeInstance;
    private Button btnLogoutSoftBan;

    private String banTypeLabel = "ACCOUNT BAN";
    private String banTimeLabel = "Permanent";
    private String reasonText = "Violation of platform rules.";
    private boolean isPermanent = false;
    private boolean isSoftBan = false;

    private final List<String> violationLinks = new ArrayList<String>();
    private final List<String> evidenceImages = new ArrayList<String>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_banned);

        bindViews();
        parseIntentData();
        renderBanData();
        setupButtons();
    }

    private void bindViews() {
        txtBanBadge = (TextView) findViewById(R.id.txtBanBadge);
        txtBanTitle = (TextView) findViewById(R.id.txtBanTitle);
        txtBanSubtitle = (TextView) findViewById(R.id.txtBanSubtitle);
        txtBanType = (TextView) findViewById(R.id.txtBanType);
        txtBanTime = (TextView) findViewById(R.id.txtBanTime);
        txtReason = (TextView) findViewById(R.id.reason);
        txtNoScreenshots = (TextView) findViewById(R.id.txtNoScreenshots);
        containerScreenshots = (LinearLayout) findViewById(R.id.containerScreenshots);
        btnViewViolation = (Button) findViewById(R.id.btnViewViolation);
        btnChangeInstance = (Button) findViewById(R.id.btnChangeInstance);
        btnLogoutSoftBan = (Button) findViewById(R.id.btnLogoutSoftBan);
    }

    private void parseIntentData() {
        Intent intent = getIntent();
        if (intent == null) {
            return;
        }

        String rawJson = intent.getStringExtra(EXTRA_BAN_JSON);
        if (rawJson != null && rawJson.trim().length() > 0) {
            try {
                JSONObject obj = new JSONObject(rawJson);

                if (obj.has("reason") && !obj.isNull("reason")) {
                    reasonText = obj.optString("reason", reasonText);
                }

                isPermanent = obj.optBoolean("permanent", false);

                String rawTime = obj.optString("time", "");
                String expiresAt = obj.optString("expires_at", "");
                if (isPermanent) {
                    banTimeLabel = "Permanent";
                } else if (rawTime.length() > 0) {
                    banTimeLabel = rawTime;
                } else if (expiresAt.length() > 0) {
                    banTimeLabel = "Until " + expiresAt;
                } else {
                    banTimeLabel = "Temporary";
                }

                String rawType = obj.optString("ban_type", "");
                String matchedBy = obj.optString("matched_by", "");
                resolveBanType(rawType, matchedBy, isPermanent);

                JSONArray linksArr = obj.optJSONArray("violation_links");
                if (linksArr != null) {
                    for (int i = 0; i < linksArr.length(); i++) {
                        String link = linksArr.optString(i, "").trim();
                        if (link.length() > 0) {
                            violationLinks.add(link);
                        }
                    }
                }

                JSONArray imgsArr = obj.optJSONArray("evidence_images");
                if (imgsArr != null) {
                    for (int i = 0; i < imgsArr.length(); i++) {
                        String img = imgsArr.optString(i, "").trim();
                        if (img.length() > 0) {
                            evidenceImages.add(img);
                        }
                    }
                }
                return;
            } catch (Exception ignored) {
                // Se não for JSON válido, segue para os extras individuais
            }
        }

        String extraReason = intent.getStringExtra(EXTRA_REASON);
        if (extraReason != null && extraReason.trim().length() > 0) {
            reasonText = extraReason.trim();
        }

        isPermanent = intent.getBooleanExtra(EXTRA_PERMANENT, false);
        String extraTime = intent.getStringExtra(EXTRA_BAN_TIME);
        if (isPermanent) {
            banTimeLabel = "Permanent";
        } else if (extraTime != null && extraTime.trim().length() > 0) {
            banTimeLabel = extraTime.trim();
        }

        String extraType = intent.getStringExtra(EXTRA_BAN_TYPE);
        resolveBanType(extraType, "", isPermanent);

        ArrayList<String> extraLinks = intent.getStringArrayListExtra(EXTRA_VIOLATION_LINKS);
        if (extraLinks != null) {
            violationLinks.addAll(extraLinks);
        }

        ArrayList<String> extraImgs = intent.getStringArrayListExtra(EXTRA_EVIDENCE_IMAGES);
        if (extraImgs != null) {
            evidenceImages.addAll(extraImgs);
        }
    }

    private void resolveBanType(String rawType, String matchedBy, boolean permanent) {
        String combined = ((rawType != null ? rawType : "") + " " + (matchedBy != null ? matchedBy : "")).toLowerCase();

        if (combined.contains("soft")) {
            banTypeLabel = "SOFT BAN";
            isSoftBan = true;
        } else if (combined.contains("device") || combined.contains("uuid")) {
            banTypeLabel = "DEVICE BAN";
            isSoftBan = false;
        } else if (combined.contains("ip")) {
            banTypeLabel = "IP BAN";
            isSoftBan = false;
        } else if (permanent || combined.contains("perma")) {
            banTypeLabel = "PERMA BAN";
            isSoftBan = false;
        } else {
            banTypeLabel = "TEMP BAN";
            isSoftBan = false;
        }
    }

    private void renderBanData() {
        txtBanTitle.setText("You are banned from Linka");
        txtBanType.setText(banTypeLabel);
        txtBanTime.setText(banTimeLabel);
        txtReason.setText(reasonText);

        if (isSoftBan) {
            txtBanBadge.setText("SOFT RESTRICTION");
            txtBanSubtitle.setText("Your account has a soft ban on this instance. You can log out of the account or switch instances.");
            btnLogoutSoftBan.setVisibility(View.VISIBLE);
        } else {
            txtBanBadge.setText("ACCOUNT RESTRICTION");
            txtBanSubtitle.setText("Access to this Linka instance is currently blocked.");
            btnLogoutSoftBan.setVisibility(View.GONE);
        }

        if (violationLinks.isEmpty()) {
            btnViewViolation.setEnabled(false);
            btnViewViolation.setAlpha(0.5f);
            btnViewViolation.setText("No Violation Link Available");
        } else {
            btnViewViolation.setEnabled(true);
            btnViewViolation.setAlpha(1.0f);
            btnViewViolation.setText("View Where Violation Occurred (" + violationLinks.size() + ")");
        }

        renderScreenshots();
    }

    private void renderScreenshots() {
        containerScreenshots.removeAllViews();

        if (evidenceImages.isEmpty()) {
            txtNoScreenshots.setVisibility(View.VISIBLE);
            return;
        }

        txtNoScreenshots.setVisibility(View.GONE);

        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (8 * density);
        int imgHeight = (int) (190 * density);
        int marginBottom = (int) (12 * density);

        for (int i = 0; i < evidenceImages.size(); i++) {
            final String imageUrl = evidenceImages.get(i);

            LinearLayout itemBox = new LinearLayout(this);
            itemBox.setOrientation(LinearLayout.VERTICAL);
            itemBox.setBackgroundColor(0xFFF1F5F9);
            itemBox.setPadding(pad, pad, pad, pad);

            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.FILL_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            boxParams.bottomMargin = marginBottom;
            itemBox.setLayoutParams(boxParams);

            TextView lbl = new TextView(this);
            lbl.setText("Evidence #" + (i + 1));
            lbl.setTextColor(0xFF334155);
            lbl.setTextSize(12f);
            itemBox.addView(lbl);

            final ImageView imgView = new ImageView(this);
            LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.FILL_PARENT,
                    imgHeight
            );
            imgParams.topMargin = pad / 2;
            imgView.setLayoutParams(imgParams);
            imgView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            imgView.setBackgroundColor(0xFFE2E8F0);
            itemBox.addView(imgView);

            Button btnOpenImg = new Button(this);
            LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.FILL_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            btnParams.topMargin = pad / 2;
            btnOpenImg.setLayoutParams(btnParams);
            btnOpenImg.setText("Open Screenshot");
            btnOpenImg.setTextSize(12f);
            btnOpenImg.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openUrlInBrowser(imageUrl);
                }
            });
            itemBox.addView(btnOpenImg);

            containerScreenshots.addView(itemBox);
            loadBitmapAsync(imageUrl, imgView);
        }
    }

    private void loadBitmapAsync(final String urlStr, final ImageView targetView) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bitmap = null;
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(7000);
                    conn.setReadTimeout(7000);
                    conn.setDoInput(true);
                    conn.connect();
                    if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                        InputStream input = conn.getInputStream();
                        bitmap = BitmapFactory.decodeStream(input);
                        input.close();
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }

                final Bitmap finalBmp = bitmap;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (finalBmp != null) {
                            targetView.setImageBitmap(finalBmp);
                        }
                    }
                });
            }
        }).start();
    }

    private void setupButtons() {
        btnViewViolation.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (violationLinks.isEmpty()) {
                    Toast.makeText(BannedActivity.this, "No violation link found.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (violationLinks.size() == 1) {
                    openUrlInBrowser(violationLinks.get(0));
                } else {
                    String[] items = violationLinks.toArray(new String[0]);
                    new AlertDialog.Builder(BannedActivity.this)
                            .setTitle("Select Violation Location")
                            .setItems(items, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    openUrlInBrowser(violationLinks.get(which));
                                }
                            })
                            .show();
                }
            }
        });

        btnChangeInstance.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Troque InstanceActivity.class pela Activity de seleção/troca de instância do seu app
                try {
                    Intent intent = new Intent(BannedActivity.this, Class.forName("com.linka.app.InstanceActivity"));
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                    finish();
                } catch (Exception e) {
                    Toast.makeText(BannedActivity.this, "Configure InstanceActivity to switch instances.", Toast.LENGTH_SHORT).show();
                }
            }
        });

        btnLogoutSoftBan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SharedPreferences prefs = getSharedPreferences("linka_prefs", MODE_PRIVATE);
                prefs.edit().remove("auth_token").remove("token").remove("username").apply();

                try {
                    Intent intent = new Intent(BannedActivity.this, Class.forName("com.linka.app.LoginActivity"));
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                    finish();
                } catch (Exception e) {
                    Toast.makeText(BannedActivity.this, "Logged out.", Toast.LENGTH_SHORT).show();
                    finish();
                }
            }
        });
    }

    private void openUrlInBrowser(String url) {
        try {
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(browserIntent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open link: " + url, Toast.LENGTH_SHORT).show();
        }
    }
}