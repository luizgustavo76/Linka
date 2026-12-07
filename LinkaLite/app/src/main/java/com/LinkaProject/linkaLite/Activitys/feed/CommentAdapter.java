package com.LinkaProject.linkaLite;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

public class CommentAdapter extends ArrayAdapter<Comment> {
    private static final int TYPE_EMPTY = 0;
    private static final int TYPE_COMMENT = 1;
    private static final int MAX_COMMENT_IMAGE_HEIGHT_DP = 260;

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
    private int maxCommentImageHeightPx;

    public CommentAdapter(Context context, List<Comment> comments, boolean isExternal, String externalUrl, OnCommentActionListener listener) {
        super(context, R.layout.item_comment, comments);
        this.context = context;
        this.comments = comments;
        this.isExternal = isExternal;
        this.externalUrl = externalUrl;
        this.imageLoader = new ImageLoader();
        this.listener = listener;
        float density = context.getResources().getDisplayMetrics().density;
        this.maxCommentImageHeightPx = (int) (MAX_COMMENT_IMAGE_HEIGHT_DP * density + 0.5f);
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

    private void resetMediaLayout(ImageView imageView) {
        ViewGroup.LayoutParams params = imageView.getLayoutParams();
        if (params == null) {
            params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
        } else {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        imageView.setLayoutParams(params);
    }

    private void applySteppedScale(final ImageView imageView) {
        imageView.post(new Runnable() {
            @Override
            public void run() {
                Drawable drawable = imageView.getDrawable();
                if (drawable == null || imageView.getVisibility() != View.VISIBLE) {
                    return;
                }

                int imgW = drawable.getIntrinsicWidth();
                int imgH = drawable.getIntrinsicHeight();
                if (imgW <= 0 || imgH <= 0) {
                    return;
                }

                int maxW = imageView.getWidth();
                if (maxW <= 0) {
                    maxW = context.getResources().getDisplayMetrics().widthPixels;
                }
                int maxH = maxCommentImageHeightPx;

                // Escala em degraus inteiros (1, 2, 3, 4, 5...) até caber no limite
                int step = 1;
                while ((imgW / step) > maxW || (imgH / step) > maxH) {
                    step++;
                }

                int targetW = Math.max(1, imgW / step);
                int targetH = Math.max(1, imgH / step);

                ViewGroup.LayoutParams params = imageView.getLayoutParams();
                if (params != null && (params.width != targetW || params.height != targetH)) {
                    params.width = targetW;
                    params.height = targetH;
                    imageView.setLayoutParams(params);
                }
            }
        });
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
            resetMediaLayout(holder.mediaComment);
            if (!imageUrl.isEmpty()) {
                holder.mediaComment.setScaleType(ImageView.ScaleType.FIT_CENTER);
                holder.mediaComment.setAdjustViewBounds(true);
                holder.mediaComment.setVisibility(View.VISIBLE);
                holder.mediaComment.setImageDrawable(null);
                imageLoader.LoadImageUrl(imageUrl, holder.mediaComment);
                applySteppedScale(holder.mediaComment);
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