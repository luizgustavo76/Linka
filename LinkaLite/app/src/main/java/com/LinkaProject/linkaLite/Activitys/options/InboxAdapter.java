package com.LinkaProject.linkaLite;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import org.json.JSONObject;

public class InboxAdapter extends BaseAdapter {
    private Context context;
    private List<InboxItem> itemList;
    private LayoutInflater inflater;
    private ImageLoader imageLoader;
    private String url = "";
    private String username = "";
    private Runnable onListChanged;

    public InboxAdapter(Context context, List<InboxItem> itemList, String url, String username) {
        this(context, itemList, url, username, null);
    }

    public InboxAdapter(Context context, List<InboxItem> itemList, String url, String username, Runnable onListChanged) {
        this.context = context;
        this.itemList = itemList;
        this.inflater = LayoutInflater.from(context);
        this.imageLoader = new ImageLoader();
        this.url = url;
        this.username = username;
        this.onListChanged = onListChanged;
    }

    @Override
    public int getCount() {
        return itemList.size();
    }

    @Override
    public Object getItem(int position) {
        return itemList.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    static class ViewHolder {
        ImageView imgAvatar;
        TextView txtUsername;
        TextView txtBadgeType;
        TextView txtMessage;
        LinearLayout layoutActions;
        Button btnAccept;
        Button btnDenied;
    }

    private void removeItem(InboxItem item) {
        if (itemList.remove(item)) {
            notifyDataSetChanged();
            if (onListChanged != null) {
                onListChanged.run();
            }
        }
    }

    private boolean isEmptyOrNull(String s) {
        return s == null || s.trim().isEmpty() || "null".equalsIgnoreCase(s.trim());
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;

        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_inbox, parent, false);
            holder = new ViewHolder();
            holder.imgAvatar = (ImageView) convertView.findViewById(R.id.imgAvatar);
            holder.txtUsername = (TextView) convertView.findViewById(R.id.username);
            holder.txtBadgeType = (TextView) convertView.findViewById(R.id.txtBadgeType);
            holder.txtMessage = (TextView) convertView.findViewById(R.id.message);
            holder.layoutActions = (LinearLayout) convertView.findViewById(R.id.layoutActions);
            holder.btnAccept = (Button) convertView.findViewById(R.id.btnAccept);
            holder.btnDenied = (Button) convertView.findViewById(R.id.btnDenied);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        final InboxItem item = itemList.get(position);
        final String targetUser = item.getUsername();

        holder.txtUsername.setText("@" + targetUser);
        imageLoader.viewProfilePicture(context, targetUser, holder.imgAvatar);

        View.OnClickListener openProfileListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent intent = new Intent(context, profile.class);
                    intent.putExtra("username", targetUser);
                    context.startActivity(intent);
                } catch (Exception ignored) {}
            }
        };
        holder.imgAvatar.setOnClickListener(openProfileListener);
        holder.txtUsername.setOnClickListener(openProfileListener);

        String msg = item.getMessage();
        boolean isNullMsg = isEmptyOrNull(msg);

        if (item.getType() == InboxItem.TYPE_REQUEST) {
            holder.txtBadgeType.setText("REQUEST");
            holder.txtMessage.setText(isNullMsg ? "sent a friend request" : msg.trim());
            holder.layoutActions.setVisibility(View.VISIBLE);
            holder.btnAccept.setVisibility(View.VISIBLE);
            holder.btnAccept.setText("Accept");
            holder.btnDenied.setVisibility(View.VISIBLE);
            holder.btnDenied.setText("Denied");

            holder.btnAccept.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        JSONObject jsonAccept = new JSONObject();
                        jsonAccept.put("receiver", username);
                        jsonAccept.put("remittee", targetUser);
                        request.requestHTTP(url + "/accept", "post", jsonAccept, context);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    Toast.makeText(context, "Accepted @" + targetUser, Toast.LENGTH_SHORT).show();
                    removeItem(item);
                }
            });

            holder.btnDenied.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        JSONObject jsonDenied = new JSONObject();
                        jsonDenied.put("receiver", username);
                        jsonDenied.put("remittee", targetUser);
                        request.requestHTTP(url + "/denied", "post", jsonDenied, context);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    Toast.makeText(context, "Declined @" + targetUser, Toast.LENGTH_SHORT).show();
                    removeItem(item);
                }
            });
        } else {
            String badge = isEmptyOrNull(item.getNotifType()) ? "INBOX" : item.getNotifType().trim().toUpperCase();
            holder.txtBadgeType.setText(badge);
            holder.txtMessage.setText(isNullMsg ? badge.toLowerCase() : msg.trim());

            holder.layoutActions.setVisibility(View.VISIBLE);
            holder.btnAccept.setVisibility(View.GONE);
            holder.btnDenied.setVisibility(View.VISIBLE);
            holder.btnDenied.setText("mark as read");

            View.OnClickListener openActionListener = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String actionUrl = item.getActionUrl();
                    if (!isEmptyOrNull(actionUrl)) {
                        try {
                            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl.trim()));
                            context.startActivity(intent);
                        } catch (Exception ignored) {}
                    }
                }
            };
            holder.txtMessage.setOnClickListener(openActionListener);

            holder.btnDenied.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        if (item.getId() > 0) {
                            JSONObject jsonRead = new JSONObject();
                            jsonRead.put("id", item.getId());
                            jsonRead.put("username", username);
                            request.requestHTTP(url + "/inbox-notifications/read", "post", jsonRead, context);
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    removeItem(item);
                }
            });
        }

        return convertView;
    }
}
