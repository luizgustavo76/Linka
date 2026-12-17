package com.LinkaProject.linkaLite;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.AsyncTask;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;

public class ChatBubbleView extends LinearLayout {
    private TextView txtMessage;
    private ImageView imgProfile;
    private TextView txtUsername;
    private LinearLayout bubbleContainer;

    public ChatBubbleView(Context context, String text, boolean isMe, String username) {
        this(context, text, isMe, username, false);
    }

    public ChatBubbleView(Context context, String text, boolean isMe, String username, boolean isRepeated) {
        super(context);
        init(context, text, isMe, username, isRepeated);
    }

    private void init(final Context context, String text, boolean isMe, String username, boolean isRepeated) {
        LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
        com.LinkaProject.linkaLite.L.v_chat_bubble_item((this).getContext());

        bubbleContainer = (LinearLayout) findViewById(R.id.bubbleContainer);
        txtMessage = (TextView) findViewById(R.id.txtMessage);
        imgProfile = (ImageView) findViewById(R.id.imgProfile);
        txtUsername = (TextView) findViewById(R.id.txtUsername);

        String safeUsername = (username != null && username.trim().length() > 0) ? username.trim() : "?";
        txtUsername.setText(safeUsername);

        if (isRepeated) {
            txtUsername.setVisibility(View.GONE);
            imgProfile.setVisibility(View.INVISIBLE);
        } else {
            txtUsername.setVisibility(View.VISIBLE);
            imgProfile.setVisibility(View.VISIBLE);

            Bitmap defaultAvatar = AvatarGenerator.generateAvatar(safeUsername, 128);
            if (defaultAvatar != null) {
                imgProfile.setImageBitmap(defaultAvatar);
            }

            if (!safeUsername.equals("?")) {
                ImageLoader imageLoader = new ImageLoader();
                imageLoader.viewProfilePicture(context, safeUsername, imgProfile);
            }
        }

        if (isMe) {
            bubbleContainer.setGravity(Gravity.RIGHT);
            txtMessage.setBackgroundResource(R.drawable.bg_bubble_mine);
        } else {
            bubbleContainer.setGravity(Gravity.LEFT);
            txtMessage.setBackgroundResource(R.drawable.bg_bubble_other);
        }

        // Verifica se a mensagem contém a tag [INVITE]
        if (text != null && text.contains("[INVITE]")) {
            int idx = text.indexOf("[INVITE]");
            final String inviteCode = text.substring(idx + 8).trim();

            txtMessage.setText("Group Invite\nCode: " + inviteCode + "\n\nTap to join group");
            txtMessage.setTextColor(Color.parseColor("#0F172A"));
            txtMessage.setTypeface(null, Typeface.BOLD);

            // Card estilo Linka (Fundo azul claro #E0F2FE e borda #0284C7) compatível com API 5+
            GradientDrawable inviteBg = new GradientDrawable();
            inviteBg.setShape(GradientDrawable.RECTANGLE);
            inviteBg.setColor(Color.parseColor("#E0F2FE"));
            inviteBg.setCornerRadius(24f);
            inviteBg.setStroke(2, Color.parseColor("#0284C7"));
            txtMessage.setBackgroundDrawable(inviteBg);

            txtMessage.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showJoinDialog(context, inviteCode);
                }
            });
        } else {
            txtMessage.setText(text);
            txtMessage.setOnClickListener(null);
        }
    }

    private void showJoinDialog(final Context context, final String inviteCode) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle("Group Invitation");
        builder.setMessage("Do you want to join this group using invite code \"" + inviteCode + "\"?");
        builder.setPositiveButton("Join Group", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                new JoinGroupTask(context, inviteCode).execute();
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private static class JoinGroupTask extends AsyncTask<Void, Void, String> {
        private Context ctx;
        private String code;

        public JoinGroupTask(Context ctx, String code) {
            this.ctx = ctx;
            this.code = code;
        }

        @Override
        protected String doInBackground(Void... params) {
            try {
                config cfg = new config();
                String rawCfg = cfg.loadCfgAsJson(ctx, "config.cfg");
                JSONObject jsonCfg = new JSONObject(rawCfg);
                String baseUrl = jsonCfg.getJSONObject("SERVER").getString("url").trim();
                if (baseUrl.endsWith("/")) {
                    baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
                }
                String myUser = jsonCfg.getJSONObject("FAST_LOGIN").getString("username").replace("@", "").trim();

                JSONObject payload = new JSONObject();
                payload.put("username", myUser);
                payload.put("code", code);

                return request.requestHTTP(baseUrl + "/join-group", "POST", payload, ctx);
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        @Override
        protected void onPostExecute(String response) {
            if (response == null || response.trim().length() == 0) {
                Toast.makeText(ctx, "Connection error while joining group.", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                JSONObject json = new JSONObject(response.trim());
                String status = json.optString("status", "Unknown response");
                Toast.makeText(ctx, status, Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(ctx, "Failed to process server response.", Toast.LENGTH_SHORT).show();
            }
        }
    }
}