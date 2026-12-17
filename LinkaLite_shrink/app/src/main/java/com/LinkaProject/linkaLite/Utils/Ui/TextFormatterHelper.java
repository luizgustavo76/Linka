package com.LinkaProject.linkaLite;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;

import com.LinkaProject.linkaLite.Activitys.community.CommunityRedirect;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TextFormatterHelper {

    private static final Pattern COMMUNITY_PATTERN = Pattern.compile("l/([a-zA-Z0-9_]+(@[a-zA-Z0-9_.-]+)?)");
    private static final Pattern MENTION_PATTERN = Pattern.compile("@([a-zA-Z0-9_]+(@[a-zA-Z0-9_.-]+)?)");

    public static void highlightMentions(final Context context, TextView textView, String text) {
        if (textView == null || text == null) return;
        SpannableString spannableString = new SpannableString(text);
        Matcher matcher = MENTION_PATTERN.matcher(text);

        while (matcher.find()) {
            final String mention = matcher.group();
            int start = matcher.start();
            int end = matcher.end();

            ClickableSpan clickableSpan = new ClickableSpan() {
                @Override
                public void onClick(View widget) {
                    Intent intent = new Intent(context, ViewProfile.class);
                    intent.putExtra("usernameProfile", mention);
                    context.startActivity(intent);
                }

                @Override
                public void updateDrawState(TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setColor(Color.parseColor("#0066CC"));
                    ds.setUnderlineText(false);
                }
            };

            spannableString.setSpan(clickableSpan, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        textView.setText(spannableString);
        textView.setMovementMethod(LinkMovementMethod.getInstance());
    }

    public static void highlightCommunities(final Context context, TextView textView, String text) {
        if (textView == null) return;
        if (text == null) {
            textView.setText("");
            return;
        }

        SpannableString spannableString = new SpannableString(text);
        Matcher matcher = COMMUNITY_PATTERN.matcher(text);

        while (matcher.find()) {
            final String communityName = matcher.group(1);
            int start = matcher.start();
            int end = matcher.end();

            ClickableSpan clickableSpan = new ClickableSpan() {
                @Override
                public void onClick(View widget) {
                    Intent intent = new Intent(context, CommunityRedirect.class);
                    intent.putExtra("reference_name", communityName);
                    context.startActivity(intent);
                }

                @Override
                public void updateDrawState(TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setColor(Color.parseColor("#0066CC"));
                    ds.setUnderlineText(false);
                }
            };

            spannableString.setSpan(clickableSpan, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        textView.setText(spannableString);
        textView.setMovementMethod(LinkMovementMethod.getInstance());
    }
}