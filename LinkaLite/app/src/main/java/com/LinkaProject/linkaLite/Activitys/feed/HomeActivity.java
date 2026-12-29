package com.LinkaProject.linkaLite;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.app.ActivityGroup;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.content.Intent;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.RelativeLayout;
import android.widget.Spinner;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.view.animation.ScaleAnimation;
import android.view.animation.TranslateAnimation;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.widget.Toast;
import android.graphics.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import android.graphics.drawable.BitmapDrawable;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class HomeActivity extends ActivityGroup {

    private static final int REQUEST_NEW_POST = 1001;
    private static final int MAX_AVATAR_CACHE_ENTRIES = 60;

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

    private static ProportionalVideoView currentPlayingVideo = null;
    private static View currentPlayButton = null;
    private static View currentThumbnail = null;

    private static void stopActiveVideo() {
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

    public void personalizeTimeline(View view) {
        startActivity(new Intent(HomeActivity.this, MainEditTimeline.class));
    }

    private ImageButton btnHamburger, btnTopChat, navHome, navCommunities, btnNotifications, btnProfile, fabNewPost, btnTopSearch;
    private Button btnClose, btnLogin;
    private HorizontalScrollView scrollViewPages;
    private LinearLayout searchContainer;
    private int screenWidth;
    private int currentPage = 0;
    private String[] pageTitles = new String[]{"Timeline", "Chat"};
    private String url = "";
    private ListView listViewTimeline;
    private PostAdapter adapterTimeline;
    private ArrayList<JSONObject> postsTimeline = new ArrayList<JSONObject>();
    private String actualTab = "";
    private View footerTimeline, topHeaderContainer;
    private JSONArray tags = new JSONArray();
    private boolean isGuest = false;
    private ScheduledExecutorService scheduler, schedulerNotifications, schedulerFeedPolling;
    private SimpleDrawerLayout drawerLayout;
    private ImageView logo;
    private int feedPageTimeline = 1;
    private boolean isLoading = false;
    private String actualFeed = "Linka";
    private int lastValidSpinnerPos = 0;
    private boolean hasMoreTimeline = true;
    private Spinner spinnerFeeds;
    private String username = "";
    private String tokenSession = "";
    private boolean isHeaderVisible = true;
    private boolean isHeaderAnimating = false;
    private int lastFirstVisibleItem = 0;
    private int lastTop = 0;
    private int lastShownNotifCount = 0;
    private int lastShownDmCount = 0;

    private String getNormalizedBaseUrl() {
        String baseUrl = (url != null && url.trim().length() > 0)
                ? url.trim()
                : "http://linkaProject.pythonanywhere.com";
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        isGuest = getIntent().getBooleanExtra("isGuest", false);
        loadConfigCredentials();
        setupFeedSpinner();

        topHeaderContainer = findViewById(R.id.topHeaderContainer);
        Display display = getWindowManager().getDefaultDisplay();
        screenWidth = display.getWidth();

        setupHeaderAndLogo();
        setupPagesAndDrawer();
        setupBottomAndTopActions();
        setupTimelineListView();

        refreshFeed();
        updateNavSelection();
        startBackgroundSchedulers();
    }

    @Override
    public void onBackPressed() {
        if (drawerLayout != null && drawerLayout.isDrawerOpen()) {
            drawerLayout.closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    private void loadConfigCredentials() {
        try {
            config cfg = new config();
            JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(HomeActivity.this, "config.cfg"));
            JSONObject fastLogin = jsonCfg.optJSONObject("FAST_LOGIN");
            if (fastLogin != null) {
                username = fastLogin.optString("username", "");
                tokenSession = fastLogin.optString("token_session", "");
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
    }

    private void setupFeedSpinner() {
        List<String> redesList = new ArrayList<String>(Arrays.asList("Linka >", "Timeline", "Friends >", "+ New Feed"));
        DatabaseHelper dbHelper = new DatabaseHelper(this);
        SQLiteDatabase db = null;
        Cursor cursor = null;
        try {
            db = dbHelper.getReadableDatabase();
            cursor = db.rawQuery("SELECT name FROM feeds", null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameColIdx = cursor.getColumnIndexOrThrow("name");
                do {
                    redesList.add(cursor.getString(nameColIdx));
                } while (cursor.moveToNext());
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (cursor != null) cursor.close();
            if (db != null) db.close();
        }

        spinnerFeeds = (Spinner) findViewById(R.id.spinner_feeds);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, R.layout.spinner_item_top, redesList.toArray(new String[0]));
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerFeeds.setAdapter(adapter);

        spinnerFeeds.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String newFeed = parent.getItemAtPosition(position).toString().replace(">", "").trim();
                if ("+ New Feed".equalsIgnoreCase(newFeed)) {
                    spinnerFeeds.setSelection(lastValidSpinnerPos);
                    startActivity(new Intent(HomeActivity.this, MainEditTimeline.class));
                    return;
                }
                lastValidSpinnerPos = position;
                if (currentPage != 0) scrollToPage(0);
                if (!newFeed.equalsIgnoreCase(actualFeed)) {
                    stopActiveVideo();
                    actualFeed = newFeed;
                    postsTimeline.clear();
                    feedPageTimeline = 1;
                    hasMoreTimeline = true;
                    if (adapterTimeline != null) adapterTimeline.notifyDataSetChanged();
                    refreshFeed();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setupHeaderAndLogo() {
        logo = (ImageView) findViewById(R.id.logo);
        if (logo != null) {
            if (logo.getDrawable() instanceof BitmapDrawable) {
                BitmapDrawable logoDrawable = (BitmapDrawable) logo.getDrawable();
                logoDrawable.setAntiAlias(true);
                logoDrawable.setFilterBitmap(true);
            }
            logo.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (currentPage != 0) scrollToPage(0);
                    else if (listViewTimeline != null) listViewTimeline.setSelection(0);
                    refreshFeed();
                    UIAnimationHelper.rotateWithWeight((ImageView) v);
                }
            });
            UIAnimationHelper.rotateWithWeight(logo);
        }
    }

    private void setupPagesAndDrawer() {
        scrollViewPages = (HorizontalScrollView) findViewById(R.id.scrollViewPages);
        if (scrollViewPages != null) {
            scrollViewPages.setHorizontalFadingEdgeEnabled(false);
        }
        setPageWidth(R.id.pageTimeline);
        setPageWidth(R.id.pageChat);

        drawerLayout = (SimpleDrawerLayout) findViewById(R.id.drawerLayout);
        setupDrawerMenu();

        btnHamburger = (ImageButton) findViewById(R.id.btnHamburger);
        if (btnHamburger != null) {
            btnHamburger.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (drawerLayout != null) drawerLayout.openDrawer();
                }
            });
        }

        if (scrollViewPages != null) {
            scrollViewPages.setOnTouchListener(new View.OnTouchListener() {
                private float startX, startY;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            startX = event.getRawX();
                            startY = event.getRawY();
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            float deltaX = startX - event.getRawX();
                            float deltaY = startY - event.getRawY();
                            if (Math.abs(deltaX) > Math.abs(deltaY) && Math.abs(deltaX) > 40) {
                                if (deltaX > 0 && currentPage < pageTitles.length - 1) currentPage++;
                                else if (deltaX < 0 && currentPage > 0) currentPage--;
                            } else {
                                currentPage = Math.max(0, Math.min(pageTitles.length - 1, (scrollViewPages.getScrollX() + (screenWidth / 2)) / screenWidth));
                            }
                            scrollToPage(currentPage);
                            return true;
                    }
                    return false;
                }
            });
        }

        LinearLayout layoutGuest = (LinearLayout) findViewById(R.id.layoutGuest);
        if (isGuest && layoutGuest != null) layoutGuest.setVisibility(View.VISIBLE);

        btnClose = (Button) findViewById(R.id.btnClose);
        if (btnClose != null) {
            btnClose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (layoutGuest != null) layoutGuest.setVisibility(View.GONE);
                }
            });
        }

        btnLogin = (Button) findViewById(R.id.btnLogin);
        if (btnLogin != null) {
            btnLogin.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(HomeActivity.this, LoginActivity.class));
                }
            });
        }
    }

    private void setupBottomAndTopActions() {
        btnTopChat = (ImageButton) findViewById(R.id.btnTopChat);
        if (btnTopChat != null) {
            btnTopChat.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    scrollToPage(currentPage == 0 ? 1 : 0);
                }
            });
        }

        navHome = (ImageButton) findViewById(R.id.navHome);
        navCommunities = (ImageButton) findViewById(R.id.navCommunities);
        fabNewPost = (ImageButton) findViewById(R.id.fabNewPost);
        btnNotifications = (ImageButton) findViewById(R.id.btnNotifications);
        btnProfile = (ImageButton) findViewById(R.id.btnProfile);
        btnTopSearch = (ImageButton) findViewById(R.id.btnTopSearch);
        searchContainer = (LinearLayout) findViewById(R.id.searchContainer);

        if (btnTopSearch != null && searchContainer != null) {
            btnTopSearch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    searchContainer.setVisibility(View.VISIBLE);
                }
            });
        }

        if (navHome != null) {
            navHome.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (currentPage != 0) scrollToPage(0);
                    else if (listViewTimeline != null && listViewTimeline.getFirstVisiblePosition() > 0) listViewTimeline.setSelection(0);
                    else refreshFeed();
                }
            });
        }

        if (navCommunities != null) {
            navCommunities.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stopActiveVideo();
                    startActivity(new Intent(HomeActivity.this, CommunityIndex.class));
                }
            });
        }

        if (fabNewPost != null) {
            fabNewPost.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent postIntent = new Intent(HomeActivity.this, newPost.class);
                    postIntent.putExtra("isGuest", isGuest);
                    startActivityForResult(postIntent, REQUEST_NEW_POST);
                }
            });
        }

        if (btnNotifications != null) {
            btnNotifications.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stopActiveVideo();
                    LinearLayout bubble = (LinearLayout) findViewById(R.id.bubbleNotifContainer);
                    if (bubble != null) bubble.setVisibility(View.GONE);
                    startActivity(new Intent(HomeActivity.this, InboxActivity.class));
                }
            });
        }

        if (btnProfile != null) {
            btnProfile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stopActiveVideo();
                    startActivity(new Intent(HomeActivity.this, profile.class));
                }
            });
        }
    }

    private void setupTimelineListView() {
        listViewTimeline = (ListView) findViewById(R.id.listViewTimeline);
        if (listViewTimeline == null) return;

        listViewTimeline.setVerticalFadingEdgeEnabled(false);
        listViewTimeline.setScrollingCacheEnabled(true);
        listViewTimeline.setAnimationCacheEnabled(true);
        listViewTimeline.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                int dataCount = totalItemCount - listViewTimeline.getFooterViewsCount();
                if (!isLoading && hasMoreTimeline && dataCount > 0 && (firstVisibleItem + visibleItemCount >= totalItemCount - 1)) {
                    feedPageTimeline++;
                    loadFeedForTab("Timeline", false, feedPageTimeline);
                }

                View firstChild = view.getChildAt(0);
                int currentTop = (firstChild == null) ? 0 : firstChild.getTop();
                if (firstVisibleItem == 0 && currentTop >= 0) {
                    showHeaderBar();
                } else if (firstVisibleItem > lastFirstVisibleItem || currentTop - lastTop < -25) {
                    hideHeaderBar();
                } else if (firstVisibleItem < lastFirstVisibleItem || currentTop - lastTop > 25) {
                    showHeaderBar();
                }
                lastFirstVisibleItem = firstVisibleItem;
                lastTop = currentTop;
            }
        });

        LayoutInflater inflater = (LayoutInflater) getSystemService(Context.LAYOUT_INFLATER_SERVICE);
        footerTimeline = inflater.inflate(R.layout.footer_federations, null);
        listViewTimeline.addFooterView(footerTimeline);
        adapterTimeline = new PostAdapter(this, postsTimeline);
        listViewTimeline.setAdapter(adapterTimeline);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_NEW_POST && resultCode == RESULT_OK) {
            if (listViewTimeline != null) listViewTimeline.setSelection(0);
            refreshFeed();
        }
    }

    private static class BubbleBackgroundDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean pointUp;

        public BubbleBackgroundDrawable(boolean pointUp) {
            this.pointUp = pointUp;
            paint.setColor(Color.parseColor("#FF4B4B"));
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width(), h = b.height(), arrowH = 10f, arrowHalfW = 9f, radius = 12f, cx = w / 2f;
            Path path = new Path();
            if (pointUp) {
                path.addRoundRect(new RectF(0, arrowH, w, h), radius, radius, Path.Direction.CW);
                path.moveTo(cx - arrowHalfW, arrowH + 1f);
                path.lineTo(cx, 0f);
                path.lineTo(cx + arrowHalfW, arrowH + 1f);
            } else {
                path.addRoundRect(new RectF(0, 0, w, h - arrowH), radius, radius, Path.Direction.CW);
                path.moveTo(cx - arrowHalfW, h - arrowH - 1f);
                path.lineTo(cx, h);
                path.lineTo(cx + arrowHalfW, h - arrowH - 1f);
            }
            path.close();
            canvas.drawPath(path, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static class WhiteBadgeIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean isMessage;

        public WhiteBadgeIconDrawable(boolean isMessage) {
            this.isMessage = isMessage;
            paint.setColor(Color.WHITE);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            if (isMessage) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(2f, w * 0.11f));
                canvas.drawRoundRect(new RectF(w * 0.08f, h * 0.20f, w * 0.92f, h * 0.80f), 2f, 2f, paint);
                Path flap = new Path();
                flap.moveTo(w * 0.08f, h * 0.20f + 1f);
                flap.lineTo(w * 0.50f, h * 0.54f);
                flap.lineTo(w * 0.92f, h * 0.20f + 1f);
                canvas.drawPath(flap, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(w * 0.50f, h * 0.30f, w * 0.21f, paint);
                Path body = new Path();
                body.addRoundRect(new RectF(w * 0.16f, h * 0.56f, w * 0.84f, h * 0.94f),
                        new float[]{w * 0.30f, h * 0.26f, w * 0.30f, h * 0.26f, 3f, 3f, 3f, 3f}, Path.Direction.CW);
                canvas.drawPath(body, paint);
            }
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    public void showNotificationBubble(int count, final boolean isDirectMessage) {
        final LinearLayout bubble = (LinearLayout) findViewById(R.id.bubbleNotifContainer);
        TextView txtCount = (TextView) findViewById(R.id.txtBubbleCount);
        ImageView imgIcon = (ImageView) findViewById(R.id.imgBubbleIcon);
        if (bubble == null || txtCount == null || count <= 0) return;

        txtCount.setText(String.valueOf(count));
        if (imgIcon != null) imgIcon.setImageDrawable(new WhiteBadgeIconDrawable(isDirectMessage));

        RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) bubble.getLayoutParams();
        if (isDirectMessage) {
            lp.addRule(RelativeLayout.ABOVE, 0);
            lp.addRule(RelativeLayout.BELOW, R.id.topHeaderContainer);
            lp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT, RelativeLayout.TRUE);
            lp.setMargins(0, 2, 10, 0);
            bubble.setBackgroundDrawable(new BubbleBackgroundDrawable(true));
            bubble.setPadding(16, 18, 16, 10);
        } else {
            int btnWidth = screenWidth / 5;
            int rightOffset = Math.max(12, btnWidth + (btnWidth / 2) - 34);
            lp.addRule(RelativeLayout.BELOW, 0);
            lp.addRule(RelativeLayout.ABOVE, R.id.bottomBarContainer);
            lp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT, RelativeLayout.TRUE);
            lp.setMargins(0, 0, rightOffset, 4);
            bubble.setBackgroundDrawable(new BubbleBackgroundDrawable(false));
            bubble.setPadding(16, 10, 16, 18);
        }
        bubble.setLayoutParams(lp);
        bubble.setVisibility(View.VISIBLE);
        bubble.bringToFront();

        ScaleAnimation popIn = new ScaleAnimation(0.4f, 1.0f, 0.4f, 1.0f,
                Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, isDirectMessage ? 0.0f : 1.0f);
        popIn.setDuration(220);
        bubble.startAnimation(popIn);

        bubble.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                bubble.setVisibility(View.GONE);
                if (isDirectMessage) scrollToPage(1);
                else startActivity(new Intent(HomeActivity.this, InboxActivity.class));
            }
        });

        bubble.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (bubble.getVisibility() == View.VISIBLE) {
                    AlphaAnimation fadeOut = new AlphaAnimation(1.0f, 0.0f);
                    fadeOut.setDuration(300);
                    fadeOut.setAnimationListener(new Animation.AnimationListener() {
                        @Override public void onAnimationStart(Animation animation) {}
                        @Override public void onAnimationRepeat(Animation animation) {}
                        @Override public void onAnimationEnd(Animation animation) { bubble.setVisibility(View.GONE); }
                    });
                    bubble.startAnimation(fadeOut);
                }
            }
        }, 5500);
    }

    private void checkUnreadBadges() {
        if (isGuest || username == null || username.length() == 0) return;
        try {
            String baseUrl = getNormalizedBaseUrl();
            JSONObject payload = new JSONObject();
            payload.put("username", username);
            payload.put("token_session", tokenSession);

            int unreadNotifs = 0;
            String resNotif = requestHTTP(baseUrl + "/notifications", "POST", payload);
            if (resNotif != null && resNotif.trim().startsWith("[")) {
                JSONArray arr = new JSONArray(resNotif.trim());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null && !item.optBoolean("read", false) && !item.optBoolean("is_read", false)) unreadNotifs++;
                }
            } else if (resNotif != null && resNotif.trim().startsWith("{")) {
                JSONObject obj = new JSONObject(resNotif.trim());
                unreadNotifs = obj.optInt("unread_count", obj.optInt("count", 0));
            }

            int unreadDms = 0;
            String resDm = requestHTTP(baseUrl + "/unread-messages", "POST", payload);
            if (resDm != null && resDm.trim().startsWith("{")) {
                unreadDms = new JSONObject(resDm.trim()).optInt("unread_count", new JSONObject(resDm.trim()).optInt("count", 0));
            } else if (resDm != null && resDm.trim().startsWith("[")) {
                unreadDms = new JSONArray(resDm.trim()).length();
            }

            final int finalNotifs = unreadNotifs;
            final int finalDms = unreadDms;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (finalDms > 0 && finalDms != lastShownDmCount) {
                        lastShownDmCount = finalDms;
                        showNotificationBubble(finalDms, true);
                    } else if (finalNotifs > 0 && finalNotifs != lastShownNotifCount) {
                        lastShownNotifCount = finalNotifs;
                        showNotificationBubble(finalNotifs, false);
                    }
                    if (finalDms == 0) lastShownDmCount = 0;
                    if (finalNotifs == 0) lastShownNotifCount = 0;
                }
            });
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void updateNavSelection() {
        if (navHome != null) navHome.setBackgroundColor(currentPage == 0 ? Color.parseColor("#2A2A2A") : Color.TRANSPARENT);
        if (btnTopChat != null) btnTopChat.setBackgroundColor(currentPage == 1 ? Color.parseColor("#2A2A2A") : Color.TRANSPARENT);
    }

    private void startBackgroundSchedulers() {
        if (schedulerNotifications == null || schedulerNotifications.isShutdown()) {
            schedulerNotifications = Executors.newSingleThreadScheduledExecutor();
            schedulerNotifications.scheduleAtFixedRate(new Runnable() {
                @Override
                public void run() {
                    checkUnreadBadges();
                }
            }, 15, 60, TimeUnit.SECONDS);
        }

        if (scheduler == null || scheduler.isShutdown()) {
            scheduler = Executors.newSingleThreadScheduledExecutor();
            scheduler.scheduleAtFixedRate(new Runnable() {
                @Override
                public void run() {
                    try {
                        config cfg = new config();
                        JSONObject jsonCfg = new JSONObject(cfg.loadCfgAsJson(HomeActivity.this, "config.cfg"));
                        tokenManager.valideToken(
                                jsonCfg.getJSONObject("FAST_LOGIN").getString("token_session"),
                                jsonCfg.getJSONObject("SERVER").getString("url"),
                                HomeActivity.this
                        );
                    } catch (JSONException e) {
                        e.printStackTrace();
                    }
                }
            }, 0, 3, TimeUnit.MINUTES);
        }

        if (schedulerFeedPolling == null || schedulerFeedPolling.isShutdown()) {
            schedulerFeedPolling = Executors.newSingleThreadScheduledExecutor();
            schedulerFeedPolling.scheduleAtFixedRate(new Runnable() {
                @Override
                public void run() {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() { checkNewPosts(); }
                    });
                }
            }, 60, 60, TimeUnit.SECONDS);
        }
    }

    private void stopBackgroundSchedulers() {
        if (scheduler != null && !scheduler.isShutdown()) { scheduler.shutdownNow(); scheduler = null; }
        if (schedulerNotifications != null && !schedulerNotifications.isShutdown()) { schedulerNotifications.shutdownNow(); schedulerNotifications = null; }
        if (schedulerFeedPolling != null && !schedulerFeedPolling.isShutdown()) { schedulerFeedPolling.shutdownNow(); schedulerFeedPolling = null; }
    }

    private void hideHeaderBar() {
        if (!isHeaderVisible || isHeaderAnimating || topHeaderContainer == null) return;
        TranslateAnimation anim = new TranslateAnimation(0, 0, 0, -topHeaderContainer.getHeight());
        anim.setDuration(180);
        anim.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation animation) { isHeaderAnimating = true; }
            @Override public void onAnimationEnd(Animation animation) {
                topHeaderContainer.setVisibility(View.GONE);
                isHeaderVisible = false;
                isHeaderAnimating = false;
            }
            @Override public void onAnimationRepeat(Animation animation) {}
        });
        topHeaderContainer.startAnimation(anim);
    }

    private void showHeaderBar() {
        if (isHeaderVisible || isHeaderAnimating || topHeaderContainer == null) return;
        topHeaderContainer.setVisibility(View.VISIBLE);
        TranslateAnimation anim = new TranslateAnimation(0, 0, -topHeaderContainer.getHeight(), 0);
        anim.setDuration(180);
        anim.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation animation) { isHeaderAnimating = true; }
            @Override public void onAnimationEnd(Animation animation) {
                isHeaderVisible = true;
                isHeaderAnimating = false;
            }
            @Override public void onAnimationRepeat(Animation animation) {}
        });
        topHeaderContainer.startAnimation(anim);
    }

    private void setupDrawerMenu() {
        LinearLayout drawerHeader = (LinearLayout) findViewById(R.id.drawerHeader);
        ImageView imgProfile = (ImageView) findViewById(R.id.imgProfile);
        TextView txtDisplayName = (TextView) findViewById(R.id.txtDisplayName);
        TextView txtUsername = (TextView) findViewById(R.id.txtUsername);
        View btnDrawerFavorites = findViewById(R.id.btnDrawerFavorites);
        View btnDrawerEditTimeline = findViewById(R.id.btnDrawerEditTimeline);
        View btnDrawerOptions = findViewById(R.id.btnDrawerOptions);
        View btnDrawerLogout = findViewById(R.id.btnDrawerLogout);
        String currentUsername = "user";

        if (btnDrawerOptions != null) {
            btnDrawerOptions.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (drawerLayout != null) drawerLayout.closeDrawer();
                    startActivity(new Intent(HomeActivity.this, optionActivity.class));
                }
            });
        }
        if (btnDrawerEditTimeline != null) {
            btnDrawerEditTimeline.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (drawerLayout != null) drawerLayout.closeDrawer();
                    startActivity(new Intent(HomeActivity.this, MainEditTimeline.class));
                }
            });
        }

        try {
            config cfg = new config();
            String rawCfg = cfg.loadCfgAsJson(HomeActivity.this, "config.cfg");
            if (rawCfg != null && rawCfg.length() > 0) {
                JSONObject userObj = new JSONObject(rawCfg).optJSONObject("FAST_LOGIN");
                if (userObj != null) {
                    currentUsername = userObj.optString("username", "user");
                    if (txtUsername != null) txtUsername.setText("@" + currentUsername);
                    if (txtDisplayName != null) txtDisplayName.setText(currentUsername);
                    if (imgProfile != null) new ImageLoader().viewProfilePicture(HomeActivity.this, currentUsername, imgProfile);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        final String finalUsername = currentUsername;
        if (drawerHeader != null) {
            drawerHeader.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (drawerLayout != null) drawerLayout.closeDrawer();
                    Intent intent = new Intent(HomeActivity.this, ViewProfile.class);
                    intent.putExtra("usernameProfile", finalUsername);
                    startActivity(intent);
                }
            });
        }
        if (btnDrawerFavorites != null) {
            btnDrawerFavorites.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (drawerLayout != null) drawerLayout.closeDrawer();
                    startActivity(new Intent(HomeActivity.this, BookmarksFeed.class));
                }
            });
        }
        if (btnDrawerLogout != null) {
            btnDrawerLogout.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (drawerLayout != null) drawerLayout.closeDrawer();
                    stopActiveVideo();
                    Intent intent = new Intent(HomeActivity.this, LoginActivity.class);
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                }
            });
        }
    }

    private void setPageWidth(int pageResId) {
        View page = findViewById(pageResId);
        if (page != null) {
            ViewGroup.LayoutParams params = page.getLayoutParams();
            params.width = screenWidth;
            page.setLayoutParams(params);
        }
    }

    private void scrollToPage(final int page) {
        if (page < 0 || page >= pageTitles.length) return;
        if (page != 0) stopActiveVideo();
        if (page == 1) {
            LinearLayout bubble = (LinearLayout) findViewById(R.id.bubbleNotifContainer);
            if (bubble != null) bubble.setVisibility(View.GONE);
        }
        currentPage = page;
        showHeaderBar();
        updateNavSelection();
        if (scrollViewPages != null) {
            scrollViewPages.post(new Runnable() {
                @Override public void run() { scrollViewPages.smoothScrollTo(page * screenWidth, 0); }
            });
        }
        loadFeedForTab(pageTitles[page], false, 1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateNavSelection();
        startBackgroundSchedulers();
        loadFeedForTab(pageTitles[currentPage], false, 1);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopActiveVideo();
        stopBackgroundSchedulers();
    }

    private void loadActivityInFrame(String id, Intent intent, FrameLayout container) {
        if (container != null) {
            container.removeAllViews();
            Window window = getLocalActivityManager().startActivity(id, intent);
            container.addView(window.getDecorView(), new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));
        }
    }

    private void checkNewPosts() {
        if ("Timeline".equals(pageTitles[currentPage]) && listViewTimeline != null && listViewTimeline.getFirstVisiblePosition() == 0) {
            loadFeedForTab("Timeline", true, 1);
        }
    }

    public void refreshFeed() {
        stopActiveVideo();
        if ("Timeline".equals(pageTitles[currentPage])) {
            postsTimeline.clear();
            feedPageTimeline = 1;
            hasMoreTimeline = true;
            if (adapterTimeline != null) adapterTimeline.notifyDataSetChanged();
        }
        loadFeedForTab(pageTitles[currentPage], true, 1);
    }

    private void loadFeedForTab(String tabName, boolean forceReload, int targetPage) {
        if (isLoading) return;
        String baseUrl = "http://linkaProject.pythonanywhere.com";
        JSONArray urlsArray = new JSONArray();

        try {
            config cfg = new config();
            String rawCfg = cfg.loadCfgAsJson(HomeActivity.this, "config.cfg");
            if (rawCfg != null && rawCfg.length() > 0) {
                JSONObject jsonCfg = new JSONObject(rawCfg);
                JSONObject server = jsonCfg.optJSONObject("SERVER");
                if (server != null) {
                    baseUrl = server.optString("url", baseUrl);
                    url = baseUrl;
                }
                if (username == null || username.trim().length() == 0) {
                    JSONObject fastLogin = jsonCfg.optJSONObject("FAST_LOGIN");
                    if (fastLogin != null) {
                        username = fastLogin.optString("username", "");
                        tokenSession = fastLogin.optString("token_session", tokenSession);
                    }
                }
            }
            String rawTimeline = cfg.loadCfgAsJson(HomeActivity.this, "config-timeline.cfg");
            if (rawTimeline != null && rawTimeline.length() > 0) {
                JSONObject fedSection = new JSONObject(rawTimeline).optJSONObject("FEDERATION-TIMELINE");
                if (fedSection != null) {
                    for (String part : fedSection.optString("urls", "").split(",")) {
                        String cleanUrl = part.trim();
                        if (cleanUrl.length() > 0) urlsArray.put(cleanUrl);
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        if ("Timeline".equals(tabName)) {
            actualTab = "timeline";
            if (!forceReload && targetPage == 1 && postsTimeline.size() > 0) {
                if (adapterTimeline != null) adapterTimeline.notifyDataSetChanged();
                return;
            }
            isLoading = true;
            String currentFeedClean = actualFeed.trim();
            if ("Linka".equalsIgnoreCase(currentFeedClean)) {
                String feedUrl = baseUrl + "/feed?page=" + targetPage + "&limit=20";
                if (username != null && username.trim().length() > 0) {
                    feedUrl += "&username=" + Uri.encode(username.trim());
                }
                new FetchFeedTask(feedUrl, "GET", null, targetPage).execute();
            } else if ("Friends".equalsIgnoreCase(currentFeedClean)) {
                try {
                    JSONObject jsonFriends = new JSONObject();
                    jsonFriends.put("username", username);
                    new FetchFeedTask(baseUrl + "/friends-feed?page=" + targetPage + "&limit=20", "POST", jsonFriends, targetPage).execute();
                } catch (JSONException e) {
                    e.printStackTrace();
                }
            } else {
                JSONObject body = new JSONObject();
                try {
                    body.put("urls", urlsArray);
                    body.put("filters", tags);
                    body.put("page", targetPage);
                    body.put("limit", 20);
                } catch (JSONException e) {
                    e.printStackTrace();
                }
                new FetchFeedTask(baseUrl + "/view-external-posts?page=" + targetPage + "&limit=20", "POST", body, targetPage).execute();
            }
        } else if ("Chat".equals(tabName)) {
            FrameLayout pageChat = (FrameLayout) findViewById(R.id.pageChat);
            Intent intent = new Intent(HomeActivity.this, chatActivity.class);
            intent.putExtra("isGuest", isGuest);
            loadActivityInFrame("ChatActivityID", intent, pageChat);
        }
    }

    private class FetchFeedTask extends AsyncTask<Void, Void, String> {
        private final String reqUrl;
        private final String method;
        private final JSONObject jsonBody;
        private final int pageRequested;

        public FetchFeedTask(String reqUrl, String method, JSONObject jsonBody, int pageRequested) {
            this.reqUrl = reqUrl;
            this.method = method;
            this.jsonBody = jsonBody;
            this.pageRequested = pageRequested;
        }

        @Override
        protected String doInBackground(Void... params) {
            return requestHTTP(reqUrl, method, jsonBody);
        }

        @Override
        protected void onPostExecute(String result) {
            isLoading = false;
            if (result == null || result.trim().length() == 0) {
                hasMoreTimeline = false;
                return;
            }
            try {
                String trimmed = result.trim();
                if (trimmed.startsWith("[")) {
                    JSONArray jsonArray = new JSONArray(trimmed);
                    if (jsonArray.length() == 0) {
                        hasMoreTimeline = false;
                        return;
                    }
                    if (pageRequested == 1) {
                        postsTimeline.clear();
                        hasMoreTimeline = true;
                    }
                    for (int i = 0; i < jsonArray.length(); i++) {
                        postsTimeline.add(jsonArray.getJSONObject(i));
                    }
                    if (adapterTimeline != null) adapterTimeline.notifyDataSetChanged();
                } else if (trimmed.startsWith("{")) {
                    JSONObject errObj = new JSONObject(trimmed);
                    Toast.makeText(HomeActivity.this, errObj.optString("error", errObj.optString("status", "Error loading feed")), Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private class VotePollTask extends AsyncTask<Void, Void, String> {
        private final JSONObject postObj;
        private final JSONObject pollObj;
        private final int pollId;
        private final int optionId;

        public VotePollTask(JSONObject postObj, JSONObject pollObj, int pollId, int optionId) {
            this.postObj = postObj;
            this.pollObj = pollObj;
            this.pollId = pollId;
            this.optionId = optionId;
        }

        @Override
        protected String doInBackground(Void... params) {
            try {
                JSONObject payload = new JSONObject();
                payload.put("username", username);
                payload.put("token_session", tokenSession);
                payload.put("poll_id", pollId);
                payload.put("option_id", optionId);
                return requestHTTP(getNormalizedBaseUrl() + "/vote-poll", "POST", payload);
            } catch (Exception e) {
                e.printStackTrace();
            }
            return null;
        }

        @Override
        protected void onPostExecute(String result) {
            if (result == null || result.trim().length() == 0) {
                Toast.makeText(HomeActivity.this, "Erro ao votar na enquete", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                JSONObject resp = new JSONObject(result);
                if (resp.has("poll")) {
                    postObj.put("poll", resp.getJSONObject("poll"));
                    if (adapterTimeline != null) adapterTimeline.notifyDataSetChanged();
                    return;
                }
                String status = resp.optString("status", "");
                if (status.contains("error") || status.contains("forbidden")) {
                    Toast.makeText(HomeActivity.this, resp.optString("message", status), Toast.LENGTH_SHORT).show();
                    return;
                }
            } catch (Exception ignored) {}

            try {
                int previousOptionId = pollObj.optInt("user_voted_option_id", -1);
                if (previousOptionId != optionId) {
                    JSONArray options = pollObj.optJSONArray("options");
                    if (options != null) {
                        for (int i = 0; i < options.length(); i++) {
                            JSONObject opt = options.getJSONObject(i);
                            int id = opt.optInt("id", -1);
                            int votes = opt.optInt("votes", 0);
                            if (id == previousOptionId && votes > 0) opt.put("votes", votes - 1);
                            else if (id == optionId) opt.put("votes", votes + 1);
                        }
                    }
                    pollObj.put("user_voted_option_id", optionId);
                    if (adapterTimeline != null) adapterTimeline.notifyDataSetChanged();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    static class ViewHolder {
        ImageView avatarPost;
        FrameLayout containerMedia;
        GifImageView imgPost;
        ProportionalVideoView videoPost;
        TextView btnPlayVideo;
        TextView txtMediaCount;
        Button btnPrevImage;
        Button btnNextImage;
        TextView tvName;
        TextView tvUsername;
        TextView tvText;
        LinearLayout containerPollCard;
        LinearLayout containerEmbedCard;
        LinearLayout containerRepostCard;
        TextView tvDate;
        ImageButton btnComments;
        TextView txtCommentCount;
        ImageButton btnBookmarks;
        LinearLayout containerBookmarkOptions;
        Button btnPublicBookmarks;
        Button btnPrivateBookmarks;
        ImageButton btnCloseBookmarks;
        ImageButton btnReply;
        Button btnPostOptions;
        Spinner optionsSpinner;
        Button btnFollow;
    }

    private class PostAdapter extends BaseAdapter {
        private final Context context;
        private final ArrayList<JSONObject> list;
        private final ImageLoader imageLoader;
        private final Bookmark bookmarkManager;
        private final PostCardRenderer cardRenderer;

        public PostAdapter(Context context, ArrayList<JSONObject> list) {
            this.context = context;
            this.list = list;
            this.imageLoader = new ImageLoader();
            this.bookmarkManager = new Bookmark(context);
            this.cardRenderer = new PostCardRenderer(context, this.imageLoader, new PostCardRenderer.CardCallbacks() {
                @Override
                public void onOpenComments(JSONObject post) {
                    openPostComments(post);
                }

                @Override
                public void onVotePoll(JSONObject post, JSONObject pollObj, int pollId, int optionId) {
                    if (isGuest) {
                        Toast.makeText(HomeActivity.this, "Login required to vote", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new VotePollTask(post, pollObj, pollId, optionId).execute();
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
                    return HomeActivity.getCachedAvatar(usernameKey);
                }

                @Override
                public int getScreenWidth() {
                    return screenWidth;
                }
            });
        }

        @Override public int getCount() { return list.size(); }
        @Override public Object getItem(int position) { return list.get(position); }
        @Override public long getItemId(int position) { return position; }

        private void openPostComments(JSONObject post) {
            if (post == null) return;
            String postUsername = post.optString("username", post.optString("user", "entity404"));
            String textPost = post.optString("text_post", post.optString("text", ""));
            String originServer = post.optString("origin_server", "");
            String datetime = post.optString("datetime", post.optString("date", ""));
            String commentsCount = post.optString("comments_count", post.optString("comment_count", "0"));
            String postUniqueId = post.optString("unique_id", "");
            int id = post.optInt("id", -1);
            String originalUrl = post.optString("original_url", "");
            boolean isExternal = originServer.length() > 0 && !originServer.equalsIgnoreCase("linka");

            Intent intent = new Intent(HomeActivity.this, comments_activity.class);
            if ("Linka".equalsIgnoreCase(actualFeed.trim())) {
                intent.putExtra("isExternal", false);
            } else {
                intent.putExtra("isExternal", isExternal);
                if (isExternal) {
                    intent.putExtra("externalUrl", originServer);
                    intent.putExtra("uniqueId", postUniqueId);
                    intent.putExtra("originalUrl", originalUrl);
                }
            }
            intent.putExtra("post_author", postUsername);
            intent.putExtra("post_date", datetime);
            intent.putExtra("post_text", textPost);
            intent.putExtra("post_community", "");
            intent.putExtra("avatar_url", post.optString("avatar_url", ""));
            JSONArray mediaArr = post.optJSONArray("media_list");
            intent.putExtra("media_list", mediaArr != null ? mediaArr.toString() : "[]");
            intent.putExtra("comment_count", commentsCount);
            intent.putExtra("isGuest", isGuest);
            intent.putExtra("post_id", String.valueOf(id));
            startActivity(intent);
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            final ViewHolder holder;
            if (convertView == null) {
                LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
                convertView = inflater.inflate(R.layout.item_post, parent, false);
                holder = new ViewHolder();
                holder.avatarPost = (ImageView) convertView.findViewById(R.id.postAvatar);
                holder.containerMedia = (FrameLayout) convertView.findViewById(R.id.containerMedia);
                holder.imgPost = (GifImageView) convertView.findViewById(R.id.imgPost);
                holder.videoPost = (ProportionalVideoView) convertView.findViewById(R.id.videoPost);
                holder.btnPlayVideo = (TextView) convertView.findViewById(R.id.btnPlayVideo);
                holder.txtMediaCount = (TextView) convertView.findViewById(R.id.txtMediaCount);
                holder.btnPrevImage = (Button) convertView.findViewById(R.id.btnPrevImage);
                holder.btnNextImage = (Button) convertView.findViewById(R.id.btnNextImage);
                holder.tvName = (TextView) convertView.findViewById(R.id.postName);
                holder.tvUsername = (TextView) convertView.findViewById(R.id.postUsername);
                holder.tvText = (TextView) convertView.findViewById(R.id.postText);
                holder.containerPollCard = cardRenderer.ensureDynamicContainer(convertView, holder.tvText, "dynamic_poll_container", 12, 8, 12, 8);
                holder.containerEmbedCard = cardRenderer.ensureDynamicContainer(convertView, holder.tvText, "dynamic_embed_container", 16, 6, 16, 10);
                holder.containerRepostCard = cardRenderer.ensureDynamicContainer(convertView, holder.tvText, "dynamic_repost_container", 16, 8, 16, 10);
                holder.tvDate = (TextView) convertView.findViewById(R.id.postDate);
                holder.btnComments = (ImageButton) convertView.findViewById(R.id.btnComments);
                holder.txtCommentCount = (TextView) convertView.findViewById(R.id.txtCommentCount);
                holder.btnBookmarks = (ImageButton) convertView.findViewById(R.id.btnBookmarks);
                holder.containerBookmarkOptions = (LinearLayout) convertView.findViewById(R.id.containerBookmarkOptions);
                holder.btnPublicBookmarks = (Button) convertView.findViewById(R.id.btnPublicBookmarks);
                holder.btnPrivateBookmarks = (Button) convertView.findViewById(R.id.btnPrivateBookmarks);
                holder.btnCloseBookmarks = (ImageButton) convertView.findViewById(R.id.btnCloseBookmarks);
                holder.btnReply = (ImageButton) convertView.findViewById(R.id.btnReply);
                holder.btnPostOptions = (Button) convertView.findViewById(R.id.btnPostOptions);
                holder.optionsSpinner = (Spinner) convertView.findViewById(R.id.optionsSpinner);
                holder.btnFollow = (Button) convertView.findViewById(R.id.btnFollow);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            try {
                final JSONObject post = list.get(position);
                final String postUsername = post.optString("username", post.optString("user", "entity404"));
                final String textPost = post.optString("text_post", post.optString("text", ""));
                final String originServer = post.optString("origin_server", "");
                final String datetime = post.optString("datetime", post.optString("date", ""));
                final String commentsCount = post.optString("comments_count", post.optString("comment_count", "0"));
                final String postUniqueId = post.optString("unique_id", "");
                final String relativeDatetime = post.optString("relative_datetime", "");
                final int id = post.optInt("id", -1);
                final boolean isFollowing = post.optBoolean("is_following", false);
                final boolean isExternal = originServer.length() > 0 && !originServer.equalsIgnoreCase("linka");

                if (holder.btnFollow != null) {
                    if (isFollowing || isGuest || postUsername.equals(username)) {
                        holder.btnFollow.setVisibility(View.GONE);
                    } else {
                        holder.btnFollow.setVisibility(View.VISIBLE);
                        holder.btnFollow.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                new Follow().FollowUsername(HomeActivity.this, postUsername);
                                try { post.put("is_following", true); } catch (JSONException ignored) {}
                                holder.btnFollow.setVisibility(View.GONE);
                            }
                        });
                    }
                }

                holder.btnPostOptions.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final String[] optionsPost = postUsername.equals(username)
                                ? new String[]{"Edit Post", "Delete Post", "View Profile", "Share"}
                                : new String[]{"View Profile", "Share"};

                        new AlertDialog.Builder(HomeActivity.this)
                                .setItems(optionsPost, new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        String chosen = optionsPost[which];
                                        if ("Edit Post".equals(chosen)) {
                                            Intent intent = new Intent(HomeActivity.this, newPost.class);
                                            intent.putExtra("isEdited", true);
                                            intent.putExtra("postId", id);
                                            intent.putExtra("textPost", textPost);
                                            startActivityForResult(intent, REQUEST_NEW_POST);
                                        } else if ("Delete Post".equals(chosen)) {
                                            try {
                                                JSONObject jsonDelete = new JSONObject();
                                                jsonDelete.put("post_id", id);
                                                jsonDelete.put("username", username);
                                                request.requestHTTP(url + "/delete-post", "post", jsonDelete, HomeActivity.this);
                                                if (position >= 0 && position < list.size()) {
                                                    list.remove(position);
                                                    notifyDataSetChanged();
                                                    Toast.makeText(HomeActivity.this, "Post removed", Toast.LENGTH_SHORT).show();
                                                }
                                            } catch (JSONException e) {
                                                e.printStackTrace();
                                            }
                                        } else if ("View Profile".equals(chosen)) {
                                            Intent intent = new Intent(HomeActivity.this, ViewProfile.class);
                                            intent.putExtra("usernameProfile", postUsername);
                                            startActivity(intent);
                                        } else if ("Share".equals(chosen)) {
                                            String baseShareUrl = getNormalizedBaseUrl();
                                            if (baseShareUrl.endsWith("/api")) baseShareUrl = baseShareUrl.substring(0, baseShareUrl.length() - 4);
                                            if (id > 0) {
                                                Intent sendIntent = new Intent(Intent.ACTION_SEND);
                                                sendIntent.putExtra(Intent.EXTRA_TEXT, baseShareUrl + "/post/" + id);
                                                sendIntent.setType("text/plain");
                                                startActivity(Intent.createChooser(sendIntent, "Share post"));
                                            } else {
                                                Toast.makeText(HomeActivity.this, "Cannot share this post", Toast.LENGTH_SHORT).show();
                                            }
                                        }
                                    }
                                }).show();
                    }
                });

                View.OnClickListener openCommentsListener = new View.OnClickListener() {
                    @Override public void onClick(View v) { openPostComments(post); }
                };
                convertView.setOnClickListener(openCommentsListener);
                holder.tvText.setOnClickListener(openCommentsListener);
                holder.btnComments.setOnClickListener(openCommentsListener);

                holder.btnReply.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent intent = new Intent(HomeActivity.this, newPost.class);
                        intent.putExtra("repostPostId", id);
                        intent.putExtra("repostUser", postUsername);
                        intent.putExtra("repostText", textPost);
                        intent.putExtra("repostDatetime", datetime);
                        intent.putExtra("repostAvatarUrl", post.optString("avatar_url", ""));
                        JSONArray jsonArray = post.optJSONArray("media_list");
                        if (jsonArray != null && jsonArray.length() > 0) {
                            JSONObject media = jsonArray.optJSONObject(0);
                            if (media != null) {
                                intent.putExtra("repostMediaUrl", media.optString("media_url", ""));
                                intent.putExtra("repostMediaWidth", media.optString("width", "0"));
                                intent.putExtra("repostMediaHeight", media.optString("height", media.optString("heigth", "0")));
                            }
                        }
                        startActivityForResult(intent, REQUEST_NEW_POST);
                    }
                });

                resetMediaAndBookmarks(holder);
                bindBookmarkActions(holder, id, isExternal, postUniqueId, originServer);

                View.OnClickListener openProfileListener = new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent intent = new Intent(HomeActivity.this, ViewProfile.class);
                        intent.putExtra("usernameProfile", postUsername);
                        startActivity(intent);
                    }
                };
                if (holder.tvName != null) holder.tvName.setOnClickListener(openProfileListener);
                if (holder.tvUsername != null) holder.tvUsername.setOnClickListener(openProfileListener);

                holder.txtCommentCount.setText(commentsCount);
                cardRenderer.bindAuthorIdentity(post, holder.tvName, holder.tvUsername);
                holder.tvDate.setText(relativeDatetime.length() > 0 ? relativeDatetime : datetime);
                holder.avatarPost.setImageBitmap(getCachedAvatar(postUsername));

                if ("timeline".equals(actualTab)) {
                    String avatarUrl = post.optString("avatar_url", "").trim();
                    if (!avatarUrl.isEmpty() && !"null".equalsIgnoreCase(avatarUrl)) {
                        holder.avatarPost.setTag(avatarUrl);
                        imageLoader.LoadImageUrl(avatarUrl, holder.avatarPost);
                    } else {
                        holder.avatarPost.setTag(null);
                    }
                } else {
                    holder.avatarPost.setTag("avatar_" + postUsername);
                    imageLoader.viewProfilePicture(context, postUsername, holder.avatarPost);
                }

                final ArrayList<JSONObject> mediaItems = extractMediaItems(post);
                if (mediaItems.size() > 0) {
                    holder.containerMedia.setVisibility(View.VISIBLE);
                    cardRenderer.renderMediaItem(
                            holder.containerMedia, holder.imgPost, holder.videoPost,
                            holder.btnPlayVideo, holder.txtMediaCount, holder.btnPrevImage,
                            holder.btnNextImage, mediaItems, 0
                    );

                    if (mediaItems.size() > 1) {
                        if (holder.btnPrevImage != null) {
                            holder.btnPrevImage.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    Integer currIdx = (Integer) holder.imgPost.getTag(R.id.imgPost);
                                    if (currIdx != null && currIdx > 0) {
                                        stopActiveVideo();
                                        cardRenderer.renderMediaItem(
                                                holder.containerMedia, holder.imgPost, holder.videoPost,
                                                holder.btnPlayVideo, holder.txtMediaCount, holder.btnPrevImage,
                                                holder.btnNextImage, mediaItems, currIdx - 1
                                        );
                                    }
                                }
                            });
                        }
                        if (holder.btnNextImage != null) {
                            holder.btnNextImage.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    Integer currIdx = (Integer) holder.imgPost.getTag(R.id.imgPost);
                                    if (currIdx != null && currIdx < mediaItems.size() - 1) {
                                        stopActiveVideo();
                                        cardRenderer.renderMediaItem(
                                                holder.containerMedia, holder.imgPost, holder.videoPost,
                                                holder.btnPlayVideo, holder.txtMediaCount, holder.btnPrevImage,
                                                holder.btnNextImage, mediaItems, currIdx + 1
                                        );
                                    }
                                }
                            });
                        }
                    }
                }

                int imgTagIdx = textPost.indexOf("[IMAGE]");
                String cleanText = (imgTagIdx != -1 ? textPost.substring(0, imgTagIdx) : textPost).trim();
                if (cleanText.length() == 0) {
                    holder.tvText.setVisibility(View.GONE);
                } else {
                    holder.tvText.setVisibility(View.VISIBLE);
                    TextFormatterHelper.highlightMentions(context, holder.tvText, cleanText);
                    TextFormatterHelper.highlightCommunities(context, holder.tvText, cleanText);
                }

                cardRenderer.renderPoll(holder.containerPollCard, post, post.optJSONObject("poll"));
                cardRenderer.renderEmbedCard(holder.containerEmbedCard, post.optJSONObject("embed"));
                cardRenderer.renderRepostCard(holder.containerRepostCard, post);

            } catch (Exception e) {
                Log.e("LINKA_DEBUG", "[POST VIEW ERR] Erro ao renderizar card: " + e.getMessage());
                e.printStackTrace();
            }
            return convertView;
        }

        private void resetMediaAndBookmarks(ViewHolder holder) {
            holder.btnBookmarks.setSelected(false);
            if (holder.containerBookmarkOptions != null) holder.containerBookmarkOptions.setVisibility(View.GONE);
            holder.avatarPost.setTag(null);
            holder.avatarPost.setImageDrawable(null);
            holder.imgPost.setTag(R.id.imgPost, null);
            holder.imgPost.setImageDrawable(null);
            holder.imgPost.setMovie(null);
            holder.containerMedia.setVisibility(View.GONE);
            holder.txtMediaCount.setVisibility(View.GONE);
            if (holder.btnPrevImage != null) holder.btnPrevImage.setVisibility(View.GONE);
            if (holder.btnNextImage != null) holder.btnNextImage.setVisibility(View.GONE);
            if (holder.videoPost != null) {
                if (currentPlayingVideo == holder.videoPost) {
                    currentPlayingVideo = null;
                    currentPlayButton = null;
                    currentThumbnail = null;
                }
                try { holder.videoPost.stopPlayback(); } catch (Exception ignored) {}
                holder.videoPost.setVisibility(View.GONE);
            }
            if (holder.btnPlayVideo != null) holder.btnPlayVideo.setVisibility(View.GONE);
        }

        private void bindBookmarkActions(final ViewHolder holder, final int id, final boolean isExternal, final String postUniqueId, final String originServer) {
            holder.btnBookmarks.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.setSelected(!v.isSelected());
                    if (holder.containerBookmarkOptions != null) {
                        if (holder.containerBookmarkOptions.getVisibility() != View.VISIBLE) {
                            holder.containerBookmarkOptions.setVisibility(View.VISIBLE);
                            holder.containerBookmarkOptions.startAnimation(AnimationUtils.loadAnimation(context, R.anim.slide_in_right));
                        } else {
                            Animation slideOut = AnimationUtils.loadAnimation(context, R.anim.slide_out_right);
                            slideOut.setAnimationListener(new Animation.AnimationListener() {
                                @Override public void onAnimationEnd(Animation animation) { holder.containerBookmarkOptions.setVisibility(View.GONE); }
                                @Override public void onAnimationStart(Animation animation) {}
                                @Override public void onAnimationRepeat(Animation animation) {}
                            });
                            holder.containerBookmarkOptions.startAnimation(slideOut);
                        }
                    }
                }
            });

            if (holder.btnCloseBookmarks != null) {
                holder.btnCloseBookmarks.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder.containerBookmarkOptions != null && holder.containerBookmarkOptions.getVisibility() == View.VISIBLE) {
                            Animation slideOut = AnimationUtils.loadAnimation(context, R.anim.slide_out_right);
                            slideOut.setAnimationListener(new Animation.AnimationListener() {
                                @Override public void onAnimationEnd(Animation animation) { holder.containerBookmarkOptions.setVisibility(View.GONE); }
                                @Override public void onAnimationStart(Animation animation) {}
                                @Override public void onAnimationRepeat(Animation animation) {}
                            });
                            holder.containerBookmarkOptions.startAnimation(slideOut);
                        }
                    }
                });
            }

            if (holder.btnPublicBookmarks != null) {
                holder.btnPublicBookmarks.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        holder.btnBookmarks.setSelected(true);
                        if (holder.containerBookmarkOptions != null) holder.containerBookmarkOptions.setVisibility(View.GONE);
                        bookmarkManager.toggle(id, true, isExternal, postUniqueId, originServer);
                    }
                });
            }

            if (holder.btnPrivateBookmarks != null) {
                holder.btnPrivateBookmarks.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        holder.btnBookmarks.setSelected(true);
                        if (holder.containerBookmarkOptions != null) holder.containerBookmarkOptions.setVisibility(View.GONE);
                        bookmarkManager.toggle(id, false, isExternal, postUniqueId, originServer);
                    }
                });
            }
        }

        private ArrayList<JSONObject> extractMediaItems(JSONObject post) throws JSONException {
            ArrayList<JSONObject> mediaItems = new ArrayList<JSONObject>();
            JSONArray mediaList = post.optJSONArray("media_list");
            if (mediaList == null) mediaList = post.optJSONArray("media_attachments");

            if (mediaList != null && mediaList.length() > 0) {
                for (int i = 0; i < mediaList.length(); i++) {
                    JSONObject item = mediaList.getJSONObject(i);
                    String itemUrl = item.optString("media_url", item.optString("url", ""));
                    if (itemUrl.length() > 0 && !itemUrl.equals("null")) mediaItems.add(item);
                }
            } else {
                JSONObject singleMedia = post.optJSONObject("media");
                if (singleMedia != null && singleMedia.optString("media_url", "").length() > 0) {
                    mediaItems.add(singleMedia);
                } else {
                    String stringMedia = post.optString("media", "");
                    if (stringMedia.length() > 0 && !stringMedia.equals("null") && stringMedia.startsWith("http")) {
                        JSONObject fallbackObj = new JSONObject();
                        fallbackObj.put("media_url", stringMedia);
                        fallbackObj.put("media_type", post.optString("media_type", "image"));
                        fallbackObj.put("width", post.optString("width", ""));
                        fallbackObj.put("heigth", post.optString("heigth", ""));
                        mediaItems.add(fallbackObj);
                    }
                }
            }
            return mediaItems;
        }
    }

    public String requestHTTP(String urlParam, String method, JSONObject json_body) {
        return request.requestHTTP(urlParam, method, json_body, HomeActivity.this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopActiveVideo();
        stopBackgroundSchedulers();
    }
}
