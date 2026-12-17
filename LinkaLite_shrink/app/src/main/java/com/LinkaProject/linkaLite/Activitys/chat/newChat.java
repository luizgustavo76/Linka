package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;

import com.LinkaProject.linkaLite.BaseActivity;
import com.LinkaProject.linkaLite.CommunityIndex;
import com.LinkaProject.linkaLite.EnterGroup;
import com.LinkaProject.linkaLite.ExternalChat;
import com.LinkaProject.linkaLite.InboxActivity;
import com.LinkaProject.linkaLite.NewGroupActivity;
import com.LinkaProject.linkaLite.R;
import com.LinkaProject.linkaLite.profile;

public class newChat extends BaseActivity {
    private Button btnNewGroup;
    private Button btnExternalServer;
    private Button btnEnterGroup;
    private ImageButton navHome;
    private ImageButton navCommunities;
    private ImageButton fabNewPost;
    private ImageButton btnNotifications;
    private ImageButton btnProfile;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_activity_new_chat(this));

        navHome = (ImageButton) findViewById(R.id.navHome);
        navCommunities = (ImageButton) findViewById(R.id.navCommunities);
        fabNewPost = (ImageButton) findViewById(R.id.fabNewPost);
        btnNotifications = (ImageButton) findViewById(R.id.btnNotifications);
        btnProfile = (ImageButton) findViewById(R.id.btnProfile);

        btnNewGroup = (Button) findViewById(R.id.btnNewGroup);
        btnExternalServer = (Button) findViewById(R.id.btnExternalServer);
        btnEnterGroup = (Button) findViewById(R.id.btnEnterGroup);

        btnEnterGroup.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(newChat.this, EnterGroup.class);
                startActivity(intent);
            }
        });

        btnNewGroup.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(newChat.this, NewGroupActivity.class);
                startActivity(intent);
            }
        });

        btnExternalServer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(newChat.this, ExternalChat.class);
                startActivity(intent);
            }
        });

        if (navCommunities != null) {
            navCommunities.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(newChat.this, CommunityIndex.class));
                }
            });
        }

        if (btnNotifications != null) {
            btnNotifications.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(newChat.this, InboxActivity.class));
                }
            });
        }

        if (btnProfile != null) {
            btnProfile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(newChat.this, profile.class));
                }
            });
        }
    }
}