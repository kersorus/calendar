package com.kersorus.reminder;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

class Screen extends Activity {
    int paper = 0xFFFCF8F3, surface = Color.WHITE, ink = 0xFF302431, muted = 0xFF655A62,
            accent = 0xFF622C53, tint = 0xFFF2E5EC, lineColor = 0xFFDED2D4, peach = 0xFFF9E6D7,
            outline = 0xFFA38A98, onAccent = Color.WHITE, errorColor = 0xFFA42832;
    private boolean dark;
    private Locale displayedLocale;
    static final int FILL = -1, WRAP = -2;
    LinearLayout root;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        Configuration config = AppLanguage.override(base);
        if (config != null) applyOverrideConfiguration(config);
        // Native date and time pickers also consult the process locale.
        Locale locale = Labels.locale(this);
        if (!locale.equals(Locale.getDefault())) Locale.setDefault(locale);
    }

    @Override protected void onCreate(Bundle state) {
        displayedLocale = Labels.locale(this);
        dark = ReminderOptions.dark(this);
        setTheme(dark ? R.style.ReminderDark : R.style.ReminderTheme);
        if (dark) {
            paper = 0xFF1C181C; surface = 0xFF282228; ink = 0xFFF6EDF3; muted = 0xFFCEC0C9;
            accent = 0xFFEDB6DC; onAccent = 0xFF45233C; tint = 0xFF42323E;
            lineColor = 0xFF554751; outline = 0xFF9D8997; peach = 0xFF483633; errorColor = 0xFFFFB4AB;
        }
        super.onCreate(state);
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attrs);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        } else {
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | (dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        }
        root = column();
        root.setBackgroundColor(paper);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            } else {
                int left = insets.getSystemWindowInsetLeft(), right = insets.getSystemWindowInsetRight();
                int top = insets.getSystemWindowInsetTop(), bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                    left = Math.max(left, insets.getDisplayCutout().getSafeInsetLeft());
                    right = Math.max(right, insets.getDisplayCutout().getSafeInsetRight());
                    top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
                    bottom = Math.max(bottom, insets.getDisplayCutout().getSafeInsetBottom());
                }
                view.setPadding(left, top, right, bottom);
            }
            return insets;
        });
        setContentView(root);
        root.post(this::systemBarIcons);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) systemBarIcons();
    }

    private void systemBarIcons() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (controller != null) controller.setSystemBarsAppearance(dark ? 0 : light, light);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (dark != ReminderOptions.dark(this) || !displayedLocale.equals(AppLanguage.effective(this))) recreate();
    }

    int dp(float value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    LinearLayout row() {
        LinearLayout result = new LinearLayout(this);
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }

    void pad(View view, int x, int y) {
        view.setPadding(dp(x), dp(y), dp(x), dp(y));
    }

    LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, WRAP, 1);
    }

    void gap(LinearLayout parent, int size) {
        View space = new View(this);
        parent.addView(space, dp(size), dp(size));
    }

    TextView text(String value, int size, int color, String family) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(family, Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
    }

    GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    void touch(View view, int color, int radius, int stroke) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26765A72),
                shape(color, radius, stroke), shape(surface, radius, 0)));
        view.setFocusable(true);
    }

    Button button(String label, boolean primary, Runnable click) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextSize(15);
        view.setTextColor(primary ? onAccent : accent);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setStateListAnimator(null);
        view.setLetterSpacing(0);
        touch(view, primary ? accent : tint, 15, 0);
        pad(view, 12, 8);
        view.setOnClickListener(v -> click.run());
        return view;
    }

    ImageButton iconButton(int resource, String label, Runnable click) {
        ImageButton view = new ImageButton(this);
        view.setContentDescription(label);
        view.setImageResource(resource);
        view.setColorFilter(accent);
        touch(view, Color.TRANSPARENT, 24, 0);
        pad(view, 12, 12);
        view.setOnClickListener(v -> click.run());
        return view;
    }

    ScrollView scroll(View content) {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.addView(content);
        return scroll;
    }

    LinearLayout section(LinearLayout parent, String title) {
        gap(parent, 12);
        LinearLayout box = column();
        box.setBackground(shape(surface, 18, lineColor));
        pad(box, 16, 14);
        if (title != null) {
            TextView heading = text(title, 21, ink, "serif");
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            box.addView(heading);
            gap(box, 4);
        }
        parent.addView(box, FILL, WRAP);
        return box;
    }

    TextView label(LinearLayout parent, String value) {
        gap(parent, 10);
        TextView label = text(value, 16, ink, "sans-serif");
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        parent.addView(label);
        gap(parent, 6);
        return label;
    }

    void outlineField(View field) {
        StateListDrawable outlineStates = new StateListDrawable();
        GradientDrawable focused = shape(surface, 10, accent);
        focused.setStroke(dp(2), accent);
        outlineStates.addState(new int[]{android.R.attr.state_focused}, focused);
        outlineStates.addState(new int[0], shape(surface, 10, outline));
        field.setBackground(new RippleDrawable(ColorStateList.valueOf(0x247F6477), outlineStates, null));
    }

    Button pickerButton(Runnable click) {
        Button button = button("", false, click);
        outlineField(button);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand, 0);
        button.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        pad(button, 12, 8);
        return button;
    }

    Spinner choices(LinearLayout parent, String description, String[] options, int selected) {
        FrameLayout field = new FrameLayout(this);
        Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setContentDescription(description);
        spinner.setMinimumHeight(dp(48));
        outlineField(spinner);
        spinner.setPaddingRelative(dp(8), dp(4), dp(38), dp(4));
        spinner.setSelection(selected);
        field.addView(spinner, FILL, WRAP);
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_expand);
        arrow.setColorFilter(accent);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams end = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.END | Gravity.CENTER_VERTICAL);
        end.setMarginEnd(dp(12));
        field.addView(arrow, end);
        parent.addView(field);
        return spinner;
    }
}
