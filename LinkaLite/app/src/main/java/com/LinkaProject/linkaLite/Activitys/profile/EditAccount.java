package com.LinkaProject.linkaLite;

import org.json.JSONObject;
import org.json.JSONException;
import android.app.Activity;
import android.content.Intent;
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
    private String url = "";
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
        Button btnSend = (Button) findViewById(R.id.btnSend);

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

        btnSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        String biography = getIntent().getStringExtra("biography");
        if (biography == null) {
            biography = "";
        }
        edtBiography = (EditText) findViewById(R.id.edtBiography);
        edtBiography.setText(biography);
    }

    private void openGallery() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Select the profile picture"), PICK_IMAGE_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PICK_IMAGE_REQUEST && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri selectedImageUri = data.getData();
            new UploadProfilePicTask().execute(selectedImageUri);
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