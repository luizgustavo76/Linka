package com.LinkaProject.linkaLite;

import android.content.Intent;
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

public class comments_activity extends BaseActivity {

    private static final String TAG = "LinkaComments";

    private ListView lvComments;
    private String postId = "";
    private EditText commentEdt;
    private Button btnSend;
    private String username = "";
    private String tokenSession = "";
    private String externalUrl = "";
    private ImageButton btnImage;
    private String originalUrl = "";
    private boolean isExternal = false;
    private boolean isGuest = false;
    private LinearLayout layoutComment;
    private String baseUrl = "";
    private String uniqueId = "";
    private LinearLayout layoutGuest;
    private ImageView postAvatar;
    private View postHeader;
    private TextView postUsername;
    private TextView txtCommunity;
    private TextView postDate;
    private TextView postText;
    private TextView txtCommentCount;
    private LinearLayout layoutReply;
    private ImageButton btnCloseReply;
    private ImageView imgPost;
    private View containerMedia;
    private ImageView imgCommentAvatar;
    private TextView commentUsername;
    private TextView textComment;
    private ImageLoader imageLoader;
    private int replyToCommentId = -1;
    private String lastCommentsJson = "";
    private List<Comment> currentRootComments = new ArrayList<Comment>();
    private Map<Integer, List<Comment>> repliesByParentId = new HashMap<Integer, List<Comment>>();
    private static final int REQUEST_PICK_PROFILE_IMAGE = 3001;
    private static final int REQUEST_OPEN_THREAD = 3002;
    private Uri selectedProfileUri;
    private String uploadedProfileUrl = "";

    private void pickProfileImage() {
        Log.d(TAG, "pickProfileImage: abrindo seletor de imagem");
        Intent intent = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Escolher imagem"), REQUEST_PICK_PROFILE_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Log.d(TAG, "onActivityResult: requestCode=" + requestCode + ", resultCode=" + resultCode + ", hasData=" + (data != null));

        if (requestCode == REQUEST_OPEN_THREAD && resultCode == RESULT_OK) {
            if (isExternal && uniqueId.length() > 0) {
                new FetchCommentsTask().execute(uniqueId);
            } else if (postId != null && postId.trim().length() > 0) {
                new FetchCommentsTask().execute(postId);
            }
            return;
        }

        if (requestCode == REQUEST_PICK_PROFILE_IMAGE && resultCode == RESULT_OK && data != null) {
            selectedProfileUri = data.getData();
            Log.d(TAG, "onActivityResult: selectedProfileUri=" + selectedProfileUri);
            if (selectedProfileUri != null) {
                String targetBase = (isExternal && externalUrl != null && externalUrl.trim().length() > 0)
                        ? externalUrl.trim()
                        : baseUrl.trim();
                if (targetBase.endsWith("/")) {
                    targetBase = targetBase.substring(0, targetBase.length() - 1);
                }

                String uploadEndpoint = targetBase + "/upload-image";
                Log.d(TAG, "onActivityResult: fazendo upload para " + uploadEndpoint);
                UploadTask.uploadProfilePictureAndGetUrl(
                        this,
                        selectedProfileUri,
                        uploadEndpoint,
                        username,
                        tokenSession,
                        new UploadTask.UploadUrlCallback() {
                            @Override
                            public void onSuccess(String imageUrl, String rawResponse) {
                                uploadedProfileUrl = imageUrl != null ? imageUrl.trim() : "";
                                Log.d(TAG, "upload onSuccess: imageUrl=" + uploadedProfileUrl + ", rawResponse=" + rawResponse);
                                if (!uploadedProfileUrl.isEmpty()) {
                                    Toast.makeText(getApplicationContext(), "Imagem anexada ao comentário", Toast.LENGTH_SHORT).show();
                                }
                            }

                            @Override
                            public void onError(String errorMessage) {
                                Log.e(TAG, "upload onError: " + errorMessage);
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
            Bundle extras = intent.getExtras();
            if (extras != null && extras.get("post_id") != null) {
                postId = String.valueOf(extras.get("post_id"));
            }
            isExternal = intent.getBooleanExtra("isExternal", false);
            externalUrl = intent.getStringExtra("externalUrl");
            uniqueId = intent.getStringExtra("uniqueId");
            originalUrl = intent.getStringExtra("originalUrl");
            isGuest = intent.getBooleanExtra("isGuest", false);

            if (externalUrl == null) externalUrl = "";
            if (uniqueId == null) uniqueId = "";
            if (originalUrl == null) originalUrl = "";
        }

        try {
            config cfg = new config();
            String cfgString = cfg.loadCfgAsJson(comments_activity.this, "config.cfg");
            JSONObject jsonCfg = new JSONObject(cfgString);
            JSONObject server = jsonCfg.getJSONObject("SERVER");
            JSONObject fastLogin = jsonCfg.getJSONObject("FAST_LOGIN");
            username = fastLogin.optString("username", "");
            tokenSession = fastLogin.optString("token_session", "");
            baseUrl = server.optString("url", "");
        } catch (JSONException e) {
            Log.e(TAG, "onCreate: erro ao ler config.cfg", e);
        }

        Log.d(TAG, "onCreate: postId=" + postId + ", isExternal=" + isExternal + ", uniqueId=" + uniqueId
                + ", baseUrl=" + baseUrl + ", externalUrl=" + externalUrl + ", username=" + username);

        setContentView(com.LinkaProject.linkaLite.L.v_comments_activity(this));

        lvComments = (ListView) findViewById(R.id.lvComments);
        commentEdt = (EditText) findViewById(R.id.commentEdt);
        layoutComment = (LinearLayout) findViewById(R.id.layoutComment);
        layoutGuest = (LinearLayout) findViewById(R.id.layoutGuest);
        btnSend = (Button) findViewById(R.id.btnSend);
        imgCommentAvatar = (ImageView) findViewById(R.id.imgCommentAvatar);
        commentUsername = (TextView) findViewById(R.id.commentUsername);
        textComment = (TextView) findViewById(R.id.textComment);
        layoutReply = (LinearLayout) findViewById(R.id.layoutReply);
        btnCloseReply = (ImageButton) findViewById(R.id.btnCloseSearch);
        btnImage = (ImageButton) findViewById(R.id.btnImage);

        if (btnImage != null) {
            btnImage.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickProfileImage();
                }
            });
        }

        if (btnCloseReply != null) {
            btnCloseReply.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    clearReplyBox();
                }
            });
        }

        View fixedHeader = findViewById(R.id.postHeader);
        if (fixedHeader != null && lvComments != null) {
            android.view.ViewGroup parent = (android.view.ViewGroup) fixedHeader.getParent();
            if (parent != null) {
                parent.removeView(fixedHeader);
            }
            fixedHeader.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                android.widget.AbsListView.LayoutParams.FILL_PARENT,
                android.widget.AbsListView.LayoutParams.WRAP_CONTENT
            ));
            postHeader = fixedHeader;
            lvComments.addHeaderView(postHeader, null, false);
        }

        setupPostHeader(intent);

        Log.d(TAG, "onCreate: isGuest=" + isGuest);

        if (isGuest && layoutComment != null && layoutGuest != null) {
            layoutComment.setVisibility(View.GONE);
            layoutGuest.setVisibility(View.VISIBLE);
        }

        if (lvComments != null) {
            lvComments.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    Object item = parent.getItemAtPosition(position);
                    if (item instanceof Comment) {
                        openThreadActivity((Comment) item);
                    }
                }
            });
        }

        btnSend.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String textCommentStr = commentEdt.getText().toString().trim();
                Log.d(TAG, "btnSend: clicado | textLen=" + textCommentStr.length() + ", replyToCommentId=" + replyToCommentId);

                if (username == null || username.trim().length() == 0) {
                    Log.w(TAG, "btnSend: bloqueado - username vazio");
                    Toast.makeText(comments_activity.this, "Erro: user not registered!", Toast.LENGTH_SHORT).show();
                    return;
                }

                if (!isExternal && (postId == null || postId.trim().length() == 0)) {
                    Log.w(TAG, "btnSend: bloqueado - postId inválido");
                    Toast.makeText(comments_activity.this, "Erro: ID do Post inválido!", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (isExternal && (uniqueId == null || uniqueId.trim().length() == 0)) {
                    Log.w(TAG, "btnSend: bloqueado - uniqueId inválido");
                    Toast.makeText(comments_activity.this, "Erro: UniqueID federado inválido!", Toast.LENGTH_SHORT).show();
                    return;
                }

                if (textCommentStr.length() == 0) {
                    Log.w(TAG, "btnSend: bloqueado - comentário vazio");
                    Toast.makeText(comments_activity.this, "Escreva um comentário!", Toast.LENGTH_SHORT).show();
                    return;
                }

                try {
                    JSONObject commentJson = new JSONObject();
                    commentJson.put("username", username);
                    commentJson.put("text_comment", textCommentStr);

                    if (replyToCommentId != -1) {
                        commentJson.put("replied_comment", replyToCommentId);
                        commentJson.put("level_comment", 1);
                    } else {
                        commentJson.put("level_comment", 0);
                    }
                    commentJson.put("image", uploadedProfileUrl != null ? uploadedProfileUrl.trim() : "");

                    if (isExternal) {
                        commentJson.put("post_id", uniqueId);
                        commentJson.put("unique_id", uniqueId);
                        commentJson.put("original_url", originalUrl);
                    } else {
                        try {
                            commentJson.put("post_id", Integer.parseInt(postId));
                        } catch (NumberFormatException e) {
                            Log.w(TAG, "btnSend: postId não é int (" + postId + "), enviando como string");
                            commentJson.put("post_id", postId);
                        }
                    }

                    Log.d(TAG, "btnSend: payload=" + commentJson.toString());
                    new SendCommentTask().execute(commentJson.toString());
                } catch (JSONException e) {
                    Log.e(TAG, "btnSend: erro ao criar JSON", e);
                    Toast.makeText(comments_activity.this, "Erro ao criar JSON", Toast.LENGTH_SHORT).show();
                }
            }
        });

        if (isExternal && uniqueId.length() > 0) {
            Log.d(TAG, "onCreate: disparando FetchCommentsTask (externo) com uniqueId=" + uniqueId);
            new FetchCommentsTask().execute(uniqueId);
        } else if (postId != null && postId.trim().length() > 0) {
            Log.d(TAG, "onCreate: disparando FetchCommentsTask (local) com postId=" + postId);
            new FetchCommentsTask().execute(postId);
        } else {
            Log.w(TAG, "onCreate: nenhum postId ou uniqueId válido para buscar comentários");
        }
    }

    private void openThreadActivity(Comment parentComment) {
        if (parentComment == null) return;

        Intent threadIntent = new Intent(comments_activity.this, CommentThreadActivity.class);
        threadIntent.putExtra("post_id", postId);
        threadIntent.putExtra("isExternal", isExternal);
        threadIntent.putExtra("externalUrl", externalUrl);
        threadIntent.putExtra("uniqueId", uniqueId);
        threadIntent.putExtra("originalUrl", originalUrl);
        threadIntent.putExtra("isGuest", isGuest);
        threadIntent.putExtra("parent_comment_id", parentComment.getCommentId());
        threadIntent.putExtra("parent_username", parentComment.getUsername());
        threadIntent.putExtra("parent_text", parentComment.getTextComment());
        threadIntent.putExtra("parent_image", parentComment.getImage());
        threadIntent.putExtra("parent_reply_count", parentComment.getReplyCount());
        threadIntent.putExtra("comments_json", lastCommentsJson);
        startActivityForResult(threadIntent, REQUEST_OPEN_THREAD);
    }

    private void showReplyBox(Comment comment) {
        if (comment == null) return;
        replyToCommentId = comment.getCommentId();
        Log.d(TAG, "showReplyBox: respondendo ao commentId=" + replyToCommentId + " (@" + comment.getUsername() + ")");

        String rawUser = comment.getUsername();
        String formattedUser = (rawUser != null && rawUser.startsWith("@"))
                ? rawUser
                : "@" + (rawUser != null ? rawUser : "Anonimo");

        if (commentUsername != null) {
            commentUsername.setText(formattedUser);
        }
        if (textComment != null) {
            textComment.setText(comment.getTextComment());
        }
        if (imgCommentAvatar != null && imageLoader != null) {
            imgCommentAvatar.setImageResource(R.drawable.account);
            if (!isExternal) {
                imageLoader.viewProfilePicture(comments_activity.this, rawUser, imgCommentAvatar);
            } else {
                String avatarUrl = externalUrl + "/profile-picture?username=" + rawUser;
                imageLoader.LoadImageUrl(avatarUrl, imgCommentAvatar);
            }
        }
        if (layoutReply != null) {
            layoutReply.setVisibility(View.VISIBLE);
        }
        if (commentEdt != null) {
            commentEdt.requestFocus();
        }
    }

    private void clearReplyBox() {
        Log.d(TAG, "clearReplyBox: limpando resposta ativa (era " + replyToCommentId + ")");
        replyToCommentId = -1;
        if (layoutReply != null) {
            layoutReply.setVisibility(View.GONE);
        }
        if (commentUsername != null) {
            commentUsername.setText("");
        }
        if (textComment != null) {
            textComment.setText("");
        }
        if (imgCommentAvatar != null) {
            imgCommentAvatar.setImageResource(R.drawable.account);
        }
    }

    private void setupPostHeader(Intent intent) {
        if (postHeader == null) {
            Log.w(TAG, "setupPostHeader: postHeader é null");
            return;
        }

        postUsername = (TextView) postHeader.findViewById(R.id.postUsername);
        txtCommunity = (TextView) postHeader.findViewById(R.id.txtCommunity);
        postDate = (TextView) postHeader.findViewById(R.id.postDate);
        postText = (TextView) postHeader.findViewById(R.id.postText);
        txtCommentCount = (TextView) postHeader.findViewById(R.id.txtCommentCount);
        postAvatar = (ImageView) postHeader.findViewById(R.id.postAvatar);
        containerMedia = postHeader.findViewById(R.id.containerMedia);
        imgPost = (ImageView) postHeader.findViewById(R.id.imgPost);
        ImageButton btnComments = (ImageButton) postHeader.findViewById(R.id.btnComments);
        Button btnPostOptions = (Button) postHeader.findViewById(R.id.btnPostOptions);
        if (btnComments != null) btnComments.setEnabled(false);
        if (btnPostOptions != null) btnPostOptions.setVisibility(View.GONE);
        String urlImage = "";
        if (intent != null) {
            String author = intent.getStringExtra("post_author");
            String date = intent.getStringExtra("post_date");
            String content = intent.getStringExtra("post_text");
            String community = intent.getStringExtra("post_community");
            int commentCount = intent.getIntExtra("comment_count", 0);
            String avatarUrl = intent.getStringExtra("avatar_url");
            if (content != null) {
                int idx = content.indexOf("[IMAGE]");
                if (idx != -1) {
                    urlImage = content.substring(idx + "[IMAGE]".length()).trim();
                    content = content.substring(0, idx).trim();
                }
            }
            if (!urlImage.equals("") && imgPost != null) {
                if (containerMedia != null) {
                    int maxPx = (int) (180 * getResources().getDisplayMetrics().density);
                    ViewGroup.LayoutParams lp = containerMedia.getLayoutParams();
                    lp.height = maxPx;
                    containerMedia.setLayoutParams(lp);
                    containerMedia.setVisibility(View.VISIBLE);
                }
                imgPost.setVisibility(View.VISIBLE);
                imageLoader.LoadImageUrl(urlImage, imgPost);
            }
            if (avatarUrl == null) avatarUrl = "";
            if (!avatarUrl.equals("")) {
                imageLoader.LoadImageUrl(avatarUrl, postAvatar);
            }
            if (postUsername != null) {
                postUsername.setText(author != null ? author : "");
            }
            if (postDate != null) {
                if (date != null && date.trim().length() > 0) {
                    postDate.setText(date);
                    postDate.setVisibility(View.VISIBLE);
                } else {
                    postDate.setVisibility(View.GONE);
                }
            }
            if (postText != null) {
                if (content != null && content.trim().length() > 0) {
                    postText.setText(content);
                    postText.setVisibility(View.VISIBLE);
                } else {
                    postText.setVisibility(View.GONE);
                }
            }
            if (txtCommunity != null) {
                if (community != null && community.trim().length() > 0) {
                    txtCommunity.setText(" > " + community);
                    txtCommunity.setVisibility(View.VISIBLE);
                } else {
                    txtCommunity.setVisibility(View.GONE);
                }
            }
            if (txtCommentCount != null) {
                txtCommentCount.setText(String.valueOf(commentCount));
            }
        }
    }

    private class SendCommentTask extends AsyncTask<String, Void, String> {
        @Override
        protected String doInBackground(String... params) {
            try {
                String jsonPayload = params[0];
                JSONObject commentJson = new JSONObject(jsonPayload);

                String targetUrl = isExternal ? externalUrl : baseUrl;
                if (targetUrl.endsWith("/")) {
                    targetUrl = targetUrl.substring(0, targetUrl.length() - 1);
                }

                String endpoint = "/comments";
                String fullUrl = targetUrl + endpoint;
                Log.d(TAG, "SendCommentTask: POST " + fullUrl);

                String res = request.requestHTTP(fullUrl, "post", commentJson, comments_activity.this);
                Log.d(TAG, "SendCommentTask: resposta=" + res);
                return res;
            } catch (Exception e) {
                Log.e(TAG, "SendCommentTask: erro ao enviar comentário", e);
                return null;
            }
        }

        @Override
        protected void onPostExecute(String response) {
            Log.d(TAG, "SendCommentTask onPostExecute: response=" + response);
            if (response != null && (response.contains("sucess") || response.contains("success"))) {
                commentEdt.setText("");
                uploadedProfileUrl = "";
                clearReplyBox();
                Toast.makeText(comments_activity.this, "Commented with sucess!", Toast.LENGTH_SHORT).show();

                String target = isExternal ? uniqueId : postId;
                Log.d(TAG, "SendCommentTask: recarregando comentários para target=" + target);
                new FetchCommentsTask().execute(target);
            } else {
                Log.e(TAG, "SendCommentTask: falha no envio. Resposta inesperada ou nula: " + response);
                Toast.makeText(comments_activity.this, "Erro in comment send", Toast.LENGTH_LONG).show();
            }
        }
    }

    private static class ParsedCommentItem {
        final Comment comment;
        final int level;
        final int repliedTo;

        ParsedCommentItem(Comment comment, int level, int repliedTo) {
            this.comment = comment;
            this.level = level;
            this.repliedTo = repliedTo;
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
            Log.w(TAG, "parseIntSafe: chave '" + key + "' não é int: '" + s + "'");
            return fallback;
        }
    }

    private List<ParsedCommentItem> parseAllComments(String jsonResponse) {
        List<ParsedCommentItem> allItems = new ArrayList<ParsedCommentItem>();
        repliesByParentId.clear();

        try {
            if (jsonResponse == null || jsonResponse.trim().length() == 0) {
                Log.w(TAG, "parseAllComments: jsonResponse vazio ou nulo");
                return allItems;
            }

            String trimmed = jsonResponse.trim();
            Log.d(TAG, "parseAllComments: tamanho=" + trimmed.length() + ", preview="
                    + trimmed.substring(0, Math.min(trimmed.length(), 300)));
            JSONArray commentsArray = null;

            if (trimmed.startsWith("{")) {
                JSONObject rootObject = new JSONObject(trimmed);
                if (rootObject.has("comments")) {
                    commentsArray = rootObject.getJSONArray("comments");
                } else {
                    Log.w(TAG, "parseAllComments: JSON objeto sem chave 'comments': " + trimmed);
                }
            } else if (trimmed.startsWith("[")) {
                commentsArray = new JSONArray(trimmed);
            } else {
                Log.w(TAG, "parseAllComments: resposta não é JSON ({ ou [): " + trimmed);
            }

            if (commentsArray != null) {
                Log.d(TAG, "parseAllComments: commentsArray.length()=" + commentsArray.length());
                for (int i = 0; i < commentsArray.length(); i++) {
                    JSONObject commentObj = commentsArray.getJSONObject(i);

                    int commentId = parseIntSafe(commentObj, "comment_id", -1);
                    if (commentId == -1) {
                        commentId = parseIntSafe(commentObj, "id", i);
                    }
                    String image = commentObj.optString("image", "");
                    String commentUsername = commentObj.optString("username", "Anonimo");
                    String textCommentStr = commentObj.optString("text_comment", "");
                    int rawLevel = parseIntSafe(commentObj, "level_comment", 0);
                    int repliedTo = parseIntSafe(commentObj, "replied_comment", -1);

                    int effectiveLevel = (repliedTo > 0 || rawLevel > 0) ? 1 : 0;

                    if (textCommentStr == null || textCommentStr.trim().length() == 0) {
                        textCommentStr = "[No content]";
                    } else if (textCommentStr.contains("<") && textCommentStr.contains(">")) {
                        textCommentStr = android.text.Html.fromHtml(textCommentStr).toString().trim();
                    }

                    Comment comment = new Comment(commentId, 0, commentUsername, textCommentStr, image);
                    allItems.add(new ParsedCommentItem(comment, effectiveLevel, repliedTo));

                    if (repliedTo > 0) {
                        List<Comment> list = repliesByParentId.get(repliedTo);
                        if (list == null) {
                            list = new ArrayList<Comment>();
                            repliesByParentId.put(repliedTo, list);
                        }
                        list.add(comment);
                    }
                }

                for (int i = 0; i < allItems.size(); i++) {
                    ParsedCommentItem item = allItems.get(i);
                    List<Comment> list = repliesByParentId.get(item.comment.getCommentId());
                    item.comment.setReplyCount(list != null ? list.size() : 0);
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "parseAllComments: JSONException ao parsear comentários", e);
        }

        Log.d(TAG, "parseAllComments: totalParsed=" + allItems.size() + ", parentGroups=" + repliesByParentId.size());
        return allItems;
    }

    public List<Comment> parseCommentsResponse(String jsonResponse) {
        List<ParsedCommentItem> allItems = parseAllComments(jsonResponse);
        List<Comment> rootComments = new ArrayList<Comment>();

        for (int i = 0; i < allItems.size(); i++) {
            ParsedCommentItem item = allItems.get(i);
            if (item.level <= 0 && item.repliedTo <= 0) {
                rootComments.add(item.comment);
            }
        }
        return rootComments;
    }

    public void popularLista(String jsonResult) {
        Log.d(TAG, "popularLista: iniciando");
        lastCommentsJson = jsonResult != null ? jsonResult : "";
        List<ParsedCommentItem> allItems = parseAllComments(jsonResult);
        List<Comment> rootComments = new ArrayList<Comment>();

        for (int i = 0; i < allItems.size(); i++) {
            ParsedCommentItem item = allItems.get(i);
            if (item.level <= 0 && item.repliedTo <= 0) {
                rootComments.add(item.comment);
            }
        }

        currentRootComments = rootComments;
        Log.d(TAG, "popularLista: rootComments=" + rootComments.size() + ", replies=" + (allItems.size() - rootComments.size()));

        if (txtCommentCount != null) {
            txtCommentCount.setText(String.valueOf(allItems.size()));
        }

        CommentAdapter adapter = new CommentAdapter(
            comments_activity.this,
            rootComments,
            isExternal,
            externalUrl,
            new CommentAdapter.OnCommentActionListener() {
                @Override
                public void onReplyClick(Comment comment, int position) {
                    showReplyBox(comment);
                }

                @Override
                public void onCommentsClick(Comment comment, int position) {
                    openThreadActivity(comment);
                }
            }
        );

        if (lvComments != null) {
            lvComments.setAdapter(adapter);
            Log.d(TAG, "popularLista: adapter setado no lvComments");
        } else {
            Log.w(TAG, "popularLista: lvComments é null");
        }
    }

    private class FetchCommentsTask extends AsyncTask<String, Void, String> {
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
                        Log.w(TAG, "FetchCommentsTask: targetPostId não é int (" + targetPostId + "), enviando como string");
                        jsonComment.put("post_id", targetPostId);
                    }
                }

                String targetUrl = isExternal ? externalUrl : baseUrl;
                if (targetUrl.endsWith("/")) {
                    targetUrl = targetUrl.substring(0, targetUrl.length() - 1);
                }

                String endpoint = "/view-comments";
                String fullUrl = targetUrl + endpoint;
                Log.d(TAG, "FetchCommentsTask: POST " + fullUrl + " | payload=" + jsonComment.toString());

                String res = request.requestHTTP(fullUrl, "post", jsonComment, comments_activity.this);
                Log.d(TAG, "FetchCommentsTask: respostaLength=" + (res != null ? res.length() : -1));
                return res;
            } catch (Exception e) {
                Log.e(TAG, "FetchCommentsTask: erro em doInBackground", e);
            }
            return "";
        }

        @Override
        protected void onPostExecute(String result) {
            if (result != null && result.trim().length() > 0) {
                popularLista(result);
            } else {
                Log.e(TAG, "FetchCommentsTask onPostExecute: resposta vazia ou nula -> Toast 'Erro ao carregar comentários'");
                Toast.makeText(comments_activity.this, "Erro ao carregar comentários", Toast.LENGTH_SHORT).show();
            }
        }
    }
}