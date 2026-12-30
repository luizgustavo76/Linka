package com.LinkaProject.linkaLite;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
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

        int density = (int) activity.getResources().getDisplayMetrics().density;

        rootOverlay = new FrameLayout(activity);
        rootOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.FILL_PARENT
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

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = 14 * density;
        card.setPadding(pad, pad, pad, pad);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#1E1E1E"));
        cardBg.setCornerRadius(6 * density);
        cardBg.setStroke(1 * density, Color.parseColor("#3C3C3C"));
        card.setBackgroundDrawable(cardBg);
        card.setClickable(true);

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        cardParams.leftMargin = 18 * density;
        cardParams.rightMargin = 18 * density;
        card.setLayoutParams(cardParams);

        TextView title = new TextView(activity);
        title.setText("COLOR PICKER");
        title.setTextColor(Color.parseColor("#CCCCCC"));
        title.setTextSize(12f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleParams.bottomMargin = 10 * density;
        title.setLayoutParams(titleParams);
        card.addView(title);

        svSquareView = new SvSquareView(activity);
        LinearLayout.LayoutParams svParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                165 * density
        );
        svParams.bottomMargin = 12 * density;
        svSquareView.setLayoutParams(svParams);
        card.addView(svSquareView);

        LinearLayout controlsRow = new LinearLayout(activity);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        rowParams.bottomMargin = 14 * density;
        controlsRow.setLayoutParams(rowParams);

        previewSwatch = new View(activity);
        LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(
                34 * density,
                34 * density
        );
        swatchParams.rightMargin = 10 * density;
        previewSwatch.setLayoutParams(swatchParams);
        controlsRow.addView(previewSwatch);

        hueSeekBar = new SeekBar(activity);
        hueSeekBar.setMax(360);
        hueSeekBar.setProgress((int) hue);
        hueSeekBar.setProgressDrawable(createHueDrawable(density));
        hueSeekBar.setThumb(createThumbDrawable(density));
        LinearLayout.LayoutParams hueParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        hueParams.rightMargin = 10 * density;
        hueSeekBar.setLayoutParams(hueParams);
        controlsRow.addView(hueSeekBar);

        hexInput = new EditText(activity);
        hexInput.setSingleLine(true);
        hexInput.setTextColor(Color.parseColor("#E4E4E4"));
        hexInput.setTextSize(13f);
        hexInput.setTypeface(android.graphics.Typeface.MONOSPACE);
        hexInput.setPadding(8 * density, 6 * density, 8 * density, 6 * density);

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#252526"));
        inputBg.setCornerRadius(4 * density);
        inputBg.setStroke(1 * density, Color.parseColor("#3C3C3C"));
        hexInput.setBackgroundDrawable(inputBg);

        LinearLayout.LayoutParams hexParams = new LinearLayout.LayoutParams(
                86 * density,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        hexInput.setLayoutParams(hexParams);
        controlsRow.addView(hexInput);

        card.addView(controlsRow);

        LinearLayout buttonsRow = new LinearLayout(activity);
        buttonsRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonsRow.setGravity(Gravity.RIGHT);
        buttonsRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        Button btnCancel = new Button(activity);
        btnCancel.setText("Cancel");
        btnCancel.setTextColor(Color.parseColor("#CCCCCC"));
        btnCancel.setTextSize(12f);
        btnCancel.setBackgroundColor(Color.parseColor("#2D2D30"));
        int btnPadH = 14 * density;
        int btnPadV = 6 * density;
        btnCancel.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cancelParams.rightMargin = 8 * density;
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
        btnApply.setTextSize(12f);
        btnApply.setTypeface(null, android.graphics.Typeface.BOLD);
        btnApply.setBackgroundColor(Color.parseColor("#007ACC"));
        btnApply.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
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

        rootOverlay.addView(card);
        contentParent.addView(rootOverlay);
    }

    public void dismiss() {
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
            int density = (int) activity.getResources().getDisplayMetrics().density;
            GradientDrawable swatchBg = new GradientDrawable();
            swatchBg.setColor(color);
            swatchBg.setCornerRadius(4 * density);
            swatchBg.setStroke(1 * density, Color.parseColor("#FFFFFF"));
            previewSwatch.setBackgroundDrawable(swatchBg);
        }
        if (updateHexField && hexInput != null) {
            isUpdatingFromCode = true;
            hexInput.setText(formatHex(color));
            hexInput.setSelection(hexInput.getText().length());
            isUpdatingFromCode = false;
        }
        if (svSquareView != null) {
            svSquareView.invalidate();
        }
    }

    private GradientDrawable createHueDrawable(int density) {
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
        grad.setCornerRadius(4 * density);
        return grad;
    }

    private GradientDrawable createThumbDrawable(int density) {
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.parseColor("#FFFFFF"));
        thumb.setStroke(2 * density, Color.parseColor("#1E1E1E"));
        thumb.setSize(16 * density, 16 * density);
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
            cursorOuterPaint.setStrokeWidth(2f * getResources().getDisplayMetrics().density);
            cursorOuterPaint.setColor(Color.WHITE);

            cursorInnerPaint.setStyle(Paint.Style.STROKE);
            cursorInnerPaint.setStrokeWidth(1.5f * getResources().getDisplayMetrics().density);
            cursorInnerPaint.setColor(Color.BLACK);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(1f * getResources().getDisplayMetrics().density);
            borderPaint.setColor(Color.parseColor("#3C3C3C"));
        }

        private void rebuildBitmapIfNeeded(int w, int h) {
            if (w <= 0 || h <= 0) return;
            if (cachedBitmap == null || w != lastWidth || h != lastHeight || Math.abs(hue - lastHue) > 0.01f) {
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
            float radius = 7f * getResources().getDisplayMetrics().density;

            canvas.drawCircle(cx, cy, radius, cursorOuterPaint);
            canvas.drawCircle(cx, cy, radius - 1.5f * getResources().getDisplayMetrics().density, cursorInnerPaint);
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