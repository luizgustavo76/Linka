package com.LinkaProject.linkaLite;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaPlayer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.MediaController;
import android.widget.RelativeLayout;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class ViewPicture extends BaseActivity {

    private ImageView imageView;
    private ImageButton btnDownload;
    private VideoView videoView;
    private Handler handler;

    private boolean isVideoMode = false;
    private String currentMediaUrl = null;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(com.LinkaProject.linkaLite.L.v_view_picture(this));

        handler = new Handler();
        imageView = (ImageView) findViewById(R.id.imageView);
        btnDownload = (ImageButton) findViewById(R.id.btnDownload);

        Intent intent = getIntent();
        String type = intent.getStringExtra("type");
        currentMediaUrl = intent.getStringExtra("url");
        isVideoMode = "Video".equalsIgnoreCase(type);

        if (isVideoMode) {
            setupFullscreenVideo(currentMediaUrl);
        } else {
            ImageLoader imageClass = new ImageLoader();
            if ("profile picture".equals(type)) {
                String username = intent.getStringExtra("username");
                imageClass.viewProfilePicture(ViewPicture.this, username, imageView);
            } else {
                imageClass.LoadImageUrl(currentMediaUrl, imageView);
            }
        }

        btnDownload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isVideoMode) {
                    saveVideoInSd();
                } else {
                    saveImageInSd();
                }
            }
        });
    }

    private void setupFullscreenVideo(String url) {
        if (url == null || url.trim().length() == 0) {
            Toast.makeText(this, "Invalid video URL", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        imageView.setVisibility(View.GONE);

        ViewGroup root = (ViewGroup) imageView.getParent();
        videoView = new VideoView(this);

        if (root instanceof FrameLayout) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.FILL_PARENT,
                    Gravity.CENTER
            );
            videoView.setLayoutParams(lp);
        } else if (root instanceof RelativeLayout) {
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.FILL_PARENT
            );
            lp.addRule(RelativeLayout.CENTER_IN_PARENT, RelativeLayout.TRUE);
            videoView.setLayoutParams(lp);
        } else {
            videoView.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.FILL_PARENT,
                    ViewGroup.LayoutParams.FILL_PARENT
            ));
        }

        int imgIdx = root.indexOfChild(imageView);
        root.addView(videoView, Math.max(0, imgIdx));
        btnDownload.bringToFront();

        MediaController controller = new MediaController(this);
        controller.setAnchorView(videoView);
        videoView.setMediaController(controller);

        videoView.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                mp.start();
            }
        });

        videoView.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                try {
                    mp.seekTo(0);
                    mp.start();
                } catch (Exception ignored) {}
            }
        });

        videoView.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                Toast.makeText(ViewPicture.this, "Error playing video (" + what + "/" + extra + ")", Toast.LENGTH_LONG).show();
                return true;
            }
        });

        videoView.setVideoURI(Uri.parse(url));
        videoView.requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (videoView != null) {
            try {
                if (videoView.isPlaying()) {
                    videoView.pause();
                }
            } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onDestroy() {
        if (videoView != null) {
            try {
                videoView.stopPlayback();
            } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    private Bitmap extractBitmapFromImageView() {
        Drawable d = imageView.getDrawable();
        if (d == null) return null;

        if (d instanceof BitmapDrawable) {
            Bitmap bmp = ((BitmapDrawable) d).getBitmap();
            if (bmp != null && !bmp.isRecycled()) {
                return bmp;
            }
        }

        int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : imageView.getWidth();
        int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : imageView.getHeight();
        if (w <= 0 || h <= 0) return null;

        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        d.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        d.draw(canvas);
        return bitmap;
    }

    private File resolvePublicMediaDir(String subFolder) {
        String state = Environment.getExternalStorageState();
        if (!Environment.MEDIA_MOUNTED.equals(state)) {
            return null;
        }
        File sdRoot = Environment.getExternalStorageDirectory();
        File targetDir = new File(new File(sdRoot, subFolder), "Linka");
        if (!targetDir.exists()) {
            targetDir.mkdirs();
        }
        if (!targetDir.exists() || !targetDir.canWrite()) {
            targetDir = new File(sdRoot, "Linka");
            if (!targetDir.exists()) {
                targetDir.mkdirs();
            }
        }
        return (targetDir.exists() && targetDir.canWrite()) ? targetDir : null;
    }

    private void saveImageInSd() {
        if (imageView.getDrawable() == null) {
            Toast.makeText(ViewPicture.this, "Wait for image to load", Toast.LENGTH_SHORT).show();
            return;
        }

        final Bitmap bitmap = extractBitmapFromImageView();
        if (bitmap == null) {
            Toast.makeText(ViewPicture.this, "Unable to read image bitmap.", Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                String savedPath = null;
                try {
                    String fileName = "linka_" + System.currentTimeMillis() + ".jpg";
                    File picturesDir = resolvePublicMediaDir("Pictures");

                    if (picturesDir != null) {
                        File outFile = new File(picturesDir, fileName);
                        FileOutputStream fos = new FileOutputStream(outFile);
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                        fos.flush();
                        fos.close();
                        savedPath = outFile.getAbsolutePath();

                        try {
                            MediaScannerConnection.scanFile(
                                    ViewPicture.this,
                                    new String[]{savedPath},
                                    new String[]{"image/jpeg"},
                                    null
                            );
                        } catch (Exception ignored) {
                            sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(outFile)));
                        }
                    } else {
                        String titulo = "linka_" + System.currentTimeMillis();
                        savedPath = MediaStore.Images.Media.insertImage(
                                getContentResolver(),
                                bitmap,
                                titulo,
                                "Image saved in gallery"
                        );
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }

                final boolean ok = (savedPath != null);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            Toast.makeText(ViewPicture.this, "Image saved in gallery!", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(ViewPicture.this, "Error saving photo (check SD card).", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void saveVideoInSd() {
        if (currentMediaUrl == null || currentMediaUrl.trim().length() == 0) {
            Toast.makeText(this, "Invalid video URL", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "Downloading video...", Toast.LENGTH_SHORT).show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                String savedPath = null;
                HttpURLConnection conn = null;
                InputStream in = null;
                FileOutputStream fos = null;
                try {
                    File downloadDir = resolvePublicMediaDir("Download");
                    if (downloadDir == null) {
                        throw new IllegalStateException("SD card unavailable");
                    }

                    URL url = new URL(currentMediaUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.connect();

                    int code = conn.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (loc != null) {
                            conn = (HttpURLConnection) new URL(loc).openConnection();
                            conn.setConnectTimeout(15000);
                            conn.setReadTimeout(30000);
                            conn.connect();
                        }
                    }

                    File outFile = new File(downloadDir, "linka_" + System.currentTimeMillis() + ".mp4");
                    in = new BufferedInputStream(conn.getInputStream());
                    fos = new FileOutputStream(outFile);

                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = in.read(buf)) != -1) {
                        fos.write(buf, 0, len);
                    }
                    fos.flush();
                    savedPath = outFile.getAbsolutePath();

                    try {
                        MediaScannerConnection.scanFile(
                                ViewPicture.this,
                                new String[]{savedPath},
                                new String[]{"video/mp4"},
                                null
                        );
                    } catch (Exception ignored) {
                        sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(outFile)));
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    try { if (fos != null) fos.close(); } catch (Exception ignored) {}
                    try { if (in != null) in.close(); } catch (Exception ignored) {}
                    if (conn != null) conn.disconnect();
                }

                final String finalPath = savedPath;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (finalPath != null) {
                            Toast.makeText(ViewPicture.this, "Video saved: " + finalPath, Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(ViewPicture.this, "Error saving video (check SD card).", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }
}