package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ListView;
import android.widget.SimpleAdapter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class optionActivity extends BaseActivity {

    private ListView optionsListView;
    private CheckBox btnExternalPlayer;
    private CheckBox btnAutomaticPlay;
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_options);
        btnAutomaticPlay = (Checkbox) findViewById(R.id.btnAutomaticPlay);
        btnExternalPlayer = (CheckBox) findViewById(R.id.btnExternalPlayer);
        optionsListView = (ListView) findViewById(R.id.optionsListView);

        List data = new ArrayList();
        addItem(data, "Edit timeline", "Customize feeds, federations and post sources");
        addItem(data, "Inbox", "View messages and notifications");
        addItem(data, "Friends", "Manage your contacts and federation friends");
        addItem(data, "Change server", "Switch or configure your current node server");

        SimpleAdapter adapter = new SimpleAdapter(
                this,
                data,
                R.layout.item_option,
                new String[] {"title", "subtitle"},
                new int[] {R.id.txtOptionTitle, R.id.txtOptionSubtitle}
        );
        optionsListView.setAdapter(adapter);

        final SharedPreferences prefs = getSharedPreferences("linka_prefs", MODE_PRIVATE);

        if (btnExternalPlayer != null) {
            btnExternalPlayer.setChecked(prefs.getBoolean("external_player_default", false));
            btnExternalPlayer.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    prefs.edit()
                            .putBoolean("external_player_default", isChecked)
                            .apply();
                }
            });
        }
         if (btnAutomaticPlay != null) {
            btnAutomaticPlay.setChecked(prefs.getBoolean("automatic_play_default", false));
            btnAutomaticPlay.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    prefs.edit()
                            .putBoolean("automatic_play_default", isChecked)
                            .apply();
                }
            });
        }

        optionsListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                switch (position) {
                    case 0:
                        startActivity(new Intent(optionActivity.this, MainEditTimeline.class));
                        break;
                    case 1:
                        startActivity(new Intent(optionActivity.this, InboxActivity.class));
                        break;
                    case 2:
                        startActivity(new Intent(optionActivity.this, addFriendActivity.class));
                        break;
                    case 3:
                        startActivity(new Intent(optionActivity.this, ChangeServer.class));
                        break;
                }
            }
        });
    }

    private void addItem(List list, String title, String subtitle) {
        Map item = new HashMap();
        item.put("title", title);
        item.put("subtitle", subtitle);
        list.add(item);
    }
}
