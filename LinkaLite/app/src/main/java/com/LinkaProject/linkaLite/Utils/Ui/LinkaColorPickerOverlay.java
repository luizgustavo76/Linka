package com.LinkaProject.linkaLite;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class LinkaColorPickerOverlay {

    public interface OnColorPickedListener {
        void onColorPicked(String hexColor);
    }

    private final Activity activity;
    private final OnColorPickedListener listener;

    private FrameLayout rootOverlay;
    private SvSquareView svSquareView;
    private SeekBar hueSeekBar;
    private View previewSwatch;
    private EditText hexInput;

    private float hue = 185f;
    private float saturation = 0.85f;
    private float value = 0.85f;
    private boolean isUpdatingFromCode = false;

    public LinkaColorPickerOverlay(Activity activity, String initialColor, OnColorPickedListener listener) {
        this.activity = activity;
        this.listener = listener;
        parseInitialColor(initialColor);
    }

    private int dp(float val) {
        return Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, activity.getResources().getDisplayMetrics()
        )));
    }

    private void parseInitialColor(String raw) {
        if (raw == null) return;
        String cleaned = raw.trim();
        if (!cleaned.startsWith("#")) {
            cleaned = "#" + cleaned;
        }
        try {
            int parsed = Color.parseColor(cleaned);
            int opaque = Color.rgb(Color.red(parsed), Color.green(parsed), Color.blue(parsed));
            float[] hsv = new float[3];
            Color.colorToHSV(opaque, hsv);
            hue = hsv[0];
            saturation = hsv[1];
            value = hsv[2];
        } catch (IllegalArgumentException ignored) {
        }
    }

    public void show() {
        if (rootOverlay != null && rootOverlay.getParent() != null) {
            return;
        }

        ViewGroup contentParent = (ViewGroup) activity.findViewById(android.R.id.content);
        if (contentParent == null) return;

        rootOverlay = new FrameLayout(activity);
        rootOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        rootOverlay.setBackgroundColor(Color.parseColor("#B3000000"));
        rootOverlay.setClickable(true);
        rootOverlay.setFocusable(true);
        rootOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });

        ScrollView scrollWrapper = new ScrollView(activity);
        scrollWrapper.setFillViewport(true);
        FrameLayout.LayoutParams scrollParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        scrollWrapper.setLayoutParams(scrollParams);

        FrameLayout centerBox = new FrameLayout(activity);
        centerBox.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        centerBox.setPadding(dp(18), dp(24), dp(18), dp(24));

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(14);
        card.setPadding(pad, pad, pad, pad);
        card.setMinimumWidth(dp(260));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#1E1E1E"));
        cardBg.setCornerRadius(dp(6));
        cardBg.setStroke(dp(1), Color.parseColor("#3C3C3C"));
        card.setBackgroundDrawable(cardBg);
        card.setClickable(true);
        card.setFocusable(true);

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        card.setLayoutParams(cardParams);

        TextView title = new TextView(activity);
        title.setText("COLOR PICKER");
        title.setTextColor(Color.parseColor("#CCCCCC"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleParams.bottomMargin = dp(10);
        title.setLayoutParams(titleParams);
        card.addView(title);

        svSquareView = new SvSquareView(activity);
        LinearLayout.LayoutParams svParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(180)
        );
        svParams.bottomMargin = dp(12);
        svSquareView.setLayoutParams(svParams);
        card.addView(svSquareView);

        LinearLayout controlsRow = new LinearLayout(activity);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        rowParams.bottomMargin = dp(14);
        controlsRow.setLayoutParams(rowParams);

        previewSwatch = new View(activity);
        LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        swatchParams.rightMargin = dp(10);
        previewSwatch.setLayoutParams(swatchParams);
        controlsRow.addView(previewSwatch);

        hueSeekBar = new SeekBar(activity);
        hueSeekBar.setMax(360);
        hueSeekBar.setProgress((int) hue);
        hueSeekBar.setProgressDrawable(createHueDrawable());
        hueSeekBar.setThumb(createThumbDrawable());
        hueSeekBar.setMinimumHeight(dp(24));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            hueSeekBar.setSplitTrack(false);
        }
        LinearLayout.LayoutParams hueParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        hueParams.rightMargin = dp(10);
        hueSeekBar.setLayoutParams(hueParams);
        controlsRow.addView(hueSeekBar);

        hexInput = new EditText(activity);
        hexInput.setSingleLine(true);
        hexInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        hexInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        hexInput.setTextColor(Color.parseColor("#E4E4E4"));
        hexInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        hexInput.setTypeface(Typeface.MONOSPACE);
        hexInput.setPadding(dp(8), dp(6), dp(8), dp(6));

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#252526"));
        inputBg.setCornerRadius(dp(4));
        inputBg.setStroke(dp(1), Color.parseColor("#3C3C3C"));
        hexInput.setBackgroundDrawable(inputBg);

        LinearLayout.LayoutParams hexParams = new LinearLayout.LayoutParams(
                dp(92),
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        hexInput.setLayoutParams(hexParams);
        controlsRow.addView(hexInput);

        card.addView(controlsRow);

        LinearLayout buttonsRow = new LinearLayout(activity);
        buttonsRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonsRow.setGravity(Gravity.RIGHT);
        buttonsRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        Button btnCancel = new Button(activity);
        btnCancel.setText("Cancel");
        btnCancel.setTextColor(Color.parseColor("#CCCCCC"));
        btnCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnCancel.setBackgroundColor(Color.parseColor("#2D2D30"));
        btnCancel.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cancelParams.rightMargin = dp(8);
        btnCancel.setLayoutParams(cancelParams);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        buttonsRow.addView(btnCancel);

        Button btnApply = new Button(activity);
        btnApply.setText("Apply");
        btnApply.setTextColor(Color.parseColor("#FFFFFF"));
        btnApply.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnApply.setTypeface(null, Typeface.BOLD);
        btnApply.setBackgroundColor(Color.parseColor("#007ACC"));
        btnApply.setPadding(dp(14), dp(6), dp(14), dp(6));
        btnApply.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String resultHex = formatHex(currentColor());
                if (listener != null) {
                    listener.onColorPicked(resultHex);
                }
                dismiss();
            }
        });
        buttonsRow.addView(btnApply);

        card.addView(buttonsRow);

        hueSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isUpdatingFromCode) return;
                hue = progress;
                syncUiFromHsv(true);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        hexInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (isUpdatingFromCode) return;
                String raw = s.toString().trim();
                if (!raw.startsWith("#")) {
                    raw = "#" + raw;
                }
                if (raw.length() == 7) {
                    try {
                        int parsed = Color.parseColor(raw);
                        int opaque = Color.rgb(Color.red(parsed), Color.green(parsed), Color.blue(parsed));
                        float[] hsv = new float[3];
                        Color.colorToHSV(opaque, hsv);
                        hue = hsv[0];
                        saturation = hsv[1];
                        value = hsv[2];

                        isUpdatingFromCode = true;
                        hueSeekBar.setProgress((int) hue);
                        isUpdatingFromCode = false;

                        updatePreviewAndSquare(false);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        });

        syncUiFromHsv(true);

        centerBox.addView(card);
        scrollWrapper.addView(centerBox);
        rootOverlay.addView(scrollWrapper);
        contentParent.addView(rootOverlay);
        rootOverlay.bringToFront();
        rootOverlay.requestLayout();
    }

    public void dismiss() {
        if (svSquareView != null) {
            svSquareView.releaseBitmap();
        }
        if (rootOverlay != null && rootOverlay.getParent() != null) {
            ((ViewGroup) rootOverlay.getParent()).removeView(rootOverlay);
        }
    }

    public boolean isShowing() {
        return rootOverlay != null && rootOverlay.getParent() != null;
    }

    private int currentColor() {
        return Color.HSVToColor(new float[]{hue, saturation, value});
    }

    private static String formatHex(int color) {
        return String.format("#%06X", (0xFFFFFF & color));
    }

    private void syncUiFromHsv(boolean updateHexField) {
        updatePreviewAndSquare(updateHexField);
    }

    private void updatePreviewAndSquare(boolean updateHexField) {
        int color = currentColor();
        if (previewSwatch != null) {
            GradientDrawable swatchBg = new GradientDrawable();
            swatchBg.setColor(color);
            swatchBg.setCornerRadius(dp(4));
            swatchBg.setStroke(dp(1), Color.parseColor("#FFFFFF"));
            previewSwatch.setBackgroundDrawable(swatchBg);
        }
        if (updateHexField && hexInput != null) {
            isUpdatingFromCode = true;
            String hex = formatHex(color);
            hexInput.setText(hex);
            if (hexInput.hasFocus()) {
                hexInput.setSelection(hex.length());
            }
            isUpdatingFromCode = false;
        }
        if (svSquareView != null) {
            svSquareView.invalidate();
        }
    }

    private GradientDrawable createHueDrawable() {
        int[] spectrum = new int[]{
                0xFFFF0000,
                0xFFFFFF00,
                0xFF00FF00,
                0xFF00FFFF,
                0xFF0000FF,
                0xFFFF00FF,
                0xFFFF0000
        };
        GradientDrawable grad = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, spectrum);
        grad.setCornerRadius(dp(4));
        grad.setSize(-1, dp(10));
        return grad;
    }

    private GradientDrawable createThumbDrawable() {
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.parseColor("#FFFFFF"));
        thumb.setStroke(dp(2), Color.parseColor("#1E1E1E"));
        thumb.setSize(dp(16), dp(16));
        return thumb;
    }

    private class SvSquareView extends View {
        private Bitmap cachedBitmap;
        private int lastWidth = -1;
        private int lastHeight = -1;
        private float lastHue = -1f;

        private final Paint cursorOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cursorInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public SvSquareView(android.content.Context context) {
            super(context);
            cursorOuterPaint.setStyle(Paint.Style.STROKE);
            cursorOuterPaint.setStrokeWidth(dp(2f));
            cursorOuterPaint.setColor(Color.WHITE);

            cursorInnerPaint.setStyle(Paint.Style.STROKE);
            cursorInnerPaint.setStrokeWidth(dp(1.5f));
            cursorInnerPaint.setColor(Color.BLACK);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(dp(1f));
            borderPaint.setColor(Color.parseColor("#3C3C3C"));
        }

        void releaseBitmap() {
            if (cachedBitmap != null && !cachedBitmap.isRecycled()) {
                cachedBitmap.recycle();
            }
            cachedBitmap = null;
            lastWidth = -1;
            lastHeight = -1;
            lastHue = -1f;
        }

        private void rebuildBitmapIfNeeded(int w, int h) {
            if (w <= 0 || h <= 0) return;
            if (cachedBitmap == null || w != lastWidth || h != lastHeight || Math.abs(hue - lastHue) > 0.01f) {
                releaseBitmap();
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);

                int pureHueColor = Color.HSVToColor(new float[]{hue, 1f, 1f});

                Shader satShader = new LinearGradient(
                        0, 0, w, 0,
                        Color.WHITE, pureHueColor,
                        Shader.TileMode.CLAMP
                );
                Paint satPaint = new Paint();
                satPaint.setShader(satShader);
                c.drawRect(0, 0, w, h, satPaint);

                Shader valShader = new LinearGradient(
                        0, 0, 0, h,
                        Color.TRANSPARENT, Color.BLACK,
                        Shader.TileMode.CLAMP
                );
                Paint valPaint = new Paint();
                valPaint.setShader(valShader);
                c.drawRect(0, 0, w, h, valPaint);

                cachedBitmap = bmp;
                lastWidth = w;
                lastHeight = h;
                lastHue = hue;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            rebuildBitmapIfNeeded(w, h);
            if (cachedBitmap != null) {
                canvas.drawBitmap(cachedBitmap, 0, 0, null);
            }

            float cx = saturation * w;
            float cy = (1f - value) * h;
            float radius = dp(7f);

            canvas.drawCircle(cx, cy, radius, cursorOuterPaint);
            canvas.drawCircle(cx, cy, Math.max(1f, radius - dp(1.5f)), cursorInnerPaint);
            canvas.drawRect(new RectF(0, 0, w, h), borderPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getAction();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                int w = Math.max(1, getWidth());
                int h = Math.max(1, getHeight());

                float x = Math.max(0f, Math.min(event.getX(), w));
                float y = Math.max(0f, Math.min(event.getY(), h));

                saturation = x / w;
                value = 1f - (y / h);

                syncUiFromHsv(true);
                return true;
            }
            return super.onTouchEvent(event);
        }
    }
}
