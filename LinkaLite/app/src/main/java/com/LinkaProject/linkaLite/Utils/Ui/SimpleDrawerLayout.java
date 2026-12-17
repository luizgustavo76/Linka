package com.LinkaProject.linkaLite;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.TranslateAnimation;
import android.widget.FrameLayout;

public class SimpleDrawerLayout extends FrameLayout {

    private View scrimView;
    private View drawerView;
    private boolean isOpen = false;
    private boolean isAnimating = false;

    public SimpleDrawerLayout(Context context) {
        super(context);
    }

    public SimpleDrawerLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        if (getChildCount() >= 2) {
            drawerView = getChildAt(1);

            scrimView = new View(getContext());
            scrimView.setBackgroundColor(Color.parseColor("#88000000"));
            scrimView.setVisibility(View.GONE);
            scrimView.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeDrawer();
                }
            });

            addView(scrimView, 1, new LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.FILL_PARENT));
            drawerView.setVisibility(View.GONE);
        }
    }

    public boolean isDrawerOpen() {
        return isOpen;
    }

    public void openDrawer() {
        if (isOpen || isAnimating || drawerView == null) return;
        isAnimating = true;
        scrimView.setVisibility(View.VISIBLE);
        drawerView.setVisibility(View.VISIBLE);

        int width = drawerView.getWidth() > 0 ? drawerView.getWidth() : 260;
        TranslateAnimation anim = new TranslateAnimation(-width, 0, 0, 0);
        anim.setDuration(180);
        anim.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation a) {}
            @Override public void onAnimationRepeat(Animation a) {}
            @Override
            public void onAnimationEnd(Animation a) {
                isOpen = true;
                isAnimating = false;
            }
        });
        drawerView.startAnimation(anim);
    }

    public void closeDrawer() {
        if (!isOpen || isAnimating || drawerView == null) return;
        isAnimating = true;

        int width = drawerView.getWidth() > 0 ? drawerView.getWidth() : 260;
        TranslateAnimation anim = new TranslateAnimation(0, -width, 0, 0);
        anim.setDuration(160);
        anim.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation a) {}
            @Override public void onAnimationRepeat(Animation a) {}
            @Override
            public void onAnimationEnd(Animation a) {
                drawerView.setVisibility(View.GONE);
                scrimView.setVisibility(View.GONE);
                isOpen = false;
                isAnimating = false;
            }
        });
        drawerView.startAnimation(anim);
    }
}