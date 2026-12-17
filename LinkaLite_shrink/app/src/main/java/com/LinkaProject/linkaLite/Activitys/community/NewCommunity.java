package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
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

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class NewCommunity extends BaseActivity {
    private static final int REQ_PICK_ICON = 1001;
    private static final int REQ_PICK_BANNER = 1002;

    private String url = "";
    private String username = "";
    private String tokenSession = "";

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
    private Button btnUploadIcon;
    private Button btnUploadBanner;

    private String lastLoadedIconUrl = "";
    private String lastLoadedBannerUrl = "";
    private boolean iconToggled = false;
    private boolean bannerToggled = false;

    private boolean isUploadingIcon = false;
    private boolean isUploadingBanner = false;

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
            tokenSession = (fastLogin != null) ? fastLogin.optString("token_session", "") : "";
        } catch (JSONException e) {
            e.printStackTrace();
        }

        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_new_community(this));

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
        btnUploadIcon = (Button) findViewById(R.id.btnUploadIcon);
        btnUploadBanner = (Button) findViewById(R.id.btnUploadBanner);

        setupLiveTextPreview();
        setupImageUrlPreview();

        btnUrlBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!bannerToggled) {
                    edtBannerUrl.setVisibility(View.GONE);
                    bannerToggled = true;
                } else {
                    edtBannerUrl.setVisibility(View.VISIBLE);
                    bannerToggled = false;
                    btnUrlBanner.setText("close");
                }
            }
        });

        btnUrlIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!iconToggled) {
                    edtIconUrl.setVisibility(View.GONE);
                    iconToggled = true;
                } else {
                    edtIconUrl.setVisibility(View.VISIBLE);
                    iconToggled = false;
                    btnUrlIcon.setText("close");
                }
            }
        });

        btnUploadIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isUploadingIcon) {
                    Toast.makeText(NewCommunity.this, "Icon upload in progress...", Toast.LENGTH_SHORT).show();
                    return;
                }
                openImagePicker(REQ_PICK_ICON);
            }
        });

        btnUploadBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isUploadingBanner) {
                    Toast.makeText(NewCommunity.this, "Banner upload in progress...", Toast.LENGTH_SHORT).show();
                    return;
                }
                openImagePicker(REQ_PICK_BANNER);
            }
        });

        btnCreateCommunity.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isUploadingIcon || isUploadingBanner) {
                    Toast.makeText(NewCommunity.this, "Wait for image upload to finish", Toast.LENGTH_SHORT).show();
                    return;
                }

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

    private void openImagePicker(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(intent, "Select Image"), requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }

        Uri selectedUri = data.getData();
        String uploadEndpoint = resolveUploadImageEndpoint();

        if (requestCode == REQ_PICK_ICON) {
            Uri cachedUri = UploadTask.copyUriToCache(this, selectedUri, "community_icon_temp.jpg");
            loadLocalPreviewAsync(cachedUri, imgIcon, 128);
            startIconUpload(cachedUri, uploadEndpoint);
        } else if (requestCode == REQ_PICK_BANNER) {
            Uri cachedUri = UploadTask.copyUriToCache(this, selectedUri, "community_banner_temp.jpg");
            loadLocalPreviewAsync(cachedUri, imgBanner, 512);
            startBannerUpload(cachedUri, uploadEndpoint);
        }
    }

    private String resolveUploadImageEndpoint() {
        String base = (url != null) ? url.trim() : "";
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/upload-image";
    }

    private void startIconUpload(Uri fileUri, String uploadEndpoint) {
        isUploadingIcon = true;
        btnUploadIcon.setEnabled(false);
        btnUploadIcon.setText("Uploading...");

        UploadTask.uploadProfilePictureAndGetUrl(
                this,
                fileUri,
                uploadEndpoint,
                username,
                tokenSession,
                new UploadTask.UploadUrlCallback() {
                    @Override
                    public void onSuccess(String imageUrl, String rawResponse) {
                        isUploadingIcon = false;
                        btnUploadIcon.setEnabled(true);
                        btnUploadIcon.setText("Upload");
                        lastLoadedIconUrl = imageUrl;
                        edtIconUrl.setText(imageUrl);
                        Toast.makeText(NewCommunity.this, "Icon uploaded!", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        isUploadingIcon = false;
                        btnUploadIcon.setEnabled(true);
                        btnUploadIcon.setText("Upload");
                        Toast.makeText(NewCommunity.this, "Icon upload failed: " + errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void startBannerUpload(Uri fileUri, String uploadEndpoint) {
        isUploadingBanner = true;
        btnUploadBanner.setEnabled(false);
        btnUploadBanner.setText("Uploading...");

        UploadTask.uploadProfilePictureAndGetUrl(
                this,
                fileUri,
                uploadEndpoint,
                username,
                tokenSession,
                new UploadTask.UploadUrlCallback() {
                    @Override
                    public void onSuccess(String imageUrl, String rawResponse) {
                        isUploadingBanner = false;
                        btnUploadBanner.setEnabled(true);
                        btnUploadBanner.setText("Upload");
                        lastLoadedBannerUrl = imageUrl;
                        edtBannerUrl.setText(imageUrl);
                        Toast.makeText(NewCommunity.this, "Banner uploaded!", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(String errorMessage) {
                        isUploadingBanner = false;
                        btnUploadBanner.setEnabled(true);
                        btnUploadBanner.setText("Upload");
                        Toast.makeText(NewCommunity.this, "Banner upload failed: " + errorMessage, Toast.LENGTH_LONG).show();
                    }
                }
        );
    }

    private void loadLocalPreviewAsync(final Uri localUri, final ImageView targetView, final int maxSide) {
        if (localUri == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                InputStream input = null;
                Bitmap decoded = null;
                try {
                    if ("file".equalsIgnoreCase(localUri.getScheme()) && localUri.getPath() != null) {
                        input = new FileInputStream(new File(localUri.getPath()));
                    } else {
                        input = getContentResolver().openInputStream(localUri);
                    }
                    if (input != null) {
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
                }

                final Bitmap finalBitmap = decoded;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing() && finalBitmap != null) {
                            targetView.setImageBitmap(finalBitmap);
                        }
                    }
                });
            }
        }).start();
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