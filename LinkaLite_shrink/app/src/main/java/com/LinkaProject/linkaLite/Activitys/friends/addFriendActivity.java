package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

public class addFriendActivity extends BaseActivity {

    private EditText edtUsername;
    private EditText edtMessage;
    private Button btnSend;
    private ImageButton btnBack;
    private LinearLayout layoutUserPreview;
    private ImageView imgProfile;
    private TextView txtPreviewUsername;
    private TextView txtStatus;

    private String url = "https://patient-hall-2915.luizsgustavo76.workers.dev";
    private String username = "";
    private String tokenSession = "";

    private ImageLoader imageLoader;
    private final Handler previewHandler = new Handler();
    private Runnable previewRunnable;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_activity_friends(this));

        imageLoader = new ImageLoader();

        edtUsername = (EditText) findViewById(R.id.edtUsername);
        edtMessage = (EditText) findViewById(R.id.edtMessage);
        btnSend = (Button) findViewById(R.id.btnSend);
        btnBack = (ImageButton) findViewById(R.id.btnBack);
        layoutUserPreview = (LinearLayout) findViewById(R.id.layoutUserPreview);
        imgProfile = (ImageView) findViewById(R.id.imgProfile);
        txtPreviewUsername = (TextView) findViewById(R.id.txtPreviewUsername);
        txtStatus = (TextView) findViewById(R.id.txtStatus);

        try {
            config cfg = new config();
            String rawCfg = cfg.loadCfgAsJson(addFriendActivity.this, "config.cfg");
            if (rawCfg != null && rawCfg.length() > 0) {
                JSONObject jsonCfg = new JSONObject(rawCfg);
                JSONObject server = jsonCfg.optJSONObject("SERVER");
                JSONObject fastLogin = jsonCfg.optJSONObject("FAST_LOGIN");
                if (server != null) {
                    String cfgUrl = server.optString("url", "").trim();
                    if (cfgUrl.length() > 0) {
                        url = cfgUrl;
                    }
                }
                if (fastLogin != null) {
                    username = fastLogin.optString("username", "");
                    tokenSession = fastLogin.optString("token_session", "");
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        // Preenche automaticamente se vier de um perfil ("Add Friend" direto do ViewProfile)
        Intent incoming = getIntent();
        if (incoming != null && incoming.hasExtra("targetUsername")) {
            String prefill = incoming.getStringExtra("targetUsername");
            if (prefill != null && prefill.trim().length() > 0) {
                String clean = sanitizeUsername(prefill);
                edtUsername.setText(clean);
                updateUserPreview(clean);
                edtMessage.requestFocus();
            }
        }

        if (btnBack != null) {
            btnBack.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }

        // Preview leve do avatar conforme o usuário digita
        edtUsername.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (txtStatus != null) txtStatus.setVisibility(View.GONE);
                if (previewRunnable != null) {
                    previewHandler.removeCallbacks(previewRunnable);
                }
                final String typed = sanitizeUsername(s.toString());
                if (typed.length() < 2) {
                    if (layoutUserPreview != null) layoutUserPreview.setVisibility(View.GONE);
                    return;
                }
                previewRunnable = new Runnable() {
                    @Override
                    public void run() {
                        updateUserPreview(typed);
                    }
                };
                previewHandler.postDelayed(previewRunnable, 600);
            }
        });

        btnSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStatus();

                String receiver = sanitizeUsername(edtUsername.getText().toString());
                String message = edtMessage.getText().toString().trim();

                if (username == null || username.trim().length() == 0) {
                    showStatus("You must be logged in to add friends.");
                    return;
                }
                if (receiver.length() == 0) {
                    showStatus("Enter a username.");
                    edtUsername.requestFocus();
                    return;
                }
                if (receiver.equalsIgnoreCase(username.trim())) {
                    showStatus("You cannot add yourself.");
                    return;
                }

                SendFriendTask task = new SendFriendTask(receiver, message);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
                    task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR);
                } else {
                    task.execute();
                }
            }
        });
    }

    private String sanitizeUsername(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim();
        while (cleaned.startsWith("@")) {
            cleaned = cleaned.substring(1);
        }
        return cleaned.trim();
    }

    private void updateUserPreview(String targetUser) {
        if (layoutUserPreview == null || imgProfile == null || txtPreviewUsername == null) return;
        layoutUserPreview.setVisibility(View.VISIBLE);
        txtPreviewUsername.setText("@" + targetUser);
        imgProfile.setImageBitmap(AvatarGenerator.generateAvatar(targetUser, 128));
        imgProfile.setTag("avatar_" + targetUser);
        imageLoader.viewProfilePicture(this, targetUser, imgProfile);
    }

    private void showStatus(String msg) {
        if (txtStatus != null) {
            txtStatus.setText(msg);
            txtStatus.setVisibility(View.VISIBLE);
        } else {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        }
    }

    private void hideStatus() {
        if (txtStatus != null) {
            txtStatus.setVisibility(View.GONE);
        }
    }

    private String getCleanBaseUrl() {
        String baseUrl = (url != null && url.trim().length() > 0)
                ? url.trim()
                : "https://patient-hall-2915.luizsgustavo76.workers.dev";
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }

    private class SendFriendTask extends AsyncTask<Void, Void, String> {
        private final String receiver;
        private final String message;

        SendFriendTask(String receiver, String message) {
            this.receiver = receiver;
            this.message = message;
        }

        @Override
        protected void onPreExecute() {
            btnSend.setEnabled(false);
            btnSend.setText("Sending...");
        }

        @Override
        protected String doInBackground(Void... params) {
            try {
                JSONObject jsonAdd = new JSONObject();
                jsonAdd.put("receiver", receiver);
                jsonAdd.put("remittee", username);
                if (tokenSession != null && tokenSession.length() > 0) {
                    jsonAdd.put("token_session", tokenSession);
                }
                jsonAdd.put("message", message);

                return request.requestHTTP(getCleanBaseUrl() + "/send-friend", "POST", jsonAdd, addFriendActivity.this);
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(String response) {
            if (isFinishing()) return;

            btnSend.setEnabled(true);
            btnSend.setText("Send Friend Request");

            if (response == null || response.trim().length() == 0) {
                showStatus("Connection failed. Check your internet.");
                return;
            }

            try {
                String trimmed = response.trim();
                if (trimmed.startsWith("{")) {
                    JSONObject obj = new JSONObject(trimmed);
                    String status = obj.optString("status", "");
                    String error = obj.optString("error", obj.optString("message", ""));

                    if ("error".equalsIgnoreCase(status) || "forbidden".equalsIgnoreCase(status) || obj.has("error")) {
                        showStatus(error.length() > 0 ? error : "Could not send friend request.");
                        return;
                    }
                }
            } catch (Exception ignored) {}

            Toast.makeText(addFriendActivity.this, "Friend request sent to @" + receiver + "!", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (previewRunnable != null) {
            previewHandler.removeCallbacks(previewRunnable);
        }
    }
}