package com.LinkaProject.linkaLite;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.List;

public class CommentAdapter extends ArrayAdapter<Comment> {
    private static final int TYPE_EMPTY = 0;
    private static final int TYPE_COMMENT = 1;

    public interface OnCommentActionListener {
        void onReplyClick(Comment comment, int position);
        void onCommentsClick(Comment comment, int position);
    }

    private Context context;
    private List<Comment> comments;
    private boolean isExternal;
    private String externalUrl;
    private ImageLoader imageLoader;
    private OnCommentActionListener listener;

    public CommentAdapter(Context context, List<Comment> comments, boolean isExternal, String externalUrl, OnCommentActionListener listener) {
        super(context, R.layout.item_comment, comments);
        this.context = context;
        this.comments = comments;
        this.isExternal = isExternal;
        this.externalUrl = externalUrl;
        this.imageLoader = new ImageLoader();
        this.listener = listener;
    }

    static class ViewHolder {
        ImageView imgAvatar;
        TextView tvUsername;
        TextView tvText;
        ImageView mediaComment;
        TextView txtReply;
        ImageButton btnComments;
        ImageButton btnReply;
        TextView txtCommentCount;
    }

    @Override
    public int getCount() {
        return (comments == null || comments.isEmpty()) ? 1 : comments.size();
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return (comments == null || comments.isEmpty()) ? TYPE_EMPTY : TYPE_COMMENT;
    }

    @Override
    public boolean isEnabled(int position) {
        return getItemViewType(position) == TYPE_COMMENT;
    }

    private String resolveCommentImageUrl(Comment comment, String[] cleanTextOut) {
        String rawText = comment.getTextComment() != null ? comment.getTextComment() : "";
        String imageUrl = comment.getImage() != null ? comment.getImage().trim() : "";

        // Fallback opcional para comentarios antigos que ainda tenham tag no texto
        int idx = rawText.indexOf("[IMAGE]");
        if (idx != -1) {
            String afterTag = rawText.substring(idx + "[IMAGE]".length()).trim();
            int spaceIdx = afterTag.indexOf(" ");
            String tagUrl = (spaceIdx != -1) ? afterTag.substring(0, spaceIdx).trim() : afterTag;
            if (imageUrl.isEmpty()) {
                imageUrl = tagUrl;
            }
            rawText = rawText.replace("[IMAGE]" + tagUrl, "").replaceAll("\\s{2,}", " ").trim();
        }

        cleanTextOut[0] = rawText;
        return imageUrl;
    }

    @Override
    public View getView(final int position, View convertView, ViewGroup parent) {
        if (getItemViewType(position) == TYPE_EMPTY) {
            if (convertView == null) {
                convertView = LayoutInflater.from(context).inflate(R.layout.no_comments, parent, false);
            }
            return convertView;
        }

        ViewHolder holder;

        if (convertView == null) {
            LayoutInflater inflater = LayoutInflater.from(context);
            convertView = inflater.inflate(R.layout.item_comment, parent, false);

            holder = new ViewHolder();
            holder.imgAvatar = (ImageView) convertView.findViewById(R.id.imgCommentAvatar);
            holder.tvUsername = (TextView) convertView.findViewById(R.id.commentUsername);
            holder.tvText = (TextView) convertView.findViewById(R.id.textComment);
            holder.mediaComment = (ImageView) convertView.findViewById(R.id.mediaComment);
            holder.txtReply = (TextView) convertView.findViewById(R.id.txtReply);
            holder.btnComments = (ImageButton) convertView.findViewById(R.id.btnComments);
            holder.btnReply = (ImageButton) convertView.findViewById(R.id.btnReply);
            holder.txtCommentCount = (TextView) convertView.findViewById(R.id.txtCommentCount);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        final Comment comment = comments.get(position);

        String user = comment.getUsername();
        String formattedUser;
        if (user != null && user.startsWith("@")) {
            formattedUser = user;
        } else {
            formattedUser = "@" + (user != null ? user : "Anonimo");
        }
        holder.tvUsername.setText(formattedUser);

        String[] cleanText = new String[1];
        String imageUrl = resolveCommentImageUrl(comment, cleanText);
        holder.tvText.setText(cleanText[0]);

        if (holder.mediaComment != null) {
            if (!imageUrl.isEmpty()) {
                holder.mediaComment.setVisibility(View.VISIBLE);
                holder.mediaComment.setImageDrawable(null);
                imageLoader.LoadImageUrl(imageUrl, holder.mediaComment);
            } else {
                holder.mediaComment.setImageDrawable(null);
                holder.mediaComment.setVisibility(View.GONE);
            }
        }

        if (holder.txtCommentCount != null) {
            holder.txtCommentCount.setText(String.valueOf(comment.getReplyCount()));
        }

        if (!isExternal) {
            imageLoader.viewProfilePicture(context, comment.getUsername(), holder.imgAvatar);
        } else {
            String avatarUrl = externalUrl + "/profile-picture?username=" + comment.getUsername();
            imageLoader.LoadImageUrl(avatarUrl, holder.imgAvatar);
        }

        View.OnClickListener replyListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onReplyClick(comment, position);
                }
            }
        };

        if (holder.txtReply != null) {
            holder.txtReply.setOnClickListener(replyListener);
        }
        if (holder.btnReply != null) {
            holder.btnReply.setOnClickListener(replyListener);
        }

        if (holder.btnComments != null) {
            holder.btnComments.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (listener != null) {
                        listener.onCommentsClick(comment, position);
                    }
                }
            });
        }

        return convertView;
    }
}