package com.ak.neardrop;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;

final class MobileUi {
    static int dp(Context c, int n) {
        return Math.round(n * c.getResources().getDisplayMetrics().density);
    }

    static EditText pin(Context context, int ink, int muted, int fill, int accent) {
        EditText field = new EditText(context);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setHint("000000");
        field.setContentDescription("Six-digit code");
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setGravity(Gravity.CENTER);
        field.setTextSize(28);
        field.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        field.setFontFeatureSettings("tnum");
        field.setLetterSpacing(.18f);
        field.setMinHeight(dp(context,68));
        GradientDrawable surface = new GradientDrawable();
        surface.setCornerRadius(dp(context,16));
        surface.setColor(fill);
        field.setBackground(surface);
        field.setOnFocusChangeListener((v,on)->surface.setStroke(on?dp(context,2):0,accent));
        return field;
    }

    static void pair(LinearLayout row, View first, View second) {
        Context context = row.getContext();
        boolean stack = context.getResources().getConfiguration().fontScale > 1.25f
                || context.getResources().getConfiguration().screenWidthDp < 320 * context.getResources().getConfiguration().fontScale;
        row.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams params = stack ? new LinearLayout.LayoutParams(-1,-2)
                : new LinearLayout.LayoutParams(0,-2,1);
        row.addView(first,params);
        LinearLayout.LayoutParams other = new LinearLayout.LayoutParams(params);
        if(stack) other.topMargin=dp(context,10);
        else other.setMarginStart(dp(context,12));
        row.addView(second,other);
    }
}
