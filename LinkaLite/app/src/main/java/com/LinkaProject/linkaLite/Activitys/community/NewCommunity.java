package com.LinkaProject.linkaLite;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Button;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class NewCommunity extends BaseActivity {
    private String url = "";
    private String username = "";

    private EditText edtName;
    private EditText edtDescription;
    private EditText edtBannerUrl;
    private EditText edtIconUrl;
    private Button btnCreateCommunity;

    private ImageView imgBanner;
    private ImageView imgIcon;
    private TextView txtCommunityName;
    private TextView txtCommunityDesc;
    private EditText edtReferenceName;
    private Button btnUrlIcon;
    private Button btnUrlBanner;
    private String lastLoadedIconUrl = "";
    private String lastLoadedBannerUrl = "";
    private boolean iconToggled = false;
    private boolean bannerToggled = false;
    @Override
    public void onCreate(Bundle savedInstanceState) {
        try {
            config cfg = new config();
            String rawCfg = cfg.loadCfgAsJson(NewCommunity.this, "config.cfg");
            JSONObject jsonCfg = new JSONObject(rawCfg);
            JSONObject server = jsonCfg.optJSONObject("SERVER");
            JSONObject fastLogin = jsonCfg.optJSONObject("FAST_LOGIN");
            url = (server != null) ? server.optString("url", "http://linkaProject.pythonanywhere.com") : "http://linkaProject.pythonanywhere.com";
            username = (fastLogin != null) ? fastLogin.optString("username", "") : "";
        } catch (JSONException e) {
            e.printStackTrace();
        }

        super.onCreate(savedInstanceState);
        setContentView(R.layout.new_community);

        imgBanner = (ImageView) findViewById(R.id.imgBanner);
        imgIcon = (ImageView) findViewById(R.id.imgIcon);
        txtCommunityName = (TextView) findViewById(R.id.txtCommunityName);
        txtCommunityDesc = (TextView) findViewById(R.id.txtCommunityDesc);
        edtReferenceName = (EditText) findViewById(R.id.edtReferenceName);
        edtBannerUrl = (EditText) findViewById(R.id.edtBannerUrl);
        edtIconUrl = (EditText) findViewById(R.id.edtIconUrl);
        edtName = (EditText) findViewById(R.id.edtName);
        edtDescription = (EditText) findViewById(R.id.edtDescription);
        btnCreateCommunity = (Button) findViewById(R.id.btnCreateCommunity);
        btnUrlBanner = (Button) findViewById(R.id.btnUrlBanner);
        btnUrlIcon = (Button) findViewById(R.id.btnUrlIcon);
        setupLiveTextPreview();
        setupImageUrlPreview();
        btnUrlBanner.setOnClickListener(new View.OnClickListener(){
            public void onClick(View v){
                if(!bannerToggled){
                    edtBannerUrl.setVisibility(View.GONE);
                    bannerToggled = true;
                }else{
                    edtBannerUrl.setVisibility(View.VISIBLE);
                    bannerToggled = false;
                    btnUrlBanner.setText("close");
                }
            }
        });
        btnUrlIcon.setOnClickListener(new View.OnClickListener(){
            public void onClick(View v){
                if(!bannerToggled){
                    edtIconUrl.setVisibility(View.GONE);
                    iconToggled = true;
                }else{
                    edtIconUrl.setVisibility(View.VISIBLE);
                    iconToggled = false;
                    btnUrlIcon.setText("close");
                }
            }
        });
        btnCreateCommunity.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String name = edtName.getText().toString().trim();
                String description = edtDescription.getText().toString().trim();
                String iconUrl = edtIconUrl.getText().toString().trim();
                String bannerUrl = edtBannerUrl.getText().toString().trim();
                String referenceName = edtReferenceName.getText().toString().trim();
                if (name.length() == 0) {
                    Toast.makeText(NewCommunity.this, "Please enter a community name", Toast.LENGTH_SHORT).show();
                    return;
                }

                createCommunity(name, description, iconUrl, bannerUrl, referenceName);
            }
        });
    }

    private void setupLiveTextPreview() {
        edtName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                txtCommunityName.setText(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        edtDescription.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                txtCommunityDesc.setText(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void setupImageUrlPreview() {
        edtIconUrl.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    triggerIconLoad();
                }
            }
        });

        edtIconUrl.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    triggerIconLoad();
                }
                return false;
            }
        });

        edtBannerUrl.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    triggerBannerLoad();
                }
            }
        });

        edtBannerUrl.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    triggerBannerLoad();
                }
                return false;
            }
        });
    }

    private void triggerIconLoad() {
        String iconUrl = edtIconUrl.getText().toString().trim();
        if (iconUrl.length() == 0) {
            lastLoadedIconUrl = "";
            imgIcon.setImageDrawable(null);
            return;
        }
        if (iconUrl.equals(lastLoadedIconUrl)) {
            return;
        }
        if (!iconUrl.startsWith("http://") && !iconUrl.startsWith("https://")) {
            return;
        }
        lastLoadedIconUrl = iconUrl;
        loadBitmapAsync(iconUrl, imgIcon, 128);
    }

    private void triggerBannerLoad() {
        String bannerUrl = edtBannerUrl.getText().toString().trim();
        if (bannerUrl.length() == 0) {
            lastLoadedBannerUrl = "";
            imgBanner.setImageDrawable(null);
            return;
        }
        if (bannerUrl.equals(lastLoadedBannerUrl)) {
            return;
        }
        if (!bannerUrl.startsWith("http://") && !bannerUrl.startsWith("https://")) {
            return;
        }
        lastLoadedBannerUrl = bannerUrl;
        loadBitmapAsync(bannerUrl, imgBanner, 512);
    }

    private void loadBitmapAsync(final String imageUrl, final ImageView targetView, final int maxSide) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                InputStream input = null;
                Bitmap decoded = null;
                try {
                    URL u = new URL(imageUrl);
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setInstanceFollowRedirects(true);
                    conn.connect();

                    if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                        input = conn.getInputStream();
                        Bitmap raw = BitmapFactory.decodeStream(input);
                        if (raw != null) {
                            decoded = scaleDownIfNeeded(raw, maxSide);
                            if (decoded != raw) {
                                raw.recycle();
                            }
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    if (input != null) {
                        try {
                            input.close();
                        } catch (Exception ignored) {
                        }
                    }
                    if (conn != null) {
                        conn.disconnect();
                    }
                }

                final Bitmap finalBitmap = decoded;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        if (finalBitmap != null) {
                            targetView.setImageBitmap(finalBitmap);
                        }
                    }
                });
            }
        }).start();
    }

    private Bitmap scaleDownIfNeeded(Bitmap bitmap, int maxSide) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= maxSide && height <= maxSide) {
            return bitmap;
        }
        float ratio = Math.min((float) maxSide / width, (float) maxSide / height);
        int newWidth = Math.max(1, Math.round(width * ratio));
        int newHeight = Math.max(1, Math.round(height * ratio));
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true);
    }

    private void createCommunity(String name, String description, String iconUrl, String bannerUrl, String referenceName) {
        try {
            JSONObject jsonCommunity = new JSONObject();
            jsonCommunity.put("username", username);
            jsonCommunity.put("community_name", name);
            jsonCommunity.put("description", description);
            jsonCommunity.put("icon_image", iconUrl);
            jsonCommunity.put("reference_name", referenceName);
            jsonCommunity.put("banner_image", bannerUrl);
            request.requestHTTP(url + "/new-community", "post", jsonCommunity, NewCommunity.this);
        } catch (JSONException e) {
            e.printStackTrace();
        }
        finish();
    }
}