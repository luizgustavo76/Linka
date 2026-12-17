package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.os.AsyncTask;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public class AddGroupMember extends BaseActivity {
    private ImageButton btnBack;
    private ImageButton btnHome;
    private ImageButton btnChat;
    private ImageButton btnOptions;
    private ImageButton btnProfile;
    private ListView lvFriends;
    private FriendsAdapter adapter;
    private List<FriendItem> friendsList;
    private String url = "";
    private String myUsername = "";
    private int groupId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_add_group_member(this));

        groupId = getIntent().getIntExtra("group_id", -1);

        btnBack = (ImageButton) findViewById(R.id.btnBack);
        btnHome = (ImageButton) findViewById(R.id.btnHome);
        btnChat = (ImageButton) findViewById(R.id.btnChat);
        btnOptions = (ImageButton) findViewById(R.id.btnOptions);
        btnProfile = (ImageButton) findViewById(R.id.btnProfile);
        lvFriends = (ListView) findViewById(R.id.lvFriends);

        friendsList = new ArrayList<FriendItem>();
        adapter = new FriendsAdapter(AddGroupMember.this, friendsList);
        lvFriends.setAdapter(adapter);

        try {
            config cfg = new config();
            JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(AddGroupMember.this, "config.cfg"));
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            url = server.getString("url");
            myUsername = fastLogin.getString("username");
        } catch (Exception e) {
            e.printStackTrace();
        }

        new LoadFriendsTask().execute();

        lvFriends.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                FriendItem clickedItem = friendsList.get(position);
                new SendInviteTask(clickedItem).execute();
            }
        });

        if (btnBack != null) {
            btnBack.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }

        btnHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                navigateFast(HomeActivity.class);
            }
        });

        btnChat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                navigateFast(chatActivity.class);
            }
        });

        btnOptions.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                navigateFast(optionActivity.class);
            }
        });

        btnProfile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                navigateFast(profile.class);
            }
        });
    }

    private void navigateFast(Class<?> target) {
        Intent intent = new Intent(AddGroupMember.this, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(intent);
        overridePendingTransition(0, 0);
    }

    private class LoadFriendsTask extends AsyncTask<Void, Void, String> {
        @Override
        protected String doInBackground(Void... params) {
            try {
                JSONObject jsonPayload = new JSONObject();
                jsonPayload.put("username", myUsername);
                return request.requestHTTP(url + "/friends", "POST", jsonPayload, AddGroupMember.this);
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(String response) {
            if (response == null || response.trim().equals("")) return;
            try {
                JSONObject jsonFriendsObj = new JSONObject(response);
                if (jsonFriendsObj.has("friends")) {
                    JSONArray friends = jsonFriendsObj.getJSONArray("friends");
                    friendsList.clear();
                    for (int i = 0; i < friends.length(); i++) {
                        JSONArray pair = friends.getJSONArray(i);
                        String friend = pair.getString(0).equalsIgnoreCase(myUsername) ? pair.getString(1) : pair.getString(0);
                        friendsList.add(new FriendItem(friend));
                    }
                    adapter.notifyDataSetChanged();
                }
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }
    }

    private class SendInviteTask extends AsyncTask<Void, Void, Boolean> {
        private FriendItem targetFriend;

        public SendInviteTask(FriendItem friend) {
            this.targetFriend = friend;
        }

        @Override
        protected Boolean doInBackground(Void... params) {
            try {
                String friendName = targetFriend.getUsername();
                JSONObject jsonInvite = new JSONObject();
                jsonInvite.put("username", myUsername);
                jsonInvite.put("acess_limit", 1);
                jsonInvite.put("expire_at", "never expire");
                jsonInvite.put("group_id", groupId);

                String inviteResp = request.requestHTTP(url + "/generate-invite", "POST", jsonInvite, AddGroupMember.this);
                Log.d("LINKA_INVITE", "group_id=" + groupId + " | resp=" + inviteResp);

                if (inviteResp == null || !inviteResp.trim().startsWith("{")) {
                    return false;
                }

                JSONObject responseInvite = new JSONObject(inviteResp);
                String code = responseInvite.optString("code", "");
                if (code.length() == 0) {
                    return false;
                }

                JSONObject jsonMessage = new JSONObject();
                jsonMessage.put("receiver", friendName);
                jsonMessage.put("sender", myUsername);
                jsonMessage.put("message", "[INVITE]" + code);
                request.requestHTTP(url + "/send-message", "POST", jsonMessage, AddGroupMember.this);
                return true;
            } catch (Exception e) {
                e.printStackTrace();
                return false;
            }
        }

        @Override
        protected void onPostExecute(Boolean ok) {
            if (ok && targetFriend.getType() == FriendsAdapter.TYPE_FRIEND) {
                Intent intent = new Intent(AddGroupMember.this, DmChat.class);
                intent.putExtra("friend", targetFriend.getUsername());
                startActivity(intent);
            } else if (!ok) {
                Toast.makeText(AddGroupMember.this, "Erro ao enviar convite", Toast.LENGTH_SHORT).show();
            }
        }
    }
}