package com.LinkaProject.linkaLite;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class profile extends BaseActivity {

    private static final int REQUEST_NEW_POST = 1001;
    private static final int MAX_AVATAR_CACHE_ENTRIES = 30;

    private static final Map<String, Bitmap> nativeAvatarCache = Collections.synchronizedMap(
            new LinkedHashMap<String, Bitmap>(MAX_AVATAR_CACHE_ENTRIES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    return size() > MAX_AVATAR_CACHE_ENTRIES;
                }
            }
    );

    private static Bitmap getCachedAvatar(String usernameKey) {
        if (usernameKey == null) return null;
        Bitmap bmp = nativeAvatarCache.get(usernameKey);
        if (bmp != null && !bmp.isRecycled()) return bmp;
        Bitmap generated = AvatarGenerator.generateAvatar(usernameKey, 128);
        if (generated != null) nativeAvatarCache.put(usernameKey, generated);
        return generated;
    }

    private ProportionalVideoView currentPlayingVideo = null;
    private View currentPlayButton = null;
    private View currentThumbnail = null;

    private void stopActiveVideo() {
        if (currentPlayingVideo != null) {
            try { currentPlayingVideo.stopPlayback(); } catch (Exception ignored) {}
            currentPlayingVideo.setVisibility(View.GONE);
            currentPlayingVideo = null;
        }
        if (currentPlayButton != null) {
            currentPlayButton.setVisibility(View.VISIBLE);
            currentPlayButton = null;
        }
        if (currentThumbnail != null) {
            currentThumbnail.setVisibility(View.VISIBLE);
            currentThumbnail = null;
        }
    }

    private ImageView imgProfilePicture;
    private View headerColor;
    private String url = "";
    private String biography = "";
    private String bannerColor = "#1E242B";
    private String profileAvatarUrl = "";
    private int followersCount = 0;
    private int followingCount = 0;
    private JSONArray followersArray = new JSONArray();
    private JSONArray followingArray = new JSONArray();
    private TextView txtUsername;
    private TextView txtBio;
    private TextView txtFollowersCount;
    private TextView txtFollowingCount;
    private LinearLayout postsContainer;
    private Button btnEdit;
    private Button btnExit;
    private String usernameProfile = "";
    private boolean isFirstResume = true;
    private int screenWidth;

    private ImageLoader imageLoader;
    private PostCardRenderer cardRenderer;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_my_profile(this));

        Display display = getWindowManager().getDefaultDisplay();
        screenWidth = display.getWidth();

        imageLoader = new ImageLoader();
        cardRenderer = new PostCardRenderer(this, imageLoader, new PostCardRenderer.CardCallbacks() {
            @Override
            public void onOpenComments(JSONObject post) {
                openPostComments(post);
            }

            @Override
            public void onVotePoll(JSONObject post, JSONObject pollObj, int pollId, int optionId) {
                try {
                    JSONObject payload = new JSONObject();
                    payload.put("username", usernameProfile);
                    payload.put("poll_id", pollId);
                    payload.put("option_id", optionId);
                    request.requestHTTP(url + "/vote-poll", "post", payload, profile.this);
                    loadPosts(usernameProfile);
                } catch (Exception e) {
                    Toast.makeText(profile.this, "Erro ao votar na enquete", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onStopActiveVideo() {
                stopActiveVideo();
            }

            @Override
            public void onRegisterActiveVideo(ProportionalVideoView videoView, View playButton, View thumbnail) {
                currentPlayingVideo = videoView;
                currentPlayButton = playButton;
                currentThumbnail = thumbnail;
            }

            @Override
            public Bitmap getCachedAvatar(String usernameKey) {
                return profile.getCachedAvatar(usernameKey);
            }

            @Override
            public int getScreenWidth() {
                return screenWidth;
            }
        });

        TextView backButton = (TextView) findViewById(R.id.backButton);
        if (backButton != null) {
            backButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }

        try {
            config cfg = new config();
            JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(profile.this, "config.cfg"));
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            usernameProfile = fastLogin.getString("username").toString();
            url = server.optString("url", "");
        } catch (JSONException e) {
            e.printStackTrace();
        }

        headerColor = findViewById(R.id.headerColor);
        imgProfilePicture = (ImageView) findViewById(R.id.imgProfilePicture);
        txtUsername = (TextView) findViewById(R.id.txtUsername);
        txtBio = (TextView) findViewById(R.id.txtBio);
        txtFollowersCount = (TextView) findViewById(R.id.txtFollowersCount);
        txtFollowingCount = (TextView) findViewById(R.id.txtFollowingCount);
        postsContainer = (LinearLayout) findViewById(R.id.postsContainer);
        btnExit = (Button) findViewById(R.id.btnExit);
        btnEdit = (Button) findViewById(R.id.btnEdit);
        final TextView btnReadMore = (TextView) findViewById(R.id.btnReadMore);

        fetchAndBindProfileData(btnReadMore);

        txtFollowersCount.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUsersDialog("Followers", followersArray);
            }
        });

        txtFollowingCount.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUsersDialog("Following", followingArray);
            }
        });

        if (btnReadMore != null) {
            btnReadMore.setOnClickListener(new View.OnClickListener() {
                boolean isExpanded = false;
                @Override
                public void onClick(View v) {
                    if (isExpanded) {
                        txtBio.setMaxLines(2);
                        btnReadMore.setText("Read More...");
                        isExpanded = false;
                    } else {
                        txtBio.setMaxLines(Integer.MAX_VALUE);
                        btnReadMore.setText("Show Less");
                        isExpanded = true;
                    }
                }
            });
        }

        btnExit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopActiveVideo();
                config cfg = new config();
                cfg.updateCfg(profile.this, "config.cfg", "FAST_LOGIN", "username", "");
                cfg.updateCfg(profile.this, "config.cfg", "FAST_LOGIN", "password", "");
                Intent intent = new Intent(profile.this, LoginActivity.class);
                startActivity(intent);
            }
        });

        imgProfilePicture.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopActiveVideo();
                Intent intent = new Intent(profile.this, ViewPicture.class);
                intent.putExtra("type", "profile picture");
                intent.putExtra("username", usernameProfile);
                startActivity(intent);
            }
        });

        btnEdit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopActiveVideo();
                Intent intent = new Intent(profile.this, EditAccount.class);
                intent.putExtra("biography", biography);
                intent.putExtra("banner_color", bannerColor);
                startActivity(intent);
            }
        });

        loadPosts(usernameProfile);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopActiveVideo();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFirstResume) {
            isFirstResume = false;
            return;
        }
        TextView btnReadMore = (TextView) findViewById(R.id.btnReadMore);
        fetchAndBindProfileData(btnReadMore);
        loadPosts(usernameProfile);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_NEW_POST && resultCode == RESULT_OK) {
            loadPosts(usernameProfile);
        }
    }

    private void openPostComments(JSONObject post) {
        if (post == null) return;
        stopActiveVideo();
        String postUsername = post.optString("username", usernameProfile);
        String textPost = post.optString("text_post", post.optString("text", ""));
        String datetime = post.optString("datetime", post.optString("date", ""));
        String commentsCount = post.optString("comments_count", post.optString("comment_count", post.optString("comments", "0")));
        int id = post.optInt("id", post.optInt("post_id", -1));

        Intent intent = new Intent(profile.this, comments_activity.class);
        intent.putExtra("isExternal", false);
        intent.putExtra("post_author", postUsername);
        intent.putExtra("post_date", datetime);
        intent.putExtra("post_text", textPost);
        intent.putExtra("post_community", "");
        intent.putExtra("avatar_url", post.optString("avatar_url", profileAvatarUrl));
        JSONArray mediaArr = post.optJSONArray("media_list");
        intent.putExtra("media_list", mediaArr != null ? mediaArr.toString() : "[]");
        intent.putExtra("comment_count", commentsCount);
        intent.putExtra("isGuest", false);
        intent.putExtra("post_id", String.valueOf(id));
        startActivity(intent);
    }

    private void fetchAndBindProfileData(final TextView btnReadMore) {
        txtUsername.setText(usernameProfile);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject jsonProfile = new JSONObject();
                    String raw = request.requestHTTP(url + "/view_profile/" + usernameProfile, "get", jsonProfile, profile.this);
                    if (raw != null && raw.trim().length() > 0) {
                        JSONObject response = new JSONObject(raw);
                        biography = response.optString("bio", "");
                        bannerColor = response.optString("profile_banner_color", "#1E242B");
                        profileAvatarUrl = response.optString("avatar_url", response.optString("profile_picture", ""));
                        followersCount = response.optInt("followers_count", 0);
                        followingCount = response.optInt("following_count", 0);
                        if (response.has("followers")) {
                            followersArray = response.getJSONArray("followers");
                        }
                        if (response.has("following")) {
                            followingArray = response.getJSONArray("following");
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        txtUsername.setText(usernameProfile);
                        txtBio.setText(biography);
                        txtFollowersCount.setText(followersCount + " Followers");
                        txtFollowingCount.setText(followingCount + " Following");

                        applyBannerColor(bannerColor);

                        if (btnReadMore != null) {
                            txtBio.post(new Runnable() {
                                @Override
                                public void run() {
                                    int lineCount = txtBio.getLineCount();
                                    if (lineCount >= 5) {
                                        btnReadMore.setVisibility(View.VISIBLE);
                                    } else {
                                        btnReadMore.setVisibility(View.GONE);
                                    }
                                }
                            });
                        }

                        imageLoader.viewProfilePicture(profile.this, usernameProfile, imgProfilePicture);

                        imgProfilePicture.post(new Runnable() {
                            @Override
                            public void run() {
                                Drawable drawable = imgProfilePicture.getDrawable();
                                if (drawable instanceof BitmapDrawable) {
                                    Bitmap originalBitmap = ((BitmapDrawable) drawable).getBitmap();
                                    Bitmap circularBitmap = getCircularBitmap(originalBitmap);
                                    if (circularBitmap != null) {
                                        imgProfilePicture.setImageBitmap(circularBitmap);
                                    }
                                }
                            }
                        });
                    }
                });
            }
        }).start();
    }

    private void applyBannerColor(String rawColor) {
        if (headerColor == null) return;
        String safeHex = "#1E242B";
        if (rawColor != null) {
            String trimmed = rawColor.trim();
            if (!trimmed.startsWith("#")) {
                trimmed = "#" + trimmed;
            }
            if (trimmed.matches("^#[0-9A-Fa-f]{6}$")) {
                safeHex = trimmed.toUpperCase();
            }
        }
        bannerColor = safeHex;
        try {
            headerColor.setBackgroundColor(Color.parseColor(safeHex));
        } catch (Exception e) {
            bannerColor = "#1E242B";
            headerColor.setBackgroundColor(Color.parseColor("#1E242B"));
        }
    }

    private void showUsersDialog(String title, JSONArray list) {
        String[] items = new String[list.length()];
        if (list.length() == 0) {
            items = new String[]{"No users yet"};
        } else {
            for (int i = 0; i < list.length(); i++) {
                items[i] = list.optString(i, "");
            }
        }
        new AlertDialog.Builder(profile.this)
                .setTitle(title)
                .setItems(items, null)
                .setPositiveButton("Close", null)
                .show();
    }

    public static Bitmap getCircularBitmap(Bitmap bitmap) {
        if (bitmap == null) return null;

        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int size = Math.min(width, height);

        Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(output);

        final android.graphics.Paint paint = new android.graphics.Paint();
        final android.graphics.Rect rect = new android.graphics.Rect((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2);
        final android.graphics.Rect targetRect = new android.graphics.Rect(0, 0, size, size);
        final android.graphics.RectF rectF = new android.graphics.RectF(targetRect);

        paint.setAntiAlias(true);
        canvas.drawARGB(0, 0, 0, 0);
        paint.setColor(0xFF424242);
        canvas.drawOval(rectF, paint);

        paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(bitmap, rect, targetRect, paint);

        return output;
    }

    private boolean isVideoUrl(String u) {
        if (u == null) return false;
        String lower = u.trim().toLowerCase();
        return lower.endsWith(".mp4")
                || lower.endsWith(".mov")
                || lower.endsWith(".webm")
                || lower.endsWith(".mkv")
                || lower.contains("/v/")
                || lower.contains("/videos/");
    }

    private ArrayList<JSONObject> extractMediaItems(JSONObject post, String rawText) throws JSONException {
        ArrayList<JSONObject> mediaItems = new ArrayList<JSONObject>();
        JSONArray mediaList = post.optJSONArray("media_list");
        if (mediaList == null) mediaList = post.optJSONArray("media_attachments");

        if (mediaList != null && mediaList.length() > 0) {
            for (int i = 0; i < mediaList.length(); i++) {
                JSONObject item = mediaList.getJSONObject(i);
                String itemUrl = item.optString("media_url", item.optString("url", ""));
                if (itemUrl.length() > 0 && !"null".equalsIgnoreCase(itemUrl)) {
                    if (!item.has("media_type") || item.optString("media_type", "").length() == 0) {
                        item.put("media_type", isVideoUrl(itemUrl) ? "video" : "image");
                    }
                    mediaItems.add(item);
                }
            }
        }

        // Checa campos diretos de vídeo caso media_list venha vazio
        if (mediaItems.size() == 0) {
            String directVideo = post.optString("video_url", post.optString("video", ""));
            if (directVideo.length() > 0 && !"null".equalsIgnoreCase(directVideo)) {
                JSONObject vObj = new JSONObject();
                vObj.put("media_url", directVideo);
                vObj.put("media_type", "video");
                vObj.put("thumbnail_url", post.optString("thumbnail_url", post.optString("thumbnail", "")));
                vObj.put("width", post.optString("width", ""));
                vObj.put("height", post.optString("height", post.optString("heigth", "")));
                mediaItems.add(vObj);
            }
        }

        // Checa objeto "media" ou string "media"
        if (mediaItems.size() == 0) {
            JSONObject singleMedia = post.optJSONObject("media");
            if (singleMedia != null) {
                String mUrl = singleMedia.optString("media_url", singleMedia.optString("url", ""));
                if (mUrl.length() > 0 && !"null".equalsIgnoreCase(mUrl)) {
                    if (!singleMedia.has("media_type") || singleMedia.optString("media_type", "").length() == 0) {
                        singleMedia.put("media_type", isVideoUrl(mUrl) ? "video" : "image");
                    }
                    mediaItems.add(singleMedia);
                }
            } else {
                String stringMedia = post.optString("media", "");
                if (stringMedia.length() > 0 && !"null".equalsIgnoreCase(stringMedia) && stringMedia.startsWith("http")) {
                    JSONObject fallbackObj = new JSONObject();
                    fallbackObj.put("media_url", stringMedia);
                    String declaredType = post.optString("media_type", "");
                    fallbackObj.put("media_type", declaredType.length() > 0 ? declaredType : (isVideoUrl(stringMedia) ? "video" : "image"));
                    fallbackObj.put("thumbnail_url", post.optString("thumbnail_url", post.optString("thumbnail", "")));
                    fallbackObj.put("width", post.optString("width", ""));
                    fallbackObj.put("heigth", post.optString("heigth", ""));
                    mediaItems.add(fallbackObj);
                }
            }
        }

        // Fallback por tags no texto: [VIDEO]url ou [IMAGE]url
        if (mediaItems.size() == 0 && rawText != null) {
            Matcher vidMatcher = Pattern.compile("\\[VIDEO\\]\\s*(\\S+)", Pattern.CASE_INSENSITIVE).matcher(rawText);
            while (vidMatcher.find()) {
                String foundUrl = vidMatcher.group(1).trim();
                if (foundUrl.length() > 0) {
                    JSONObject obj = new JSONObject();
                    obj.put("media_url", foundUrl);
                    obj.put("media_type", "video");
                    mediaItems.add(obj);
                }
            }

            Matcher imgMatcher = Pattern.compile("\\[IMAGE\\]\\s*(\\S+)", Pattern.CASE_INSENSITIVE).matcher(rawText);
            while (imgMatcher.find()) {
                String foundUrl = imgMatcher.group(1).trim();
                if (foundUrl.length() > 0) {
                    JSONObject obj = new JSONObject();
                    obj.put("media_url", foundUrl);
                    obj.put("media_type", isVideoUrl(foundUrl) ? "video" : "image");
                    mediaItems.add(obj);
                }
            }
        }
        return mediaItems;
    }

    private void loadPosts(final String usernameProfile) {
        try {
            stopActiveVideo();
            JSONObject jsonReq = new JSONObject();
            jsonReq.put("username", usernameProfile);

            String responseStr = request.requestHTTP(url + "/view-profile-posts", "post", jsonReq, profile.this);
            Log.d("LINKA_PROFILE_POSTS", "Resposta /view-profile-posts: " + responseStr);
            JSONArray postsArray = new JSONArray(responseStr);

            postsContainer.removeAllViews();
            LayoutInflater inflater = LayoutInflater.from(profile.this);

            for (int i = 0; i < postsArray.length(); i++) {
                final JSONObject post = postsArray.getJSONObject(i);
                final int id = post.optInt("id", post.optInt("post_id", -1));
                final String rawText = post.optString("text_post", post.optString("text", ""));
                final String datetime = post.optString("datetime", post.optString("date", ""));
                final String relativeDatetime = post.optString("relative_datetime", "");
                final String commentsCount = post.optString("comments_count", post.optString("comment_count", post.optString("comments", "0")));

                View itemView = com.LinkaProject.linkaLite.L.v_item_post((postsContainer).getContext());

                ImageView postAvatar = (ImageView) itemView.findViewById(R.id.postAvatar);
                TextView postUsername = (TextView) itemView.findViewById(R.id.postUsername);
                TextView postDate = (TextView) itemView.findViewById(R.id.postDate);
                TextView postText = (TextView) itemView.findViewById(R.id.postText);
                Button btnPostOptions = (Button) itemView.findViewById(R.id.btnPostOptions);
                Button btnFollow = (Button) itemView.findViewById(R.id.btnFollow);

                final FrameLayout containerMedia = (FrameLayout) itemView.findViewById(R.id.containerMedia);
                final GifImageView imgPost = (GifImageView) itemView.findViewById(R.id.imgPost);
                final ProportionalVideoView videoPost = (ProportionalVideoView) itemView.findViewById(R.id.videoPost);
                final TextView btnPlayVideo = (TextView) itemView.findViewById(R.id.btnPlayVideo);
                final TextView txtMediaCount = (TextView) itemView.findViewById(R.id.txtMediaCount);
                final Button btnPrevImage = (Button) itemView.findViewById(R.id.btnPrevImage);
                final Button btnNextImage = (Button) itemView.findViewById(R.id.btnNextImage);

                TextView txtCommentCount = (TextView) itemView.findViewById(R.id.txtCommentCount);
                ImageButton btnComments = (ImageButton) itemView.findViewById(R.id.btnComments);
                ImageButton btnReply = (ImageButton) itemView.findViewById(R.id.btnReply);

                LinearLayout containerPollCard = cardRenderer.ensureDynamicContainer(itemView, postText, "dynamic_poll_container", 12, 8, 12, 8);
                LinearLayout containerEmbedCard = cardRenderer.ensureDynamicContainer(itemView, postText, "dynamic_embed_container", 16, 6, 16, 10);
                LinearLayout containerRepostCard = cardRenderer.ensureDynamicContainer(itemView, postText, "dynamic_repost_container", 16, 8, 16, 10);

                if (btnFollow != null) {
                    btnFollow.setVisibility(View.GONE);
                }

                if (btnPostOptions != null) {
                    btnPostOptions.setVisibility(View.GONE);
                }

                postUsername.setText(usernameProfile.startsWith("@") ? usernameProfile : "@" + usernameProfile);
                postDate.setText(relativeDatetime.length() > 0 ? relativeDatetime : datetime);

                if (txtCommentCount != null) {
                    txtCommentCount.setText(commentsCount);
                }

                postAvatar.setImageBitmap(getCachedAvatar(usernameProfile));
                imageLoader.viewProfilePicture(profile.this, usernameProfile, postAvatar);

                View.OnClickListener openCommentsListener = new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openPostComments(post);
                    }
                };
                itemView.setOnClickListener(openCommentsListener);
                if (postText != null) postText.setOnClickListener(openCommentsListener);
                if (btnComments != null) btnComments.setOnClickListener(openCommentsListener);

                final ArrayList<JSONObject> mediaItems = extractMediaItems(post, rawText);

                final String cleanText = rawText
                        .replaceAll("(?i)\\[IMAGE\\]\\s*\\S+", "")
                        .replaceAll("(?i)\\[VIDEO\\]\\s*\\S+", "")
                        .trim();

                // Botão de Repost enviando TODOS os extras esperados pelo newPost.java
                if (btnReply != null) {
                    btnReply.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            stopActiveVideo();
                            Intent intent = new Intent(profile.this, newPost.class);
                            intent.putExtra("isGuest", false);
                            intent.putExtra("isEdited", false);
                            intent.putExtra("repostPostId", id);
                            intent.putExtra("repostUser", usernameProfile);
                            intent.putExtra("repostText", cleanText);
                            intent.putExtra("repostDatetime", datetime);

                            String avatarToSend = post.optString("avatar_url", "");
                            if (avatarToSend.length() == 0 || "null".equalsIgnoreCase(avatarToSend)) {
                                avatarToSend = profileAvatarUrl;
                            }
                            if (avatarToSend.length() == 0 && url.length() > 0) {
                                String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
                                avatarToSend = base + "/profile_picture/" + usernameProfile;
                            }
                            intent.putExtra("repostAvatarUrl", avatarToSend);

                            String mediaUrlToSend = "";
                            String mediaWToSend = "0";
                            String mediaHToSend = "0";

                            if (mediaItems.size() > 0) {
                                JSONObject firstMedia = mediaItems.get(0);
                                String mType = firstMedia.optString("media_type", "");
                                String thumb = firstMedia.optString("thumbnail_url", firstMedia.optString("thumbnail", ""));
                                if ("video".equalsIgnoreCase(mType) && thumb.length() > 0 && !"null".equalsIgnoreCase(thumb)) {
                                    mediaUrlToSend = thumb;
                                } else {
                                    mediaUrlToSend = firstMedia.optString("media_url", firstMedia.optString("url", ""));
                                }
                                mediaWToSend = firstMedia.optString("width", "0");
                                mediaHToSend = firstMedia.optString("height", firstMedia.optString("heigth", "0"));
                            }

                            intent.putExtra("repostMediaUrl", mediaUrlToSend);
                            intent.putExtra("repostMediaWidth", mediaWToSend);
                            intent.putExtra("repostMediaHeight", mediaHToSend);
                            try {
                                intent.putExtra("repostMediaWidth", Integer.parseInt(mediaWToSend));
                                intent.putExtra("repostMediaHeight", Integer.parseInt(mediaHToSend));
                            } catch (Exception ignored) {}

                            startActivityForResult(intent, REQUEST_NEW_POST);
                        }
                    });
                }

                // Renderiza Mídias / Vídeos / Carrossel
                if (txtMediaCount != null) txtMediaCount.setVisibility(View.GONE);
                if (btnPrevImage != null) btnPrevImage.setVisibility(View.GONE);
                if (btnNextImage != null) btnNextImage.setVisibility(View.GONE);
                if (videoPost != null) videoPost.setVisibility(View.GONE);
                if (btnPlayVideo != null) btnPlayVideo.setVisibility(View.GONE);
                if (containerMedia != null) containerMedia.setVisibility(View.GONE);

                if (mediaItems.size() > 0 && containerMedia != null && imgPost != null) {
                    containerMedia.setVisibility(View.VISIBLE);
                    cardRenderer.renderMediaItem(
                            containerMedia, imgPost, videoPost,
                            btnPlayVideo, txtMediaCount, btnPrevImage,
                            btnNextImage, mediaItems, 0
                    );

                    if (mediaItems.size() > 1) {
                        if (btnPrevImage != null) {
                            btnPrevImage.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    Integer currIdx = (Integer) imgPost.getTag(R.id.imgPost);
                                    if (currIdx != null && currIdx > 0) {
                                        stopActiveVideo();
                                        cardRenderer.renderMediaItem(
                                                containerMedia, imgPost, videoPost,
                                                btnPlayVideo, txtMediaCount, btnPrevImage,
                                                btnNextImage, mediaItems, currIdx - 1
                                        );
                                    }
                                }
                            });
                        }
                        if (btnNextImage != null) {
                            btnNextImage.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    Integer currIdx = (Integer) imgPost.getTag(R.id.imgPost);
                                    if (currIdx != null && currIdx < mediaItems.size() - 1) {
                                        stopActiveVideo();
                                        cardRenderer.renderMediaItem(
                                                containerMedia, imgPost, videoPost,
                                                btnPlayVideo, txtMediaCount, btnPrevImage,
                                                btnNextImage, mediaItems, currIdx + 1
                                        );
                                    }
                                }
                            });
                        }
                    }
                }

                if (cleanText.length() == 0) {
                    postText.setVisibility(View.GONE);
                } else {
                    postText.setVisibility(View.VISIBLE);
                    TextFormatterHelper.highlightMentions(this, postText, cleanText);
                    TextFormatterHelper.highlightCommunities(this, postText, cleanText);
                }

                cardRenderer.renderPoll(containerPollCard, post, post.optJSONObject("poll"));
                cardRenderer.renderEmbedCard(containerEmbedCard, post.optJSONObject("embed"));
                cardRenderer.renderRepostCard(containerRepostCard, post);

                postsContainer.addView(itemView);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}