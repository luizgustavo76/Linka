package com.LinkaProject.linkaLite;

import org.json.JSONObject;
import org.json.JSONException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.Toast;

public class EditAccount extends BaseActivity {

    private ImageButton btnChangePicture;
    private ImageButton btnHome;
    private EditText edtBiography;
    private EditText edtName;
    private EditText edtBanner;
    private View bannerPreview;
    private LinkaColorPickerOverlay colorPickerOverlay;
    private String name = "";
    private String url = "";
    private String biography = "";
    private String initialBanner = "";
    private static final int PICK_IMAGE_REQUEST = 1001;
    private String username = "";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.edit_account_activity);

        try {
            config cfg = new config();
            JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(EditAccount.this, "config.cfg"));
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            url = server.optString("url", "");
            username = fastLogin.optString("username", "");
        } catch (JSONException e) {
            e.printStackTrace();
        }

        btnChangePicture = (ImageButton) findViewById(R.id.btnChangePicture);
        TextView txtEditUsername = (TextView) findViewById(R.id.txtEditUsername);
        ImageView imgProfile = (ImageView) findViewById(R.id.imgProfile);
        edtName = (EditText) findViewById(R.id.edtName);
        Button btnSend = (Button) findViewById(R.id.btnSend);
        edtBanner = (EditText) findViewById(R.id.edtBanner);
        bannerPreview = findViewById(R.id.bannerPreview);

        if (username != null && !username.isEmpty()) {
            txtEditUsername.setText("@" + username);
        }

        ImageLoader imageLoader = new ImageLoader();
        imageLoader.viewProfilePicture(EditAccount.this, username, imgProfile);

        btnChangePicture.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openGallery();
            }
        });

        initialBanner = getIntent().getStringExtra("banner_color");
        if (initialBanner == null || initialBanner.trim().isEmpty()) {
            initialBanner = "#1E242B";
        } else {
            initialBanner = initialBanner.trim();
            if (!initialBanner.startsWith("#")) {
                initialBanner = "#" + initialBanner;
            }
        }

        if (edtBanner != null) {
            edtBanner.setText(initialBanner);
            applyBannerPreview(initialBanner);

            edtBanner.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openColorPicker();
                }
            });
        }

        if (bannerPreview != null) {
            bannerPreview.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openColorPicker();
                }
            });
        }

        btnSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!name.equals(edtName.getText().toString())){
                    try{
                        JSONObject jsonName = new JSONObject();
                        jsonName.put("new_name", name);
                        jsonName.put("username", username);
                        request.requestHTTP(url + "/change-name", "post", jsonName, EditAccount.this);
                    }catch(JSONException e){
                        e.printStackTrace();
                    }
                }
                if (!biography.equals(edtBiography.getText().toString())){
                    try{
                        JSONObject jsonBio = new JSONObject();
                        jsonBio.put("edit-mode", "bio");
                        jsonBio.put("content", edtBiography.getText().toString());
                        jsonBio.put("username", username);
                        request.requestHTTP(url + "/edit", "post", jsonBio, EditAccount.this);
                    }catch(JSONException e){
                        e.printStackTrace();
                    }
                }
                if (!edtBanner.getText().toString().equals(initialBanner)){
                    try{
                        JSONObject jsonBanner = new JSONObject();
                        jsonBanner.put("username", username);
                        jsonBanner.put("hex_color", edtBanner.getText().toString());
                        request.requestHTTP(url + "/update-hex-banner", "post", jsonBanner, EditAccount.this);
                    }catch(JSONException e){
                        e.printStackTrace();
                    }
                }
                finish();
            }
        });

        biography = getIntent().getStringExtra("biography");
        if (biography == null) {
            biography = "";
        }
        edtBiography = (EditText) findViewById(R.id.edtBiography);
        edtBiography.setText(biography);
    }

    private void openColorPicker() {
        String currentHex = (edtBanner != null) ? edtBanner.getText().toString() : "#1E242B";

        colorPickerOverlay = new LinkaColorPickerOverlay(
                EditAccount.this,
                currentHex,
                new LinkaColorPickerOverlay.OnColorPickedListener() {
                    @Override
                    public void onColorPicked(String hexColor) {
                        if (edtBanner != null) {
                            edtBanner.setText(hexColor);
                        }
                        applyBannerPreview(hexColor);
                    }
                }
        );
        colorPickerOverlay.show();
    }

    private void applyBannerPreview(String hexColor) {
        if (bannerPreview == null || hexColor == null) return;
        String cleaned = hexColor.trim();
        if (!cleaned.startsWith("#")) {
            cleaned = "#" + cleaned;
        }
        try {
            bannerPreview.setBackgroundColor(Color.parseColor(cleaned));
        } catch (IllegalArgumentException ignored) {
        }
    }

    @Override
    public void onBackPressed() {
        if (colorPickerOverlay != null && colorPickerOverlay.isShowing()) {
            colorPickerOverlay.dismiss();
            return;
        }
        super.onBackPressed();
    }

    private void openGallery() {
        Intent intent = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        intent.setType("image/*");
        startActivityForResult(intent, PICK_IMAGE_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PICK_IMAGE_REQUEST && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri selectedImageUri = data.getData();
            Uri safeUri = UploadTask.copyUriToCache(this, selectedImageUri, "avatar_upload_temp.jpg");

            ImageView imgProfile = (ImageView) findViewById(R.id.imgProfile);
            if (imgProfile != null && safeUri != null) {
                imgProfile.setImageURI(null);
                imgProfile.setImageURI(safeUri);
            }

            new UploadProfilePicTask().execute(safeUri);
        }
    }

    private class UploadProfilePicTask extends AsyncTask<Uri, Void, String> {
        @Override
        protected String doInBackground(Uri... uris) {
            Uri selectedImageUri = uris[0];
            String fullUrl = url + "/upload-profile";
            return UploadTask.uploadProfilePicture(EditAccount.this, selectedImageUri, fullUrl, username);
        }

        @Override
        protected void onPostExecute(String result) {
            if (result != null && !result.contains("error")) {
                Toast.makeText(EditAccount.this, "Profile picture updated!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(EditAccount.this, "Error in update pfp", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
