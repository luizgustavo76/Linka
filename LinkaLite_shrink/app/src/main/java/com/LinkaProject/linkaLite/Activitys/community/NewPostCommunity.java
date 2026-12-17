package com.LinkaProject.linkaLite;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class NewPostCommunity extends BaseActivity {
    private static final String TAG = "Linka_CommUpload";
    private static final int PICK_IMAGE_REQUEST = 1001;
    private static final int PICK_VIDEO_REQUEST = 1002;
    private static final int MAX_IMAGES = 2;

    private static class AttachedMedia {
        String url = "";
        String type = "image";
        String thumbnailUrl = "";
        int width = 0;
        int height = 0;

        JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("media_url", url);
            obj.put("media_type", type);
            if (thumbnailUrl != null && thumbnailUrl.length() > 0) {
                obj.put("thumbnail_url", thumbnailUrl);
            }
            if (width > 0 && height > 0) {
                obj.put("width", width);
                obj.put("height", height);
            }
            return obj;
        }
    }

    private TextView newPostText;
    private EditText textPost;
    private Button btnSend;
    private Button btnImage;
    private Button btnVideo;
    private Button btnLogin;
    private LinearLayout layoutGuest;
    private LinearLayout composerContainer;
    private boolean isGuest;
    private Button btnAddOption;

    private String communityId = "";
    private String communityName = "";
    private String postId = "";
    private boolean isEdited;

    private RelativeLayout containerMediaPreview;
    private ImageButton btnRemoveMedia;
    private GifImageView imgMediaPreview;
    private ImageView imgMediaPreview2;

    private RelativeLayout containerRepostPreview;
    private TextView txtRepostOriginalUser;
    private TextView txtRepostOriginalText;
    private ImageButton btnRemoveRepost;
    private ImageView avatarRepost;
    private ImageView imgMedia;

    private final List<AttachedMedia> attachedMediaList = new ArrayList<AttachedMedia>();
    private String uploadedMediaType = "";

    private int repostPostId = -1;
    private String repostUser = "";
    private String repostText = "";
    private String repostDatetime = "";
    private String repostMediaUrl = "";
    private int repostMediaWidth = 0;
    private int repostMediaHeight = 0;

    private LinearLayout containerPoll;
    private Button btnPoll;

    private boolean hasAnyMedia() {
        return !attachedMediaList.isEmpty();
    }

    private AttachedMedia getPrimaryMedia() {
        return attachedMediaList.isEmpty() ? null : attachedMediaList.get(0);
    }

    private void clearAllAttachedMedia() {
        attachedMediaList.clear();
        uploadedMediaType = "";
        if (imgMediaPreview2 != null) {
            imgMediaPreview2.setImageDrawable(null);
            imgMediaPreview2.setVisibility(View.GONE);
        }
        if (containerMediaPreview != null) {
            containerMediaPreview.setVisibility(View.GONE);
        }
    }

    private void refreshMediaPreviewUI() {
        if (attachedMediaList.isEmpty()) {
            if (containerMediaPreview != null) containerMediaPreview.setVisibility(View.GONE);
            if (imgMediaPreview2 != null) imgMediaPreview2.setVisibility(View.GONE);
            return;
        }

        if (containerMediaPreview != null) containerMediaPreview.setVisibility(View.VISIBLE);

        AttachedMedia first = attachedMediaList.get(0);
        if (first.width > 0 && first.height > 0 && attachedMediaList.size() == 1) {
            applyPreviewBoxDimensions(containerMediaPreview, first.width, first.height);
            applyPreviewBoxDimensions(imgMediaPreview, first.width, first.height);
        }

        if (imgMediaPreview != null) {
            ImageLoader imageLoader = new ImageLoader();
            if ("video".equals(first.type)) {
                if (first.thumbnailUrl != null && first.thumbnailUrl.length() > 0) {
                    imgMediaPreview.setTag(first.thumbnailUrl);
                    imageLoader.LoadImageUrl(first.thumbnailUrl, imgMediaPreview);
                } else {
                    imgMediaPreview.setImageResource(android.R.drawable.ic_media_play);
                }
            } else {
                imgMediaPreview.setTag(first.url);
                imageLoader.LoadImageUrl(first.url, imgMediaPreview);
            }
        }

        if (imgMediaPreview2 != null) {
            if (attachedMediaList.size() >= 2) {
                AttachedMedia second = attachedMediaList.get(1);
                imgMediaPreview2.setVisibility(View.VISIBLE);
                imgMediaPreview2.setTag(second.url);
                ImageLoader imageLoader2 = new ImageLoader();
                imageLoader2.LoadImageUrl(second.url, imgMediaPreview2);
            } else {
                imgMediaPreview2.setImageDrawable(null);
                imgMediaPreview2.setVisibility(View.GONE);
            }
        }
    }

    private void addPollOption() {
        if (containerPoll == null) return;

        int currentOptions = containerPoll.getChildCount() - 1;
        if (currentOptions >= 8) {
            Toast.makeText(NewPostCommunity.this, "Max 8 options", Toast.LENGTH_SHORT).show();
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        final View optionView = com.LinkaProject.linkaLite.L.v_item_poll((containerPoll).getContext());

        EditText editOption = (EditText) optionView.findViewById(R.id.editOption);
        TextView txtClose = (TextView) optionView.findViewById(R.id.txtClose);

        editOption.setHint("Option " + (currentOptions + 1));

        txtClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (containerPoll.getChildCount() - 1 > 2) {
                    containerPoll.removeView(optionView);
                } else {
                    Toast.makeText(NewPostCommunity.this, "Minimum 2 options", Toast.LENGTH_SHORT).show();
                }
            }
        });

        int insertIndex = Math.max(0, containerPoll.getChildCount() - 1);
        containerPoll.addView(optionView, insertIndex);
    }

    private JSONObject buildPollPayload(String postTitle) {
        if (containerPoll == null || containerPoll.getVisibility() != View.VISIBLE) {
            return null;
        }

        JSONArray optionsArray = new JSONArray();
        int count = containerPoll.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = containerPoll.getChildAt(i);
            EditText editOption = (EditText) child.findViewById(R.id.editOption);
            if (editOption != null) {
                String optText = editOption.getText().toString().trim();
                if (optText.length() > 0) {
                    optionsArray.put(optText);
                }
            }
        }

        if (optionsArray.length() < 2) {
            return null;
        }

        JSONObject pollObj = new JSONObject();
        try {
            pollObj.put("title", postTitle.trim().length() > 0 ? postTitle.trim() : "Poll");
            pollObj.put("options", optionsArray);
            pollObj.put("duration_hours", 24);
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return pollObj;
    }

    private void applyPreviewBoxDimensions(final View targetBox, final int mediaW, final int mediaH) {
        if (targetBox == null || mediaW <= 0 || mediaH <= 0) return;

        targetBox.post(new Runnable() {
            @Override
            public void run() {
                int availW = targetBox.getWidth();
                if (availW <= 0) {
                    availW = getResources().getDisplayMetrics().widthPixels;
                }
                int calcH = Math.round((float) availW * ((float) mediaH / (float) mediaW));
                int maxH = Math.round(availW * 1.35f);
                if (calcH > maxH) {
                    calcH = maxH;
                }

                ViewGroup.LayoutParams params = targetBox.getLayoutParams();
                if (params != null) {
                    params.width = availW;
                    params.height = calcH;
                    targetBox.setLayoutParams(params);
                }
            }
        });
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_new_post_community(this));

        layoutGuest = (LinearLayout) findViewById(R.id.layoutGuest);
        composerContainer = (LinearLayout) findViewById(R.id.composerContainer);
        btnLogin = (Button) findViewById(R.id.btnLogin);
        newPostText = (TextView) findViewById(R.id.newPostText);
        textPost = (EditText) findViewById(R.id.textPost);
        btnSend = (Button) findViewById(R.id.btnSend);
        btnImage = (Button) findViewById(R.id.btnImage);
        btnVideo = (Button) findViewById(R.id.btnVideo);
        containerPoll = (LinearLayout) findViewById(R.id.containerPoll);
        imgMedia = (ImageView) findViewById(R.id.imgMedia);
        avatarRepost = (ImageView) findViewById(R.id.avatarRepost);
        containerMediaPreview = (RelativeLayout) findViewById(R.id.containerMediaPreview);
        btnRemoveMedia = (ImageButton) findViewById(R.id.btnRemoveMedia);
        imgMediaPreview = (GifImageView) findViewById(R.id.imgMediaPreview);
        imgMediaPreview2 = (ImageView) findViewById(R.id.imgMediaPreview2);
        btnPoll = (Button) findViewById(R.id.btnPoll);
        containerRepostPreview = (RelativeLayout) findViewById(R.id.containerRepostPreview);
        txtRepostOriginalUser = (TextView) findViewById(R.id.txtRepostOriginalUser);
        txtRepostOriginalText = (TextView) findViewById(R.id.txtRepostOriginalText);
        btnRemoveRepost = (ImageButton) findViewById(R.id.btnRemoveRepost);
        btnAddOption = (Button) findViewById(R.id.btnAddOption);

        Intent intent = getIntent();
        if (intent != null) {
            if (intent.hasExtra("community_id")) {
                communityId = intent.getStringExtra("community_id");
            }
            if (intent.hasExtra("community_name")) {
                communityName = intent.getStringExtra("community_name");
                if (communityName != null && communityName.trim().length() > 0 && newPostText != null) {
                    newPostText.setText("Post in " + communityName);
                }
            }
            isGuest = intent.getBooleanExtra("isGuest", false);
            repostPostId = intent.getIntExtra("repostPostId", -1);
            repostUser = intent.getStringExtra("repostUser");
            repostText = intent.getStringExtra("repostText");
            repostDatetime = intent.getStringExtra("repostDatetime");
            isEdited = intent.getBooleanExtra("isEdited", false);

            int idInt = intent.getIntExtra("postId", -1);
            postId = (idInt != -1) ? String.valueOf(idInt) : intent.getStringExtra("postId");

            String existingText = intent.getStringExtra("textPost");
            if (isEdited && existingText != null && existingText.length() > 0 && textPost != null) {
                textPost.setText(existingText);
            }

            String repostAvatarUrl = intent.getStringExtra("repostAvatarUrl");
            repostMediaUrl = intent.getStringExtra("repostMediaUrl");
            String repostMediaHeightStr = intent.getStringExtra("repostMediaHeight");
            String repostMediaWidthStr = intent.getStringExtra("repostMediaWidth");

            repostMediaHeight = intent.getIntExtra("repostMediaHeight", 0);
            repostMediaWidth = intent.getIntExtra("repostMediaWidth", 0);
            try {
                if (repostMediaHeight == 0 && repostMediaHeightStr != null) {
                    repostMediaHeight = Integer.parseInt(repostMediaHeightStr);
                }
                if (repostMediaWidth == 0 && repostMediaWidthStr != null) {
                    repostMediaWidth = Integer.parseInt(repostMediaWidthStr);
                }
            } catch (Exception ignored) {}

            if (repostPostId != -1 && containerRepostPreview != null) {
                containerRepostPreview.setVisibility(View.VISIBLE);
                if (txtRepostOriginalUser != null) txtRepostOriginalUser.setText(repostUser);
                if (txtRepostOriginalText != null) txtRepostOriginalText.setText(repostText);
                if (repostMediaUrl != null && repostMediaUrl.length() > 0 && imgMedia != null) {
                    ImageLoader imageLoader = new ImageLoader();
                    if (repostMediaWidth > 0 && repostMediaHeight > 0) {
                        ViewGroup.LayoutParams params = imgMedia.getLayoutParams();
                        params.width = repostMediaWidth;
                        params.height = repostMediaHeight;
                        imgMedia.setLayoutParams(params);
                    }
                    imageLoader.LoadImageUrl(repostMediaUrl, imgMedia);
                }
                if (repostAvatarUrl != null && repostAvatarUrl.length() > 0 && avatarRepost != null) {
                    ImageLoader imageLoader = new ImageLoader();
                    imageLoader.LoadImageUrl(repostAvatarUrl, avatarRepost);
                }
            }
        }

        if (btnPoll != null) {
            btnPoll.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (containerPoll.getVisibility() == View.VISIBLE) {
                        containerPoll.setVisibility(View.GONE);
                        btnPoll.setText("Poll");
                    } else {
                        containerPoll.setVisibility(View.VISIBLE);
                        btnPoll.setText("Remove poll");
                        if (containerPoll.getChildCount() <= 1) {
                            addPollOption();
                            addPollOption();
                        }
                    }
                }
            });
        }

        if (btnAddOption != null) {
            btnAddOption.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addPollOption();
                }
            });
        }

        if (btnRemoveRepost != null) {
            btnRemoveRepost.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    repostPostId = -1;
                    repostUser = "";
                    repostText = "";
                    repostDatetime = "";
                    repostMediaUrl = "";
                    repostMediaWidth = 0;
                    repostMediaHeight = 0;
                    if (containerRepostPreview != null) containerRepostPreview.setVisibility(View.GONE);
                }
            });
        }

        if (btnRemoveMedia != null) {
            btnRemoveMedia.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    clearAllAttachedMedia();
                }
            });
        }

        if (isGuest) {
            if (layoutGuest != null) layoutGuest.setVisibility(View.VISIBLE);
            if (composerContainer != null) composerContainer.setVisibility(View.GONE);
            if (btnSend != null) btnSend.setVisibility(View.GONE);

            if (btnLogin != null) {
                btnLogin.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(NewPostCommunity.this, LoginActivity.class));
                    }
                });
            }
        } else {
            if (layoutGuest != null) layoutGuest.setVisibility(View.GONE);
            if (composerContainer != null) composerContainer.setVisibility(View.VISIBLE);
            if (btnSend != null) btnSend.setVisibility(View.VISIBLE);

            if (btnSend != null) {
                btnSend.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String postContent = textPost.getText().toString();
                        boolean pollVisible = (containerPoll != null && containerPoll.getVisibility() == View.VISIBLE);
                        JSONObject pollPayload = buildPollPayload(postContent);

                        if (pollVisible && pollPayload == null) {
                            Toast.makeText(NewPostCommunity.this, "Fill at least 2 poll options!", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        if (postContent.trim().length() == 0 && !hasAnyMedia() && repostPostId == -1 && pollPayload == null) {
                            Toast.makeText(NewPostCommunity.this, "Write something!", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        btnSend.setEnabled(false);
                        btnSend.setText("Sending...");

                        SendCommunityPostTask task = new SendCommunityPostTask(pollPayload);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
                            task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, postContent);
                        } else {
                            task.execute(postContent);
                        }
                    }
                });
            }

            if (btnVideo != null) {
                btnVideo.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openVideoPicker();
                    }
                });
            }

            if (btnImage != null) {
                btnImage.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if ("video".equals(uploadedMediaType)) {
                            Toast.makeText(NewPostCommunity.this, "Remove video first to attach images", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (attachedMediaList.size() >= MAX_IMAGES) {
                            Toast.makeText(NewPostCommunity.this, "Max " + MAX_IMAGES + " images per post", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        if (btnVideo != null && btnVideo.getVisibility() == View.VISIBLE) {
                            openImagePicker();
                        } else {
                            AlertDialog.Builder builder = new AlertDialog.Builder(NewPostCommunity.this);
                            builder.setTitle("Attach Media");
                            builder.setItems(new CharSequence[]{"Image / GIF", "Video (MP4)"}, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    if (which == 0) {
                                        openImagePicker();
                                    } else {
                                        openVideoPicker();
                                    }
                                }
                            });
                            builder.show();
                        }
                    }
                });
            }
        }
    }

    private void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Select Image"), PICK_IMAGE_REQUEST);
    }

    private void openVideoPicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("video/*");
        startActivityForResult(Intent.createChooser(intent, "Select Video"), PICK_VIDEO_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri selectedUri = data.getData();

            if (requestCode == PICK_IMAGE_REQUEST) {
                if (attachedMediaList.size() >= MAX_IMAGES) {
                    Toast.makeText(NewPostCommunity.this, "Max " + MAX_IMAGES + " images per post", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (btnImage != null) btnImage.setEnabled(false);
                if (btnVideo != null) btnVideo.setEnabled(false);
                UploadMediaTask task = new UploadMediaTask(false);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
                    task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, selectedUri);
                } else {
                    task.execute(selectedUri);
                }
            } else if (requestCode == PICK_VIDEO_REQUEST) {
                if (btnImage != null) btnImage.setEnabled(false);
                if (btnVideo != null) btnVideo.setEnabled(false);
                Toast.makeText(NewPostCommunity.this, "Uploading video...", Toast.LENGTH_SHORT).show();
                UploadMediaTask task = new UploadMediaTask(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
                    task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, selectedUri);
                } else {
                    task.execute(selectedUri);
                }
            }
        }
    }

    private class UploadMediaTask extends AsyncTask<Uri, Void, String> {
        private final boolean isVideo;
        private String targetEndpoint = "";

        public UploadMediaTask(boolean isVideo) {
            this.isVideo = isVideo;
        }

        @Override
        protected String doInBackground(Uri... uris) {
            Uri selectedUri = uris[0];
            try {
                config cfg = new config();
                String rawCfg = cfg.loadCfgAsJson(NewPostCommunity.this, "config.cfg");
                JSONObject jsonCfg = new JSONObject(rawCfg);
                JSONObject server = jsonCfg.optJSONObject("SERVER");
                String url = (server != null) ? server.optString("url", "http://linkaProject.pythonanywhere.com") : "http://linkaProject.pythonanywhere.com";

                while (url.endsWith("/")) {
                    url = url.substring(0, url.length() - 1);
                }

                String route = isVideo ? "/upload-video" : "/upload-image";
                targetEndpoint = url + route;

                return isVideo
                        ? UploadTask.uploadVideo(NewPostCommunity.this, selectedUri, targetEndpoint)
                        : UploadTask.uploadProfilePicture(NewPostCommunity.this, selectedUri, targetEndpoint);
            } catch (Exception e) {
                Log.e(TAG, "Exception during upload to " + targetEndpoint, e);
            }
            return null;
        }

        @Override
        protected void onPostExecute(String result) {
            if (btnImage != null) btnImage.setEnabled(true);
            if (btnVideo != null) btnVideo.setEnabled(true);

            if (result != null && result.length() > 0) {
                try {
                    JSONObject jsonResponse = new JSONObject(result);
                    AttachedMedia item = new AttachedMedia();

                    if (isVideo) {
                        item.url = jsonResponse.optString("video_url", jsonResponse.optString("media_url", ""));
                        if (item.url.length() == 0) {
                            item.url = jsonResponse.optString("url", "");
                        }
                        item.type = item.url.length() > 0 ? "video" : "";
                        item.thumbnailUrl = jsonResponse.optString("thumbnail_url", "");
                    } else {
                        item.url = jsonResponse.optString("image_url", jsonResponse.optString("media_url", ""));
                        if (item.url.length() == 0) {
                            item.url = jsonResponse.optString("url", "");
                        }
                        item.type = item.url.length() > 0 ? "image" : "";
                        item.thumbnailUrl = "";
                    }

                    item.width = jsonResponse.optInt("width", 0);
                    item.height = jsonResponse.optInt("height", 0);

                    if (item.url.length() > 0 && item.type.length() > 0) {
                        if ("video".equals(item.type)) {
                            attachedMediaList.clear();
                            attachedMediaList.add(item);
                            uploadedMediaType = "video";
                            Toast.makeText(NewPostCommunity.this, "Video uploaded!", Toast.LENGTH_SHORT).show();
                        } else {
                            if ("video".equals(uploadedMediaType)) {
                                attachedMediaList.clear();
                            }
                            if (attachedMediaList.size() < MAX_IMAGES) {
                                attachedMediaList.add(item);
                                uploadedMediaType = "image";
                                Toast.makeText(
                                        NewPostCommunity.this,
                                        "Image uploaded (" + attachedMediaList.size() + "/" + MAX_IMAGES + ")",
                                        Toast.LENGTH_SHORT
                                ).show();
                            }
                        }
                        refreshMediaPreviewUI();
                    } else {
                        String serverError = jsonResponse.optString("error", jsonResponse.optString("message", "Upload failed"));
                        Toast.makeText(NewPostCommunity.this, serverError, Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Response parse error for: " + result, e);
                    Toast.makeText(NewPostCommunity.this, "Response parse error", Toast.LENGTH_LONG).show();
                }
            } else {
                Toast.makeText(NewPostCommunity.this, "Upload error", Toast.LENGTH_LONG).show();
            }
        }
    }

    private class SendCommunityPostTask extends AsyncTask<String, Void, String> {
        private final JSONObject pollPayload;

        public SendCommunityPostTask(JSONObject pollPayload) {
            this.pollPayload = pollPayload;
        }

        @Override
        protected String doInBackground(String... params) {
            String postTextValue = params[0];
            try {
                config cfg = new config();
                String rawCfg = cfg.loadCfgAsJson(NewPostCommunity.this, "config.cfg");
                JSONObject jsonCfg = new JSONObject(rawCfg);
                JSONObject fastLogin = jsonCfg.optJSONObject("FAST_LOGIN");
                JSONObject server = jsonCfg.optJSONObject("SERVER");
                String baseUrl = (server != null) ? server.optString("url", "http://linkaProject.pythonanywhere.com") : "http://linkaProject.pythonanywhere.com";
                String username = (fastLogin != null) ? fastLogin.optString("username", "") : "";
                String token = (fastLogin != null) ? fastLogin.optString("token_session", "") : "";

                while (baseUrl.endsWith("/")) {
                    baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
                }

                String finalContent = postTextValue;
                AttachedMedia primary = getPrimaryMedia();
                if (primary != null && primary.url.length() > 0 && "image".equals(primary.type)) {
                    finalContent += "\n[IMAGE]" + primary.url;
                }

                JSONObject jsonPayload = new JSONObject();
                jsonPayload.put("username", username);
                jsonPayload.put("token_session", token);
                jsonPayload.put("community_id", communityId);
                jsonPayload.put("text_post", finalContent);
                jsonPayload.put("datetime", TimeUtils.getDateTime());

                if (primary != null && primary.url.length() > 0) {
                    jsonPayload.put("media", primary.url);
                    jsonPayload.put("media_type", primary.type);
                    if (primary.thumbnailUrl != null && primary.thumbnailUrl.length() > 0) {
                        jsonPayload.put("thumbnail_url", primary.thumbnailUrl);
                    }
                    if (primary.width > 0 && primary.height > 0) {
                        jsonPayload.put("width", primary.width);
                        jsonPayload.put("height", primary.height);
                    }

                    JSONArray mediaListJson = new JSONArray();
                    for (AttachedMedia m : attachedMediaList) {
                        if (m.url != null && m.url.length() > 0) {
                            mediaListJson.put(m.toJson());
                        }
                    }
                    jsonPayload.put("media_list", mediaListJson);
                }

                if (repostPostId != -1) {
                    JSONObject repostObj = new JSONObject();
                    repostObj.put("original_id", repostPostId);
                    repostObj.put("username", repostUser != null ? repostUser : "");
                    repostObj.put("text_post", repostText != null ? repostText : "");
                    repostObj.put("datetime", repostDatetime != null ? repostDatetime : "");

                    if (repostMediaUrl != null && repostMediaUrl.length() > 0) {
                        JSONObject mediaAtt = new JSONObject();
                        mediaAtt.put("media_url", repostMediaUrl);
                        mediaAtt.put("width", repostMediaWidth);
                        mediaAtt.put("height", repostMediaHeight);
                        repostObj.put("media_attachments", mediaAtt);
                    }
                    jsonPayload.put("repost", repostObj);
                }

                if (pollPayload != null) {
                    jsonPayload.put("poll", pollPayload);
                }

                String endpoint = isEdited ? (baseUrl + "/edit-post-community") : (baseUrl + "/new-post-community");
                if (isEdited) {
                    jsonPayload.put("post_id", postId);
                }

                Log.i(TAG, "Sending community post to " + endpoint + ": " + jsonPayload.toString());
                return request.requestHTTP(endpoint, "post", jsonPayload, NewPostCommunity.this);
            } catch (Exception e) {
                Log.e(TAG, "Error sending community post", e);
            }
            return null;
        }

        @Override
        protected void onPostExecute(String result) {
            if (isFinishing()) return;

            if (btnSend != null) {
                btnSend.setEnabled(true);
                btnSend.setText("Send Post");
            }

            if (result != null && result.trim().length() > 0) {
                try {
                    if (result.trim().startsWith("{")) {
                        JSONObject obj = new JSONObject(result.trim());
                        String status = obj.optString("status", "");
                        String err = obj.optString("error", obj.optString("message", ""));
                        if ("error".equalsIgnoreCase(status) || "forbidden".equalsIgnoreCase(status) || obj.has("error")) {
                            Toast.makeText(NewPostCommunity.this, err.length() > 0 ? err : "Error in posting", Toast.LENGTH_LONG).show();
                            return;
                        }
                    }
                } catch (Exception ignored) {}

                Toast.makeText(NewPostCommunity.this, "Post sent to community!", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                Toast.makeText(NewPostCommunity.this, "Error in posting", Toast.LENGTH_SHORT).show();
            }
        }
    }
}