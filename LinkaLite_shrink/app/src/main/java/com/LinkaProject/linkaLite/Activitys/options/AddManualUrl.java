package com.LinkaProject.linkaLite;

import android.app.Activity;
import android.content.Intent;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.Toast;
import android.widget.SimpleAdapter;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
public class AddManualUrl extends BaseActivity{
    private ImageButton btnHome;
    private ImageButton btnChat;
    private ImageButton btnOptions;
    private ImageButton btnProfile;
    private EditText edtUrl;
    private Button btnAdd;
    public void onCreate(Bundle savedInstanceState){
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_activity_add_manual(this));
        edtUrl = (EditText) findViewById(R.id.edtUrl);
        btnAdd = (Button) findViewById(R.id.btnAdd);
        if (btnAdd != null) {
            btnAdd.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String inputUrl = edtUrl.getText().toString().trim();
                    if (inputUrl.length() > 0) {
                        config cfg = new config();
                        cfg.toggleUrl(AddManualUrl.this, inputUrl);
                        edtUrl.setText("");
                    }
                }
            });
        }
    }   
}