package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class InboxActivity extends BaseActivity {
    private ListView lvInbox;
    private TextView tvInboxCount;
    private InboxAdapter adapter;
    private List<InboxItem> itemList;
    private Set<String> seenRequestUsers;
    private Set<Integer> seenNotificationIds;
    private String url = "";
    private String username = "";

    private ImageButton btnTopChat;
    private ImageButton navHome;
    private ImageButton navCommunities;
    private ImageButton fabNewPost;
    private ImageButton btnNotifications;
    private ImageButton btnProfile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_inbox);

        lvInbox = (ListView) findViewById(R.id.lvInbox);
        tvInboxCount = (TextView) findViewById(R.id.tvInboxCount);
        itemList = new ArrayList<InboxItem>();
        seenRequestUsers = new HashSet<String>();
        seenNotificationIds = new HashSet<Integer>();

        btnTopChat = (ImageButton) findViewById(R.id.btnTopChat);
        navHome = (ImageButton) findViewById(R.id.navHome);
        navCommunities = (ImageButton) findViewById(R.id.navCommunities);
        fabNewPost = (ImageButton) findViewById(R.id.fabNewPost);
        btnNotifications = (ImageButton) findViewById(R.id.btnNotifications);
        btnProfile = (ImageButton) findViewById(R.id.btnProfile);

        try {
            config cfg = new config();
            JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(InboxActivity.this, "config.cfg"));
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            url = server.getString("url");
            if (url.endsWith("/")) {
                url = url.substring(0, url.length() - 1);
            }
            username = fastLogin.getString("username").trim();
        } catch (JSONException e) {
            e.printStackTrace();
        }

        try {
            JSONObject payload = new JSONObject();
            payload.put("username", username);

            // 1. Pedidos de amizade continuam no /inbox
            String responseInbox = request.requestHTTP(url + "/inbox", "post", payload, InboxActivity.this);
            parseInboxRequests(responseInbox);

            // 2. Novo inbox de notificações (/inbox-notifications), com fallback para /notifications
            String responseInboxNotifs = request.requestHTTP(url + "/inbox-notifications", "post", payload, InboxActivity.this);
            int beforeCount = itemList.size();
            parseNotifications(responseInboxNotifs);

            if (itemList.size() == beforeCount && isEmptyOrNull(responseInboxNotifs)) {
                String responseLegacy = request.requestHTTP(url + "/notifications", "post", payload, InboxActivity.this);
                parseNotifications(responseLegacy);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        adapter = new InboxAdapter(this, itemList, url, username, new Runnable() {
            @Override
            public void run() {
                updateInboxCount();
            }
        });
        lvInbox.setAdapter(adapter);
        updateInboxCount();

        if (btnTopChat != null) {
            btnTopChat.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(InboxActivity.this, chatActivity.class));
                }
            });
        }

        if (navHome != null) {
            navHome.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(InboxActivity.this, HomeActivity.class));
                    finish();
                }
            });
        }

        if (navCommunities != null) {
            navCommunities.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(InboxActivity.this, Class.forName("com.LinkaProject.linkaLite.CommunitiesActivity")));
                    } catch (Exception ignored) {}
                }
            });
        }

        if (fabNewPost != null) {
            fabNewPost.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(InboxActivity.this, Class.forName("com.LinkaProject.linkaLite.NewPostActivity")));
                    } catch (Exception ignored) {}
                }
            });
        }

        if (btnProfile != null) {
            btnProfile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(InboxActivity.this, profile.class));
                }
            });
        }
    }

    private void updateInboxCount() {
        if (tvInboxCount != null) {
            tvInboxCount.setText(String.valueOf(itemList.size()));
        }
    }

    private boolean isEmptyOrNull(String s) {
        return s == null || s.trim().isEmpty() || "null".equalsIgnoreCase(s.trim());
    }

    private void parseInboxRequests(String jsonStr) {
        if (isEmptyOrNull(jsonStr)) return;
        try {
            JSONObject rootObject = new JSONObject(jsonStr);
            JSONArray inboxArray = rootObject.optJSONArray("inbox");
            if (inboxArray == null) return;

            for (int i = 0; i < inboxArray.length(); i++) {
                JSONArray subArray = inboxArray.optJSONArray(i);
                if (subArray != null && subArray.length() >= 2) {
                    String sender = subArray.optString(1, "").trim();
                    String message = subArray.length() >= 3 ? subArray.optString(2, "").trim() : "";
                    if (isEmptyOrNull(sender) || sender.equalsIgnoreCase(username)) continue;
                    if (seenRequestUsers.add(sender.toLowerCase())) {
                        itemList.add(new InboxItem(-1, sender, message, "REQUEST", "", InboxItem.TYPE_REQUEST));
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void parseNotifications(String jsonStr) {
        if (isEmptyOrNull(jsonStr)) return;
        try {
            String trimmed = jsonStr.trim();
            JSONArray notifArray = null;

            if (trimmed.startsWith("[")) {
                notifArray = new JSONArray(trimmed);
            } else if (trimmed.startsWith("{")) {
                JSONObject obj = new JSONObject(trimmed);
                notifArray = obj.optJSONArray("notifications");
                if (notifArray == null) {
                    notifArray = obj.optJSONArray("items");
                }
                if (notifArray == null) {
                    notifArray = obj.optJSONArray("inbox_notifications");
                }
            }

            if (notifArray == null) return;

            for (int i = 0; i < notifArray.length(); i++) {
                JSONObject itemObj = notifArray.optJSONObject(i);
                if (itemObj == null) continue;

                JSONObject row = (itemObj.has("notifications") && !itemObj.isNull("notifications") && itemObj.optJSONObject("notifications") != null)
                        ? itemObj.optJSONObject("notifications")
                        : itemObj;

                int notifId = row.optInt("id", -1);
                if (notifId > 0 && !seenNotificationIds.add(notifId)) {
                    continue;
                }

                String fromUser = row.optString("from_user", "").trim();
                if (isEmptyOrNull(fromUser)) {
                    fromUser = row.optString("actor_username", "").trim();
                }
                if (isEmptyOrNull(fromUser)) {
                    fromUser = row.optString("username", "").trim();
                }

                String notifType = row.optString("type", "").trim();
                if (isEmptyOrNull(notifType)) {
                    notifType = row.optString("action_type", "INBOX").trim();
                }

                String content = row.optString("content", "").trim();
                if (isEmptyOrNull(content)) {
                    content = row.optString("message", "").trim();
                }

                String actionUrl = row.optString("action_url", "").trim();
                if (isEmptyOrNull(actionUrl)) {
                    actionUrl = row.optString("url", "").trim();
                }

                // Evita lixo de auto-interação sem conteúdo útil
                boolean isSelf = !isEmptyOrNull(fromUser) && !isEmptyOrNull(username) && fromUser.equalsIgnoreCase(username);
                if (isSelf && isEmptyOrNull(content)) {
                    continue;
                }
                if (isEmptyOrNull(fromUser) && isEmptyOrNull(content) && notifId <= 0) {
                    continue;
                }
                if (isEmptyOrNull(fromUser)) {
                    fromUser = "Linka";
                }

                itemList.add(new InboxItem(notifId, fromUser, content, notifType, actionUrl, InboxItem.TYPE_NOTIFICATION));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
