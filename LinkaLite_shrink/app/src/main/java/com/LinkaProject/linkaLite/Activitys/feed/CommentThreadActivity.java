package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CommentThreadActivity extends BaseActivity {

    private static final String TAG = "LinkaCommentThread";
    private static final int REQUEST_PICK_IMAGE = 4001;
    private static final int REQUEST_OPEN_SUB_THREAD = 4002;
    private static final int MAX_PARENT_IMAGE_HEIGHT_DP = 260;

    private ListView lvComments;
    private EditText commentEdt;
    private Button btnSend;
    private ImageButton btnImage;
    private LinearLayout layoutComment;
    private LinearLayout layoutGuest;
    private LinearLayout layoutReply;
    private ImageButton btnCloseReply;
    private ImageView replyAvatar;
    private TextView replyUsername;
    private TextView replyText;

    private View parentCommentView;
    private ImageView parentAvatar;
    private TextView parentUsername;
    private TextView parentText;
    private ImageView parentMedia;
    private TextView parentTxtReply;
    private ImageButton parentBtnComments;
    private ImageButton parentBtnReply;
    private TextView parentTxtCommentCount;

    private String postId = "";
    private String username = "";
    private String tokenSession = "";
    private String baseUrl = "";
    private String externalUrl = "";
    private String uniqueId = "";
    private String originalUrl = "";
    private boolean isExternal = false;
    private boolean isGuest = false;

    private int parentCommentId = -1;
    private String parentUsernameStr = "";
    private String parentTextStr = "";
    private String parentImageStr = "";
    private int parentReplyCount = 0;
    private int activeReplyTargetId = -1;
    private boolean hasNewReplySent = false;

    private String lastCommentsJson = "";
    private Uri selectedImageUri;
    private String uploadedImageUrl = "";
    private ImageLoader imageLoader;
    private Map<Integer, List<Comment>> repliesByParentId = new HashMap<Integer, List<Comment>>();

    private void pickImage() {
        Intent intent = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Escolher imagem"), REQUEST_PICK_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_OPEN_SUB_THREAD && resultCode == RESULT_OK) {
            hasNewReplySent = true;
            setResult(RESULT_OK);
            fetchThreadComments();
            return;
        }

        if (requestCode == REQUEST_PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            selectedImageUri = data.getData();
            if (selectedImageUri != null) {
                String targetBase = (isExternal && externalUrl != null && externalUrl.trim().length() > 0)
                        ? externalUrl.trim()
                        : baseUrl.trim();
                if (targetBase.endsWith("/")) {
                    targetBase = targetBase.substring(0, targetBase.length() - 1);
                }

                String uploadEndpoint = targetBase + "/upload-image";
                UploadTask.uploadProfilePictureAndGetUrl(
                        this,
                        selectedImageUri,
                        uploadEndpoint,
                        username,
                        tokenSession,
                        new UploadTask.UploadUrlCallback() {
                            @Override
                            public void onSuccess(String imageUrl, String rawResponse) {
                                uploadedImageUrl = imageUrl != null ? imageUrl.trim() : "";
                                if (!uploadedImageUrl.isEmpty()) {
                                    Toast.makeText(getApplicationContext(), "Imagem anexada ao comentário", Toast.LENGTH_SHORT).show();
                                }
                            }

                            @Override
                            public void onError(String errorMessage) {
                                Toast.makeText(getApplicationContext(), errorMessage, Toast.LENGTH_LONG).show();
                            }
                        }
                );
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        imageLoader = new ImageLoader();

        Intent intent = getIntent();
        if (intent != null) {
            postId = intent.getStringExtra("post_id");
            isExternal = intent.getBooleanExtra("isExternal", false);
            externalUrl = intent.getStringExtra("externalUrl");
            uniqueId = intent.getStringExtra("uniqueId");
            originalUrl = intent.getStringExtra("originalUrl");
            isGuest = intent.getBooleanExtra("isGuest", false);
            parentCommentId = intent.getIntExtra("parent_comment_id", -1);
            parentUsernameStr = intent.getStringExtra("parent_username");
            parentTextStr = intent.getStringExtra("parent_text");
            parentImageStr = intent.getStringExtra("parent_image");
            parentReplyCount = intent.getIntExtra("parent_reply_count", 0);
            lastCommentsJson = intent.getStringExtra("comments_json");

            if (postId == null) postId = "";
            if (externalUrl == null) externalUrl = "";
            if (uniqueId == null) uniqueId = "";
            if (originalUrl == null) originalUrl = "";
            if (parentUsernameStr == null) parentUsernameStr = "Anonimo";
            if (parentTextStr == null) parentTextStr = "";
            if (parentImageStr == null) parentImageStr = "";
            if (lastCommentsJson == null) lastCommentsJson = "";
        }

        activeReplyTargetId = parentCommentId;

        try {
            config cfg = new config();
            String cfgString = cfg.loadCfgAsJson(CommentThreadActivity.this, "config.cfg");
            JSONObject jsonCfg = new JSONObject(cfgString);
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");
            username = fastLogin.optString("username", "");
            tokenSession = fastLogin.optString("token_session", "");
            baseUrl = server.optString("url", "");
        } catch (JSONException e) {
            Log.e(TAG, "onCreate: erro ao ler config.cfg", e);
        }

        setContentView(com.LinkaProject.linkaLite.L.v_comment_thread_activity(this));

        lvComments = (ListView) findViewById(R.id.lvComments);
        commentEdt = (EditText) findViewById(R.id.commentEdt);
        btnSend = (Button) findViewById(R.id.btnSend);
        btnImage = (ImageButton) findViewById(R.id.btnImage);
        layoutComment = (LinearLayout) findViewById(R.id.layoutComment);
        layoutGuest = (LinearLayout) findViewById(R.id.layoutGuest);
        layoutReply = (LinearLayout) findViewById(R.id.layoutReply);
        btnCloseReply = (ImageButton) findViewById(R.id.btnCloseSearch);

        if (layoutReply != null) {
            replyAvatar = (ImageView) layoutReply.findViewById(R.id.imgCommentAvatar);
            replyUsername = (TextView) layoutReply.findViewById(R.id.commentUsername);
            replyText = (TextView) layoutReply.findViewById(R.id.textComment);
        }

        parentCommentView = findViewById(R.id.includeParentComment);
        if (parentCommentView != null) {
            parentAvatar = (ImageView) parentCommentView.findViewById(R.id.imgCommentAvatar);
            parentUsername = (TextView) parentCommentView.findViewById(R.id.commentUsername);
            parentText = (TextView) parentCommentView.findViewById(R.id.textComment);
            parentMedia = (ImageView) parentCommentView.findViewById(R.id.mediaComment);
            parentTxtReply = (TextView) parentCommentView.findViewById(R.id.txtReply);
            parentBtnComments = (ImageButton) parentCommentView.findViewById(R.id.btnComments);
            parentBtnReply = (ImageButton) parentCommentView.findViewById(R.id.btnReply);
            parentTxtCommentCount = (TextView) parentCommentView.findViewById(R.id.txtCommentCount);
        }

        setupParentCommentHeader();

        if (isGuest && layoutComment != null && layoutGuest != null) {
            layoutComment.setVisibility(View.GONE);
            layoutGuest.setVisibility(View.VISIBLE);
        }

        if (btnImage != null) {
            btnImage.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickImage();
                }
            });
        }

        if (btnCloseReply != null) {
            btnCloseReply.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    resetReplyTargetToParent();
                }
            });
        }

        if (lvComments != null) {
            lvComments.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    Object item = parent.getItemAtPosition(position);
                    if (item instanceof Comment) {
                        openSubThread((Comment) item);
                    }
                }
            });
        }

        if (btnSend != null) {
            btnSend.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sendReplyComment();
                }
            });
        }

        if (lastCommentsJson.trim().length() > 0) {
            populateThreadReplies(lastCommentsJson);
        }
        fetchThreadComments();
    }

    private void setupParentCommentHeader() {
        String formattedUser = parentUsernameStr.startsWith("@")
                ? parentUsernameStr
                : "@" + parentUsernameStr;

        if (parentUsername != null) {
            parentUsername.setText(formattedUser);
        }

        String cleanText = parentTextStr;
        String resolvedImage = parentImageStr != null ? parentImageStr.trim() : "";
        int idx = cleanText.indexOf("[IMAGE]");
        if (idx != -1) {
            String afterTag = cleanText.substring(idx + "[IMAGE]".length()).trim();
            int spaceIdx = afterTag.indexOf(" ");
            String tagUrl = (spaceIdx != -1) ? afterTag.substring(0, spaceIdx).trim() : afterTag;
            if (resolvedImage.isEmpty()) {
                resolvedImage = tagUrl;
            }
            cleanText = cleanText.replace("[IMAGE]" + tagUrl, "").replaceAll("\\s{2,}", " ").trim();
        }

        if (parentText != null) {
            parentText.setText(cleanText);
        }

        if (parentMedia != null) {
            if (!resolvedImage.isEmpty()) {
                parentMedia.setScaleType(ImageView.ScaleType.FIT_CENTER);
                parentMedia.setAdjustViewBounds(true);
                parentMedia.setVisibility(View.VISIBLE);
                parentMedia.setImageDrawable(null);
                imageLoader.LoadImageUrl(resolvedImage, parentMedia);
                applySteppedScale(parentMedia);
            } else {
                parentMedia.setImageDrawable(null);
                parentMedia.setVisibility(View.GONE);
            }
        }

        if (parentTxtCommentCount != null) {
            parentTxtCommentCount.setText(String.valueOf(parentReplyCount));
        }

        if (parentAvatar != null) {
            if (!isExternal) {
                imageLoader.viewProfilePicture(CommentThreadActivity.this, parentUsernameStr, parentAvatar);
            } else {
                String avatarUrl = externalUrl + "/profile-picture?username=" + parentUsernameStr;
                imageLoader.LoadImageUrl(avatarUrl, parentAvatar);
            }
        }

        View.OnClickListener replyParentListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetReplyTargetToParent();
                if (commentEdt != null) {
                    commentEdt.requestFocus();
                }
            }
        };

        if (parentTxtReply != null) {
            parentTxtReply.setOnClickListener(replyParentListener);
        }
        if (parentBtnReply != null) {
            parentBtnReply.setOnClickListener(replyParentListener);
        }
        if (parentBtnComments != null) {
            parentBtnComments.setEnabled(false);
        }
    }

    private void applySteppedScale(final ImageView imageView) {
        final int maxH = (int) (MAX_PARENT_IMAGE_HEIGHT_DP * getResources().getDisplayMetrics().density + 0.5f);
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
                    maxW = getResources().getDisplayMetrics().widthPixels;
                }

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

    private void showReplyBoxForChild(Comment childComment) {
        if (childComment == null) return;
        activeReplyTargetId = childComment.getCommentId();

        String rawUser = childComment.getUsername();
        String formattedUser = (rawUser != null && rawUser.startsWith("@"))
                ? rawUser
                : "@" + (rawUser != null ? rawUser : "Anonimo");

        if (replyUsername != null) {
            replyUsername.setText(formattedUser);
        }
        if (replyText != null) {
            replyText.setText(childComment.getTextComment());
        }
        if (replyAvatar != null && imageLoader != null) {
            replyAvatar.setImageResource(R.drawable.account);
            if (!isExternal) {
                imageLoader.viewProfilePicture(CommentThreadActivity.this, rawUser, replyAvatar);
            } else {
                String avatarUrl = externalUrl + "/profile-picture?username=" + rawUser;
                imageLoader.LoadImageUrl(avatarUrl, replyAvatar);
            }
        }
        if (layoutReply != null) {
            layoutReply.setVisibility(View.VISIBLE);
        }
        if (commentEdt != null) {
            commentEdt.requestFocus();
        }
    }

    private void resetReplyTargetToParent() {
        activeReplyTargetId = parentCommentId;
        if (layoutReply != null) {
            layoutReply.setVisibility(View.GONE);
        }
        if (replyUsername != null) {
            replyUsername.setText("");
        }
        if (replyText != null) {
            replyText.setText("");
        }
        if (replyAvatar != null) {
            replyAvatar.setImageResource(R.drawable.account);
        }
    }

    private void openSubThread(Comment childComment) {
        if (childComment == null) return;

        Intent subIntent = new Intent(CommentThreadActivity.this, CommentThreadActivity.class);
        subIntent.putExtra("post_id", postId);
        subIntent.putExtra("isExternal", isExternal);
        subIntent.putExtra("externalUrl", externalUrl);
        subIntent.putExtra("uniqueId", uniqueId);
        subIntent.putExtra("originalUrl", originalUrl);
        subIntent.putExtra("isGuest", isGuest);
        subIntent.putExtra("parent_comment_id", childComment.getCommentId());
        subIntent.putExtra("parent_username", childComment.getUsername());
        subIntent.putExtra("parent_text", childComment.getTextComment());
        subIntent.putExtra("parent_image", childComment.getImage());
        subIntent.putExtra("parent_reply_count", childComment.getReplyCount());
        subIntent.putExtra("comments_json", lastCommentsJson);
        startActivityForResult(subIntent, REQUEST_OPEN_SUB_THREAD);
    }

    private void fetchThreadComments() {
        if (isExternal && uniqueId.length() > 0) {
            new FetchThreadCommentsTask().execute(uniqueId);
        } else if (postId != null && postId.trim().length() > 0) {
            new FetchThreadCommentsTask().execute(postId);
        }
    }

    private void sendReplyComment() {
        String textCommentStr = commentEdt.getText().toString().trim();

        if (username == null || username.trim().length() == 0) {
            Toast.makeText(CommentThreadActivity.this, "Erro: user not registered!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!isExternal && (postId == null || postId.trim().length() == 0)) {
            Toast.makeText(CommentThreadActivity.this, "Erro: ID do Post inválido!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isExternal && (uniqueId == null || uniqueId.trim().length() == 0)) {
            Toast.makeText(CommentThreadActivity.this, "Erro: UniqueID federado inválido!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (textCommentStr.length() == 0) {
            Toast.makeText(CommentThreadActivity.this, "Escreva um comentário!", Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            JSONObject commentJson = new JSONObject();
            commentJson.put("username", username);
            commentJson.put("text_comment", textCommentStr);
            commentJson.put("replied_comment", activeReplyTargetId != -1 ? activeReplyTargetId : parentCommentId);
            commentJson.put("level_comment", 1);
            commentJson.put("image", uploadedImageUrl != null ? uploadedImageUrl.trim() : "");

            if (isExternal) {
                commentJson.put("post_id", uniqueId);
                commentJson.put("unique_id", uniqueId);
                commentJson.put("original_url", originalUrl);
            } else {
                try {
                    commentJson.put("post_id", Integer.parseInt(postId));
                } catch (NumberFormatException e) {
                    commentJson.put("post_id", postId);
                }
            }

            new SendThreadReplyTask().execute(commentJson.toString());
        } catch (JSONException e) {
            Toast.makeText(CommentThreadActivity.this, "Erro ao criar JSON", Toast.LENGTH_SHORT).show();
        }
    }

    private int parseIntSafe(JSONObject obj, String key, int fallback) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) {
            return fallback;
        }
        Object val = obj.opt(key);
        if (val instanceof Number) {
            return ((Number) val).intValue();
        }
        String s = String.valueOf(val).trim();
        if (s.length() == 0 || "null".equalsIgnoreCase(s)) {
            return fallback;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void populateThreadReplies(String jsonResponse) {
        lastCommentsJson = jsonResponse != null ? jsonResponse : "";
        repliesByParentId.clear();
        List<Comment> allComments = new ArrayList<Comment>();

        try {
            if (jsonResponse == null || jsonResponse.trim().length() == 0) {
                return;
            }

            String trimmed = jsonResponse.trim();
            JSONArray commentsArray = null;

            if (trimmed.startsWith("{")) {
                JSONObject rootObject = new JSONObject(trimmed);
                if (rootObject.has("comments")) {
                    commentsArray = rootObject.getJSONArray("comments");
                }
            } else if (trimmed.startsWith("[")) {
                commentsArray = new JSONArray(trimmed);
            }

            if (commentsArray != null) {
                for (int i = 0; i < commentsArray.length(); i++) {
                    JSONObject commentObj = commentsArray.getJSONObject(i);

                    int commentId = parseIntSafe(commentObj, "comment_id", -1);
                    if (commentId == -1) {
                        commentId = parseIntSafe(commentObj, "id", i);
                    }
                    String image = commentObj.optString("image", "");
                    String cUser = commentObj.optString("username", "Anonimo");
                    String cText = commentObj.optString("text_comment", "");
                    int repliedTo = parseIntSafe(commentObj, "replied_comment", -1);

                    if (cText == null || cText.trim().length() == 0) {
                        cText = "[No content]";
                    } else if (cText.contains("<") && cText.contains(">")) {
                        cText = android.text.Html.fromHtml(cText).toString().trim();
                    }

                    Comment comment = new Comment(commentId, 0, cUser, cText, image);
                    allComments.add(comment);

                    if (repliedTo > 0) {
                        List<Comment> list = repliesByParentId.get(repliedTo);
                        if (list == null) {
                            list = new ArrayList<Comment>();
                            repliesByParentId.put(repliedTo, list);
                        }
                        list.add(comment);
                    }
                }

                for (int i = 0; i < allComments.size(); i++) {
                    Comment c = allComments.get(i);
                    List<Comment> children = repliesByParentId.get(c.getCommentId());
                    c.setReplyCount(children != null ? children.size() : 0);
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "populateThreadReplies: erro ao parsear JSON", e);
        }

        List<Comment> threadReplies = repliesByParentId.get(parentCommentId);
        if (threadReplies == null) {
            threadReplies = new ArrayList<Comment>();
        }

        parentReplyCount = threadReplies.size();
        if (parentTxtCommentCount != null) {
            parentTxtCommentCount.setText(String.valueOf(parentReplyCount));
        }

        CommentAdapter adapter = new CommentAdapter(
                CommentThreadActivity.this,
                threadReplies,
                isExternal,
                externalUrl,
                new CommentAdapter.OnCommentActionListener() {
                    @Override
                    public void onReplyClick(Comment comment, int position) {
                        showReplyBoxForChild(comment);
                    }

                    @Override
                    public void onCommentsClick(Comment comment, int position) {
                        openSubThread(comment);
                    }
                }
        );

        if (lvComments != null) {
            lvComments.setAdapter(adapter);
        }
    }

    private class SendThreadReplyTask extends AsyncTask<String, Void, String> {
        @Override
        protected String doInBackground(String... params) {
            try {
                JSONObject commentJson = new JSONObject(params[0]);
                String targetUrl = isExternal ? externalUrl : baseUrl;
                if (targetUrl.endsWith("/")) {
                    targetUrl = targetUrl.substring(0, targetUrl.length() - 1);
                }
                return request.requestHTTP(targetUrl + "/comments", "post", commentJson, CommentThreadActivity.this);
            } catch (Exception e) {
                Log.e(TAG, "SendThreadReplyTask: erro", e);
                return null;
            }
        }

        @Override
        protected void onPostExecute(String response) {
            if (response != null && (response.contains("sucess") || response.contains("success"))) {
                commentEdt.setText("");
                uploadedImageUrl = "";
                resetReplyTargetToParent();
                hasNewReplySent = true;
                setResult(RESULT_OK);
                Toast.makeText(CommentThreadActivity.this, "Commented with sucess!", Toast.LENGTH_SHORT).show();
                fetchThreadComments();
            } else {
                Toast.makeText(CommentThreadActivity.this, "Erro in comment send", Toast.LENGTH_LONG).show();
            }
        }
    }

    private class FetchThreadCommentsTask extends AsyncTask<String, Void, String> {
        @Override
        protected String doInBackground(String... params) {
            try {
                String targetPostId = params[0];
                JSONObject jsonComment = new JSONObject();

                if (isExternal) {
                    jsonComment.put("post_id", uniqueId);
                    jsonComment.put("unique_id", uniqueId);
                    jsonComment.put("original_url", originalUrl);
                } else {
                    try {
                        jsonComment.put("post_id", Integer.parseInt(targetPostId));
                    } catch (NumberFormatException e) {
                        jsonComment.put("post_id", targetPostId);
                    }
                }

                String targetUrl = isExternal ? externalUrl : baseUrl;
                if (targetUrl.endsWith("/")) {
                    targetUrl = targetUrl.substring(0, targetUrl.length() - 1);
                }

                return request.requestHTTP(targetUrl + "/view-comments", "post", jsonComment, CommentThreadActivity.this);
            } catch (Exception e) {
                Log.e(TAG, "FetchThreadCommentsTask: erro", e);
            }
            return "";
        }

        @Override
        protected void onPostExecute(String result) {
            if (result != null && result.trim().length() > 0) {
                populateThreadReplies(result);
            }
        }
    }
}