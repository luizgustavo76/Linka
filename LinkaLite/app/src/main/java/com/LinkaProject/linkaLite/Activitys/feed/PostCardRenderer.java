package com.LinkaProject.linkaLite;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PostCardRenderer {

    private static final String TAG_VIDEO = "LinkaVideo";
    private static final int OVERLAY_TAG = 0x7F0A0101;
    private static final int CYAN_SOFT = Color.parseColor("#7DD3FC");
    private static final int CYAN_SOFT_GLOW = Color.parseColor("#387DD3FC");
    private static final int TRACK_BG = Color.parseColor("#38FFFFFF");
    private static final Pattern VIDEO_UUID_PATTERN = Pattern.compile(
            "/(?:v|videos)/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})"
    );

    public interface CardCallbacks {
        void onOpenComments(JSONObject post);
        void onVotePoll(JSONObject post, JSONObject pollObj, int pollId, int optionId);
        void onStopActiveVideo();
        void onRegisterActiveVideo(ProportionalVideoView videoView, View playButton, View thumbnail);
        Bitmap getCachedAvatar(String usernameKey);
        int getScreenWidth();
    }

    private final Context context;
    private final ImageLoader imageLoader;
    private final CardCallbacks callbacks;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    public PostCardRenderer(Context context, ImageLoader imageLoader, CardCallbacks callbacks) {
        this.context = context;
        this.imageLoader = imageLoader;
        this.callbacks = callbacks;
    }

    private int dp(float value) {
        return Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()
        )));
    }

    public static String formatHandle(String rawUsername) {
        if (rawUsername == null) return "";
        String cleaned = rawUsername.trim();
        if (cleaned.startsWith("@")) {
            cleaned = cleaned.substring(1).trim();
        }
        return cleaned.length() > 0 ? "@" + cleaned : "";
    }

    public static String resolveDisplayName(JSONObject obj, String nameKey, String usernameKey) {
        if (obj == null) return "";
        return formatHandle(obj.optString(usernameKey, ""));
    }

    public void bindAuthorIdentity(JSONObject post, TextView tvName, TextView tvUsername) {
        String handle = formatHandle(post != null ? post.optString("username", "") : "");

        if (tvName != null) {
            tvName.setText(handle);
            tvName.setVisibility(handle.length() > 0 ? View.VISIBLE : View.GONE);
        }
        if (tvUsername != null) {
            tvUsername.setText("");
            tvUsername.setVisibility(View.GONE);
        }
    }

    private Drawable createPlayCircleDrawable() {
        return new Drawable() {
            private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint triPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                circlePaint.setColor(Color.parseColor("#99000000"));
                circlePaint.setStyle(Paint.Style.FILL);

                borderPaint.setColor(Color.parseColor("#4DFFFFFF"));
                borderPaint.setStyle(Paint.Style.STROKE);
                borderPaint.setStrokeWidth(dp(1.5f));

                triPaint.setColor(Color.WHITE);
                triPaint.setStyle(Paint.Style.FILL);
            }

            @Override
            public void draw(Canvas canvas) {
                Rect b = getBounds();
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                float radius = Math.min(b.width(), b.height()) / 2f;

                canvas.drawCircle(cx, cy, radius - dp(1), circlePaint);
                canvas.drawCircle(cx, cy, radius - dp(1), borderPaint);

                float triW = radius * 0.68f;
                float triH = radius * 0.78f;
                float left = cx - (triW * 0.38f);

                Path path = new Path();
                path.moveTo(left, cy - (triH / 2f));
                path.lineTo(left + triW, cy);
                path.lineTo(left, cy + (triH / 2f));
                path.close();
                canvas.drawPath(path, triPaint);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    private Drawable createFullscreenIconDrawable() {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                paint.setColor(CYAN_SOFT);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.8f));
                paint.setStrokeCap(Paint.Cap.SQUARE);
            }

            @Override
            public void draw(Canvas canvas) {
                Rect b = getBounds();
                int pad = dp(4);
                float left = b.left + pad;
                float top = b.top + pad;
                float right = b.right - pad;
                float bottom = b.bottom - pad;
                float arm = Math.min(right - left, bottom - top) * 0.34f;

                canvas.drawLine(left, top + arm, left, top, paint);
                canvas.drawLine(left, top, left + arm, top, paint);

                canvas.drawLine(right - arm, top, right, top, paint);
                canvas.drawLine(right, top, right, top + arm, paint);

                canvas.drawLine(left, bottom - arm, left, bottom, paint);
                canvas.drawLine(left, bottom, left + arm, bottom, paint);

                canvas.drawLine(right - arm, bottom, right, bottom, paint);
                canvas.drawLine(right, bottom - arm, right, bottom, paint);
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    private LayerDrawable createSoftCyanProgressDrawable() {
        int lineHeight = dp(5);

        GradientDrawable bgShape = new GradientDrawable();
        bgShape.setShape(GradientDrawable.RECTANGLE);
        bgShape.setCornerRadius(lineHeight / 2f);
        bgShape.setColor(TRACK_BG);
        bgShape.setSize(-1, lineHeight);

        GradientDrawable secShape = new GradientDrawable();
        secShape.setShape(GradientDrawable.RECTANGLE);
        secShape.setCornerRadius(lineHeight / 2f);
        secShape.setColor(CYAN_SOFT_GLOW);
        secShape.setSize(-1, lineHeight);
        ClipDrawable secClip = new ClipDrawable(secShape, Gravity.LEFT, ClipDrawable.HORIZONTAL);

        GradientDrawable progShape = new GradientDrawable();
        progShape.setShape(GradientDrawable.RECTANGLE);
        progShape.setCornerRadius(lineHeight / 2f);
        progShape.setColor(CYAN_SOFT);
        progShape.setSize(-1, lineHeight);
        ClipDrawable progClip = new ClipDrawable(progShape, Gravity.LEFT, ClipDrawable.HORIZONTAL);

        LayerDrawable layerDrawable = new LayerDrawable(new Drawable[]{bgShape, secClip, progClip});
        layerDrawable.setId(0, android.R.id.background);
        layerDrawable.setId(1, android.R.id.secondaryProgress);
        layerDrawable.setId(2, android.R.id.progress);
        return layerDrawable;
    }

    private Drawable createSoftCyanThumbDrawable() {
        int size = dp(12);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(CYAN_SOFT);
        thumb.setStroke(dp(1.5f), Color.parseColor("#E0F2FE"));
        thumb.setSize(size, size);
        return thumb;
    }

    private void styleSeekBar(SeekBar seekBar) {
        seekBar.setMax(1000);
        seekBar.setProgressDrawable(createSoftCyanProgressDrawable());
        seekBar.setThumb(createSoftCyanThumbDrawable());
        seekBar.setThumbOffset(dp(6));
        seekBar.setMinimumHeight(dp(18));
    }

    private String resolveFallbackVideoThumb(String videoUrl, String providedThumb) {
        if (providedThumb != null) {
            String trimmed = providedThumb.trim();
            String lower = trimmed.toLowerCase();
            if (trimmed.length() > 0
                    && !"null".equals(lower)
                    && !trimmed.equals(videoUrl)
                    && !lower.endsWith(".mp4")
                    && !lower.endsWith(".mov")
                    && !lower.endsWith(".webm")
                    && !lower.endsWith(".mkv")) {
                return trimmed;
            }
        }
        if (videoUrl != null && videoUrl.length() > 0) {
            Matcher m = VIDEO_UUID_PATTERN.matcher(videoUrl);
            if (m.find()) {
                String uuid = m.group(1);
                Uri parsed = Uri.parse(videoUrl);
                String scheme = parsed.getScheme();
                String host = parsed.getEncodedAuthority();
                if (scheme != null && host != null && host.length() > 0) {
                    return scheme + "://" + host + "/videos/" + uuid + "/thumb.jpg";
                }
            }
        }
        return "";
    }

    private String formatDurationMs(int ms) {
        if (ms < 0) ms = 0;
        int totalSec = ms / 1000;
        int min = totalSec / 60;
        int sec = totalSec % 60;
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }

    private LinearLayout getOrCreateDiscreetOverlay(final FrameLayout containerMedia, final ProportionalVideoView videoPost) {
        if (containerMedia == null) return null;
        View existing = containerMedia.findViewWithTag(OVERLAY_TAG);
        if (existing instanceof LinearLayout) {
            LinearLayout existingHud = (LinearLayout) existing;
            if (existingHud.getChildCount() > 2 && existingHud.getChildAt(2) instanceof SeekBar) {
                styleSeekBar((SeekBar) existingHud.getChildAt(2));
            }
            return existingHud;
        }

        LinearLayout hud = new LinearLayout(context);
        hud.setTag(OVERLAY_TAG);
        hud.setOrientation(LinearLayout.HORIZONTAL);
        hud.setGravity(Gravity.CENTER_VERTICAL);
        hud.setPadding(dp(10), dp(6), dp(10), dp(6));
        hud.setVisibility(View.GONE);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#B8111111"));
        bg.setCornerRadius(dp(10));
        hud.setBackgroundDrawable(bg);

        FrameLayout.LayoutParams hudParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        hudParams.setMargins(dp(10), 0, dp(10), dp(10));
        hud.setLayoutParams(hudParams);

        final TextView btnToggle = new TextView(context);
        btnToggle.setText("||");
        btnToggle.setTextColor(Color.WHITE);
        btnToggle.setTextSize(13);
        btnToggle.setTypeface(null, Typeface.BOLD);
        btnToggle.setPadding(dp(6), dp(3), dp(10), dp(3));
        hud.addView(btnToggle);

        final TextView txtCurrent = new TextView(context);
        txtCurrent.setText("00:00");
        txtCurrent.setTextColor(Color.parseColor("#E5E5E5"));
        txtCurrent.setTextSize(11);
        txtCurrent.setPadding(0, 0, dp(6), 0);
        hud.addView(txtCurrent);

        final SeekBar seekBar = new SeekBar(context);
        LinearLayout.LayoutParams sbParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1.0f
        );
        sbParams.setMargins(dp(2), 0, dp(6), 0);
        seekBar.setLayoutParams(sbParams);
        styleSeekBar(seekBar);
        hud.addView(seekBar);

        final TextView txtTotal = new TextView(context);
        txtTotal.setText("00:00");
        txtTotal.setTextColor(Color.parseColor("#B5B5B5"));
        txtTotal.setTextSize(11);
        txtTotal.setPadding(0, 0, dp(6), 0);
        hud.addView(txtTotal);

        final View btnFullscreen = new View(context);
        LinearLayout.LayoutParams fsParams = new LinearLayout.LayoutParams(dp(24), dp(24));
        fsParams.setMargins(dp(4), 0, 0, 0);
        btnFullscreen.setLayoutParams(fsParams);
        btnFullscreen.setBackgroundDrawable(createFullscreenIconDrawable());
        hud.addView(btnFullscreen);

        containerMedia.addView(hud);
        return hud;
    }

    private void hideDiscreetOverlay(FrameLayout containerMedia) {
        if (containerMedia == null) return;
        View existing = containerMedia.findViewWithTag(OVERLAY_TAG);
        if (existing != null) {
            existing.setVisibility(View.GONE);
            Object tag = existing.getTag(R.id.videoPost);
            if (tag instanceof Runnable) {
                uiHandler.removeCallbacks((Runnable) tag);
            }
        }
    }

    public LinearLayout ensureDynamicContainer(View convertView, TextView tvText, String tag, int marginLeft, int marginTop, int marginRight, int marginBottom) {
        View existing = convertView.findViewWithTag(tag);
        if (existing instanceof LinearLayout) {
            return (LinearLayout) existing;
        }
        if (tvText != null && tvText.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) tvText.getParent();
            int idx = parent.indexOfChild(tvText);
            LinearLayout layout = new LinearLayout(context);
            layout.setTag(tag);
            layout.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.setMargins(marginLeft, marginTop, marginRight, marginBottom);
            layout.setLayoutParams(lp);
            layout.setVisibility(View.GONE);
            parent.addView(layout, idx + 1);
            return layout;
        }
        return null;
    }

    public void renderRepostCard(LinearLayout container, final JSONObject post) {
        if (container == null) return;
        container.removeAllViews();

        JSONObject repostObj = post.optJSONObject("repost");
        int repostId = (repostObj != null) ? repostObj.optInt("original_id", -1) : post.optInt("repost_id", -1);
        final String repostUser = (repostObj != null) ? repostObj.optString("username", "") : post.optString("repost_username", "");
        String repostText = (repostObj != null) ? repostObj.optString("text_post", "") : post.optString("repost_text", "");
        String repostDate = (repostObj != null) ? repostObj.optString("relative_datetime", repostObj.optString("datetime", "")) : post.optString("repost_datetime", "");
        String repostAvatar = (repostObj != null) ? repostObj.optString("avatar_url", "") : post.optString("repost_avatar_url", "");
        final String repostMedia = (repostObj != null) ? repostObj.optString("media_url", "") : post.optString("repost_media_url", "");
        String repostWStr = (repostObj != null) ? repostObj.optString("width", "") : post.optString("repost_media_width", "");
        String repostHStr = (repostObj != null) ? repostObj.optString("heigth", repostObj.optString("height", "")) : post.optString("repost_media_height", "");

        if (repostId <= 0 && repostUser.length() == 0 && repostText.length() == 0 && repostMedia.length() == 0) {
            container.setVisibility(View.GONE);
            return;
        }

        container.setVisibility(View.VISIBLE);
        container.setBackgroundResource(R.drawable.bg_card_classic);
        container.setPadding(14, 12, 14, 12);

        container.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                callbacks.onOpenComments(post);
            }
        });

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView avatarView = new ImageView(context);
        LinearLayout.LayoutParams avParams = new LinearLayout.LayoutParams(32, 32);
        avParams.setMargins(0, 0, 10, 0);
        avatarView.setLayoutParams(avParams);
        avatarView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarView.setImageBitmap(callbacks.getCachedAvatar(repostUser.length() > 0 ? repostUser : "user"));
        if (repostAvatar.length() > 0 && !"null".equalsIgnoreCase(repostAvatar)) {
            avatarView.setTag(repostAvatar);
            imageLoader.LoadImageUrl(repostAvatar, avatarView);
        }
        headerRow.addView(avatarView);

        String handle = formatHandle(repostUser);

        LinearLayout identityCol = new LinearLayout(context);
        identityCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        identityCol.setOrientation(LinearLayout.VERTICAL);

        if (handle.length() > 0) {
            TextView tvUser = new TextView(context);
            tvUser.setTextSize(12);
            tvUser.setTypeface(null, Typeface.BOLD);
            tvUser.setTextColor(Color.parseColor("#653EF0"));
            tvUser.setSingleLine(true);
            tvUser.setEllipsize(TextUtils.TruncateAt.END);
            tvUser.setText(handle);
            identityCol.addView(tvUser);
        }
        headerRow.addView(identityCol);

        if (repostDate.length() > 0) {
            TextView tvDt = new TextView(context);
            tvDt.setTextSize(11);
            tvDt.setTextColor(Color.parseColor("#777777"));
            tvDt.setText(repostDate);
            headerRow.addView(tvDt);
        }

        container.addView(headerRow);

        String cleanRepostText = repostText;
        int tagIdx = cleanRepostText.indexOf("[IMAGE]");
        if (tagIdx != -1) {
            cleanRepostText = cleanRepostText.substring(0, tagIdx).trim();
        }
        if (cleanRepostText.length() > 0) {
            TextView tvBody = new TextView(context);
            tvBody.setTextSize(13);
            tvBody.setTextColor(Color.parseColor("#333333"));
            tvBody.setPadding(0, 8, 0, 4);
            TextFormatterHelper.highlightMentions(context, tvBody, cleanRepostText);
            container.addView(tvBody);
        }

        if (repostMedia.length() > 0 && !"null".equalsIgnoreCase(repostMedia)) {
            int parsedW = 0;
            int parsedH = 0;
            try {
                if (repostWStr.length() > 0 && repostHStr.length() > 0 && !"null".equals(repostWStr) && !"null".equals(repostHStr)) {
                    parsedW = Integer.parseInt(repostWStr);
                    parsedH = Integer.parseInt(repostHStr);
                }
            } catch (Exception ignored) {}

            int innerWidth = Math.max(200, callbacks.getScreenWidth() - 60);
            int imgHeight = (parsedW > 0 && parsedH > 0)
                    ? Math.min((innerWidth * parsedH) / parsedW, (int) (innerWidth * 1.15f))
                    : (innerWidth * 9) / 16;

            ImageView mediaView = new ImageView(context);
            LinearLayout.LayoutParams mParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.FILL_PARENT, imgHeight);
            mParams.setMargins(0, 8, 0, 2);
            mediaView.setLayoutParams(mParams);
            mediaView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mediaView.setBackgroundColor(Color.parseColor("#141414"));
            container.addView(mediaView);
            imageLoader.LoadImageUrl(repostMedia, mediaView);

            mediaView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(context, ViewPicture.class);
                    intent.putExtra("type", "Image");
                    intent.putExtra("url", repostMedia);
                    context.startActivity(intent);
                }
            });
        }

        if (repostUser.length() > 0) {
            identityCol.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(context, ViewProfile.class);
                    intent.putExtra("usernameProfile", repostUser);
                    context.startActivity(intent);
                }
            });
        }
    }

    public void renderEmbedCard(LinearLayout container, JSONObject embedObj) {
        if (container == null) return;
        container.removeAllViews();

        if (embedObj == null || embedObj.length() == 0) {
            container.setVisibility(View.GONE);
            return;
        }

        final String targetUrl = embedObj.optString("url", "");
        if (targetUrl.length() == 0) {
            container.setVisibility(View.GONE);
            return;
        }

        String platform = embedObj.optString("platform", "Link");
        String title = embedObj.optString("title", "");
        String description = embedObj.optString("description", "");
        String author = embedObj.optString("author", "");
        String thumbUrl = embedObj.optString("thumbnail", "");

        container.setVisibility(View.VISIBLE);
        container.setBackgroundColor(Color.parseColor("#F7F5F0"));
        container.setPadding(10, 10, 10, 10);

        if (thumbUrl.length() > 0 && !"null".equalsIgnoreCase(thumbUrl)) {
            ImageView thumbView = new ImageView(context);
            LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    (callbacks.getScreenWidth() * 9) / 20
            );
            imgParams.setMargins(0, 0, 0, 8);
            thumbView.setLayoutParams(imgParams);
            thumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbView.setBackgroundColor(Color.parseColor("#1C1917"));
            container.addView(thumbView);
            imageLoader.LoadImageUrl(thumbUrl, thumbView);
        }

        TextView tvMeta = new TextView(context);
        tvMeta.setTextSize(11);
        tvMeta.setTypeface(null, Typeface.BOLD);
        tvMeta.setTextColor(Color.parseColor("#2B5B84"));
        tvMeta.setText(author.length() > 0 ? platform.toUpperCase() + " • " + author : platform.toUpperCase());
        container.addView(tvMeta);

        if (title.length() > 0) {
            TextView tvTitle = new TextView(context);
            tvTitle.setTextSize(13);
            tvTitle.setTypeface(null, Typeface.BOLD);
            tvTitle.setTextColor(Color.parseColor("#1C1917"));
            tvTitle.setMaxLines(2);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            tvTitle.setPadding(0, 2, 0, 2);
            tvTitle.setText(title);
            container.addView(tvTitle);
        }

        if (description.length() > 0) {
            TextView tvDesc = new TextView(context);
            tvDesc.setTextSize(12);
            tvDesc.setTextColor(Color.parseColor("#57534E"));
            tvDesc.setMaxLines(3);
            tvDesc.setEllipsize(TextUtils.TruncateAt.END);
            tvDesc.setText(description);
            container.addView(tvDesc);
        }

        container.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)));
                } catch (Exception e) {
                    Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    public void renderPoll(LinearLayout container, final JSONObject post, final JSONObject pollObj) {
        if (container == null) return;
        container.removeAllViews();

        if (pollObj == null || pollObj.length() == 0) {
            container.setVisibility(View.GONE);
            return;
        }

        JSONArray options = pollObj.optJSONArray("options");
        if (options == null || options.length() == 0) {
            container.setVisibility(View.GONE);
            return;
        }

        container.setVisibility(View.VISIBLE);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setColor(Color.parseColor("#F8FAFC"));
        cardBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
        cardBg.setCornerRadius(dp(8));
        container.setBackgroundDrawable(cardBg);
        container.setPadding(dp(10), dp(10), dp(10), dp(8));

        final int pollId = pollObj.optInt("poll_id", -1);
        final int votedOptionId = pollObj.optInt("user_voted_option_id", -1);
        boolean hasVoted = votedOptionId > 0;

        int totalVotes = 0;
        for (int i = 0; i < options.length(); i++) {
            JSONObject opt = options.optJSONObject(i);
            if (opt != null) totalVotes += opt.optInt("votes", 0);
        }

        for (int i = 0; i < options.length(); i++) {
            JSONObject opt = options.optJSONObject(i);
            if (opt == null) continue;

            final int optionId = opt.optInt("id", -1);
            String optionText = opt.optString("text", "");
            int votes = opt.optInt("votes", 0);
            int percent = (totalVotes > 0) ? Math.round((votes * 100.0f) / totalVotes) : 0;
            boolean isSelectedOption = (optionId == votedOptionId);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            rowParams.setMargins(0, 0, 0, dp(6));
            row.setLayoutParams(rowParams);

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setShape(GradientDrawable.RECTANGLE);
            rowBg.setCornerRadius(dp(6));
            if (isSelectedOption) {
                rowBg.setColor(Color.parseColor("#E0F2FE"));
                rowBg.setStroke(dp(1), Color.parseColor("#7DD3FC"));
            } else {
                rowBg.setColor(Color.parseColor("#FFFFFF"));
                rowBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
            }
            row.setBackgroundDrawable(rowBg);

            View radioDot = new View(context);
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(16), dp(16));
            dotParams.setMargins(0, 0, dp(10), 0);
            radioDot.setLayoutParams(dotParams);
            radioDot.setBackgroundResource(isSelectedOption ? R.drawable.circle_selected : R.drawable.circle_normal);
            row.addView(radioDot);

            TextView txtOpt = new TextView(context);
            txtOpt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
            txtOpt.setTextSize(13);
            if (isSelectedOption) {
                txtOpt.setTextColor(Color.parseColor("#0F172A"));
                txtOpt.setTypeface(null, Typeface.BOLD);
                txtOpt.setText("✓ " + optionText);
            } else {
                txtOpt.setTextColor(Color.parseColor("#1E293B"));
                txtOpt.setText(optionText);
            }
            row.addView(txtOpt);

            if (hasVoted || totalVotes > 0) {
                TextView txtPct = new TextView(context);
                txtPct.setTextSize(12);
                txtPct.setTypeface(null, isSelectedOption ? Typeface.BOLD : Typeface.NORMAL);
                txtPct.setTextColor(Color.parseColor(isSelectedOption ? "#0284C7" : "#64748B"));
                txtPct.setText(percent + "% (" + votes + ")");
                row.addView(txtPct);
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (pollId != -1 && optionId != -1) {
                        callbacks.onVotePoll(post, pollObj, pollId, optionId);
                    }
                }
            });

            container.addView(row);
        }

        TextView txtFooter = new TextView(context);
        txtFooter.setTextSize(11);
        txtFooter.setTextColor(Color.parseColor("#64748B"));
        txtFooter.setPadding(dp(2), dp(2), dp(2), 0);
        txtFooter.setText(totalVotes == 1 ? "1 vote" : totalVotes + " votes");
        container.addView(txtFooter);
    }

    public void openMediaFullscreen(String mediaUrl, boolean isVideo) {
        if (mediaUrl == null || mediaUrl.trim().length() == 0) return;
        Intent intent = new Intent(context, ViewPicture.class);
        intent.putExtra("type", isVideo ? "Video" : "Image");
        intent.putExtra("url", mediaUrl);
        context.startActivity(intent);
    }

    public void renderMediaItem(
            final FrameLayout containerMedia,
            final GifImageView imgPost,
            final ProportionalVideoView videoPost,
            final TextView btnPlayVideo,
            final TextView txtMediaCount,
            final Button btnPrevImage,
            final Button btnNextImage,
            final ArrayList<JSONObject> mediaItems,
            final int index
    ) {
        hideDiscreetOverlay(containerMedia);

        if (videoPost != null) {
            try {
                if (videoPost.isPlaying()) {
                    videoPost.stopPlayback();
                }
            } catch (Exception ignored) {}
            videoPost.setOnPreparedListener(null);
            videoPost.setOnErrorListener(null);
            videoPost.setOnCompletionListener(null);
        }

        JSONObject mediaObj = mediaItems.get(index);
        final String rawUrl = mediaObj.optString("media_url", mediaObj.optString("url", ""));
        String mediaType = mediaObj.optString("media_type", "").toLowerCase();
        String rawThumb = mediaObj.optString("thumbnail_url", mediaObj.optString("thumbnail", ""));
        String width = mediaObj.optString("width", "");
        String height = mediaObj.optString("height", mediaObj.optString("heigth", ""));

        imgPost.setTag(R.id.imgPost, index);

        int parsedW = 0;
        int parsedH = 0;
        try {
            if (width.length() > 0 && height.length() > 0 && !width.equals("null") && !height.equals("null")) {
                parsedW = Integer.parseInt(width);
                parsedH = Integer.parseInt(height);
            }
        } catch (Exception ignored) {}

        int targetWidth = (containerMedia != null && containerMedia.getWidth() > 0)
                ? containerMedia.getWidth()
                : callbacks.getScreenWidth();

        int resolvedHeight = (parsedW > 0 && parsedH > 0)
                ? (int) ((long) targetWidth * parsedH / parsedW)
                : (targetWidth * 9) / 16;

        applyDimensions(containerMedia, imgPost, videoPost, resolvedHeight, parsedW > 0 && parsedH > 0);

        String lowerUrl = rawUrl.toLowerCase();
        boolean isVideo = "video".equalsIgnoreCase(mediaType)
                || lowerUrl.endsWith(".mp4")
                || lowerUrl.endsWith(".mov")
                || lowerUrl.endsWith(".webm")
                || lowerUrl.endsWith(".mkv")
                || lowerUrl.contains("/v/")
                || lowerUrl.contains("video.twimg.com");

        final int initialVideoW = parsedW;
        final int initialVideoH = parsedH;

        if (isVideo) {
            if (btnPlayVideo != null) {
                btnPlayVideo.setText("");
                btnPlayVideo.setPadding(0, 0, 0, 0);
                btnPlayVideo.setBackgroundDrawable(createPlayCircleDrawable());
                btnPlayVideo.setVisibility(View.VISIBLE);
                btnPlayVideo.bringToFront();
            }
            if (videoPost != null) {
                videoPost.setVisibility(View.GONE);
                videoPost.setMediaController(null);
            }
            imgPost.setVisibility(View.VISIBLE);

            String thumbUrl = resolveFallbackVideoThumb(rawUrl, rawThumb);
            if (thumbUrl.length() > 0) {
                imgPost.setScaleType(ImageView.ScaleType.CENTER_CROP);
                imgPost.setTag(thumbUrl);
                imageLoader.LoadImageUrl(thumbUrl, imgPost);
            } else {
                imgPost.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                imgPost.setTag(null);
                imgPost.setImageDrawable(null);
            }

            if (btnPlayVideo != null) {
                btnPlayVideo.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final String playableUrl = VideoQualityResolver.applyQualityToVideoUrl(context, rawUrl);
                        if (playableUrl == null || playableUrl.trim().length() == 0) {
                            Log.e(TAG_VIDEO, "URL do video veio vazia ou nula!");
                            Toast.makeText(context, "URL de vídeo inválida", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        android.content.SharedPreferences prefs =
                                context.getSharedPreferences("linka_prefs", android.content.Context.MODE_PRIVATE);
                        boolean useExternalPlayer = prefs.getBoolean("external_player_default", false);

                        if (useExternalPlayer) {
                            hideDiscreetOverlay(containerMedia);
                            callbacks.onStopActiveVideo();
                            openVideoInExternalPlayer(playableUrl);
                            return;
                        }

                        callbacks.onStopActiveVideo();

                        imgPost.setVisibility(View.GONE);
                        btnPlayVideo.setVisibility(View.GONE);
                        videoPost.setVisibility(View.VISIBLE);
                        videoPost.setMediaController(null);

                        int w = initialVideoW > 0 ? initialVideoW : 16;
                        int h = initialVideoH > 0 ? initialVideoH : 9;
                        videoPost.setVideoSize(w, h);
                        if (initialVideoW > 0 && initialVideoH > 0) {
                            int exactH = (int) ((long) callbacks.getScreenWidth() * initialVideoH / initialVideoW);
                            applyDimensions(containerMedia, imgPost, videoPost, exactH, true);
                        }

                        Log.d(TAG_VIDEO, "Tentando reproduzir URL: " + playableUrl + " (rawUrl=" + rawUrl + ") | Dimensoes iniciais: " + w + "x" + h);

                        final LinearLayout hud = getOrCreateDiscreetOverlay(containerMedia, videoPost);
                        if (hud != null) {
                            hud.setVisibility(View.GONE);
                            hud.bringToFront();
                        }

                        final TextView btnToggle = (hud != null && hud.getChildCount() > 0) ? (TextView) hud.getChildAt(0) : null;
                        final TextView txtCurrent = (hud != null && hud.getChildCount() > 1) ? (TextView) hud.getChildAt(1) : null;
                        final SeekBar seekBar = (hud != null && hud.getChildCount() > 2) ? (SeekBar) hud.getChildAt(2) : null;
                        final TextView txtTotal = (hud != null && hud.getChildCount() > 3) ? (TextView) hud.getChildAt(3) : null;
                        final View btnFullscreen = (hud != null && hud.getChildCount() > 4) ? hud.getChildAt(4) : null;

                        final boolean[] isSeeking = new boolean[]{false};
                        final Runnable autoHideRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (hud != null && !isSeeking[0]) {
                                    hud.setVisibility(View.GONE);
                                }
                            }
                        };
                        if (hud != null) {
                            hud.setTag(R.id.videoPost, autoHideRunnable);
                        }

                        final Runnable progressRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (videoPost != null && videoPost.getVisibility() == View.VISIBLE) {
                                    try {
                                        int dur = videoPost.getDuration();
                                        int pos = videoPost.getCurrentPosition();
                                        if (dur > 0 && !isSeeking[0] && seekBar != null) {
                                            seekBar.setProgress((int) ((pos * 1000L) / dur));
                                        }
                                        if (txtCurrent != null) {
                                            txtCurrent.setText(formatDurationMs(pos));
                                        }
                                    } catch (Exception ignored) {}
                                    uiHandler.postDelayed(this, 250);
                                }
                            }
                        };

                        if (btnFullscreen != null) {
                            btnFullscreen.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View fv) {
                                    uiHandler.removeCallbacks(progressRunnable);
                                    uiHandler.removeCallbacks(autoHideRunnable);
                                    hideDiscreetOverlay(containerMedia);
                                    callbacks.onStopActiveVideo();
                                    openMediaFullscreen(playableUrl, true);
                                }
                            });
                        }

                        if (btnToggle != null) {
                            btnToggle.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View tv) {
                                    if (videoPost.isPlaying()) {
                                        videoPost.pause();
                                        btnToggle.setText("▶");
                                    } else {
                                        videoPost.start();
                                        btnToggle.setText("||");
                                    }
                                    if (hud != null) {
                                        uiHandler.removeCallbacks(autoHideRunnable);
                                        uiHandler.postDelayed(autoHideRunnable, 2600);
                                    }
                                }
                            });
                        }

                        if (seekBar != null) {
                            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                                @Override
                                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                                    if (fromUser) {
                                        int dur = videoPost.getDuration();
                                        if (dur > 0 && txtCurrent != null) {
                                            int targetPos = (int) ((dur * (long) progress) / 1000L);
                                            txtCurrent.setText(formatDurationMs(targetPos));
                                        }
                                    }
                                }

                                @Override
                                public void onStartTrackingTouch(SeekBar sb) {
                                    isSeeking[0] = true;
                                    if (hud != null) uiHandler.removeCallbacks(autoHideRunnable);
                                    ViewParent p = videoPost.getParent();
                                    if (p != null) p.requestDisallowInterceptTouchEvent(true);
                                }

                                @Override
                                public void onStopTrackingTouch(SeekBar sb) {
                                    int dur = videoPost.getDuration();
                                    if (dur > 0) {
                                        int targetPos = (int) ((dur * (long) sb.getProgress()) / 1000L);
                                        videoPost.seekTo(targetPos);
                                    }
                                    isSeeking[0] = false;
                                    if (hud != null) {
                                        uiHandler.removeCallbacks(autoHideRunnable);
                                        uiHandler.postDelayed(autoHideRunnable, 2600);
                                    }
                                }
                            });
                        }

                        final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
                        videoPost.setOnTouchListener(new View.OnTouchListener() {
                            private float downX = 0f;
                            private float downY = 0f;
                            private boolean moved = false;

                            @Override
                            public boolean onTouch(View v, MotionEvent event) {
                                switch (event.getAction()) {
                                    case MotionEvent.ACTION_DOWN:
                                        downX = event.getX();
                                        downY = event.getY();
                                        moved = false;
                                        return true;
                                    case MotionEvent.ACTION_MOVE:
                                        if (Math.abs(event.getX() - downX) > touchSlop
                                                || Math.abs(event.getY() - downY) > touchSlop) {
                                            moved = true;
                                            return false;
                                        }
                                        return true;
                                    case MotionEvent.ACTION_UP:
                                        if (!moved && hud != null) {
                                            if (hud.getVisibility() == View.VISIBLE) {
                                                hud.setVisibility(View.GONE);
                                                uiHandler.removeCallbacks(autoHideRunnable);
                                            } else {
                                                if (btnToggle != null) {
                                                    btnToggle.setText(videoPost.isPlaying() ? "||" : "▶");
                                                }
                                                styleSeekBar(seekBar);
                                                hud.setVisibility(View.VISIBLE);
                                                hud.bringToFront();
                                                uiHandler.removeCallbacks(autoHideRunnable);
                                                uiHandler.postDelayed(autoHideRunnable, 2600);
                                            }
                                        }
                                        return true;
                                    case MotionEvent.ACTION_CANCEL:
                                        moved = true;
                                        return false;
                                }
                                return false;
                            }
                        });

                        videoPost.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                            @Override
                            public void onPrepared(MediaPlayer mp) {
                                int realW = mp.getVideoWidth();
                                int realH = mp.getVideoHeight();
                                Log.d(TAG_VIDEO, "onPrepared OK -> realW=" + realW + " realH=" + realH + " dur=" + mp.getDuration());
                                if (realW > 0 && realH > 0) {
                                    videoPost.setVideoSize(realW, realH);
                                }
                                if (txtTotal != null) {
                                    txtTotal.setText(formatDurationMs(mp.getDuration()));
                                }
                                if (btnToggle != null) {
                                    btnToggle.setText("||");
                                }

                                mp.start();

                                if (realW > 0 && realH > 0) {
                                    final int exactH = (int) ((long) callbacks.getScreenWidth() * realH / realW);
                                    uiHandler.postDelayed(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (videoPost != null && videoPost.getVisibility() == View.VISIBLE) {
                                                applyDimensions(containerMedia, imgPost, videoPost, exactH, true);
                                                if (hud != null) hud.bringToFront();
                                            }
                                        }
                                    }, 150);
                                }

                                uiHandler.removeCallbacks(progressRunnable);
                                uiHandler.post(progressRunnable);
                            }
                        });

                        videoPost.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                            @Override
                            public void onCompletion(MediaPlayer mp) {
                                try {
                                    mp.seekTo(0);
                                    mp.start();
                                } catch (Exception e) {
                                    Log.e(TAG_VIDEO, "Erro no loop manual onCompletion", e);
                                }
                            }
                        });

                        videoPost.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                            @Override
                            public boolean onError(MediaPlayer mp, int what, int extra) {
                                String whatDesc = (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) ? "SERVER_DIED" : "UNKNOWN(" + what + ")";
                                String extraDesc;
                                switch (extra) {
                                    case -1004: extraDesc = "MEDIA_ERROR_IO (Rede/SSL/HTTP)"; break;
                                    case -1007: extraDesc = "MEDIA_ERROR_MALFORMED (Container/Moov invalido)"; break;
                                    case -1010: extraDesc = "MEDIA_ERROR_UNSUPPORTED (Codec/Resolucao/Perfil H264)"; break;
                                    case -110:  extraDesc = "MEDIA_ERROR_TIMED_OUT"; break;
                                    default:    extraDesc = "EXTRA(" + extra + ")"; break;
                                }
                                Log.e(TAG_VIDEO, "FALHA NO VIDEO | what=" + whatDesc + " | extra=" + extraDesc + " | url=" + playableUrl);

                                uiHandler.removeCallbacks(progressRunnable);
                                hideDiscreetOverlay(containerMedia);
                                callbacks.onStopActiveVideo();
                                Toast.makeText(context, "Erro vídeo (" + what + "/" + extra + "): " + extraDesc, Toast.LENGTH_LONG).show();
                                return true;
                            }
                        });

                        videoPost.setVideoURI(Uri.parse(playableUrl));
                        videoPost.requestFocus();

                        callbacks.onRegisterActiveVideo(videoPost, btnPlayVideo, imgPost);
                    }
                });
            }
        } else {
            if (btnPlayVideo != null) btnPlayVideo.setVisibility(View.GONE);
            if (videoPost != null) videoPost.setVisibility(View.GONE);
            imgPost.setVisibility(View.VISIBLE);

            imgPost.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openMediaFullscreen(rawUrl, false);
                }
            });

            imgPost.setTag(rawUrl);
            imageLoader.LoadImageUrl(rawUrl, imgPost);
        }

        updateCarouselControls(index, mediaItems.size(), txtMediaCount, btnPrevImage, btnNextImage);
    }

    private void applyDimensions(FrameLayout containerMedia, GifImageView imgPost, ProportionalVideoView videoPost, int heightPx, boolean fitXy) {
        if (containerMedia != null && containerMedia.getLayoutParams() != null) {
            ViewGroup.LayoutParams cp = containerMedia.getLayoutParams();
            cp.width = ViewGroup.LayoutParams.FILL_PARENT;
            cp.height = heightPx;
            containerMedia.setLayoutParams(cp);
        }
        if (imgPost != null && imgPost.getLayoutParams() != null) {
            ViewGroup.LayoutParams ip = imgPost.getLayoutParams();
            ip.width = ViewGroup.LayoutParams.FILL_PARENT;
            ip.height = heightPx;
            imgPost.setLayoutParams(ip);
            imgPost.setScaleType(fitXy ? ImageView.ScaleType.FIT_XY : ImageView.ScaleType.FIT_CENTER);
        }
        if (videoPost != null && videoPost.getLayoutParams() != null) {
            ViewGroup.LayoutParams vp = videoPost.getLayoutParams();
            vp.width = ViewGroup.LayoutParams.FILL_PARENT;
            vp.height = heightPx;
            videoPost.setLayoutParams(vp);
        }
    }
    public void openVideoInExternalPlayer(String videoUrl) {
        if (videoUrl == null || videoUrl.trim().length() == 0) {
            Toast.makeText(context, "invalid url", Toast.LENGTH_SHORT).show();
            return;
        }

        String resolvedUrl = VideoQualityResolver.applyQualityToVideoUrl(context, videoUrl);
        Uri uri = Uri.parse(resolvedUrl);

        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "video/*");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        // Em Android mais novo, ajuda a garantir permissão de leitura se algum provider for usado
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        try {
            Intent chooser = Intent.createChooser(intent, "Open video with");
            if (!(context instanceof android.app.Activity)) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(chooser);
        } catch (Exception e) {
            Toast.makeText(context, "You dont have external players", Toast.LENGTH_SHORT).show();
        }
    }
    private void updateCarouselControls(int index, int total, TextView txtCount, Button btnPrev, Button btnNext) {
        if (total > 1) {
            if (txtCount != null) {
                txtCount.setText((index + 1) + "/" + total);
                txtCount.setVisibility(View.VISIBLE);
            }
            if (btnPrev != null) btnPrev.setVisibility(index > 0 ? View.VISIBLE : View.GONE);
            if (btnNext != null) btnNext.setVisibility(index < total - 1 ? View.VISIBLE : View.GONE);
        } else {
            if (txtCount != null) txtCount.setVisibility(View.GONE);
            if (btnPrev != null) btnPrev.setVisibility(View.GONE);
            if (btnNext != null) btnNext.setVisibility(index < total - 1 ? View.VISIBLE : View.GONE);
        }
    }
}
