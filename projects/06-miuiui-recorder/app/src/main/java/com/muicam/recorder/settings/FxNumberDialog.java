package com.miuicam.recorder.settings;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Filled input and paired actions for precise, in-place DSP edits. */
final class FxNumberDialog {
    interface Commit { boolean apply(String input); }

    private FxNumberDialog() {}

    static void show(Context context, AudioFxStyle style, String title, String initialValue,
                     String range, String unit, boolean signed, Commit commit) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);

        ScrollView viewport = new ScrollView(context);
        viewport.setFillViewport(true);
        viewport.setOverScrollMode(View.OVER_SCROLL_NEVER);
        viewport.setBackground(style.rounded(style.surface, 24));
        viewport.setClipToOutline(true);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(style.dp(22), style.dp(21), style.dp(22), style.dp(20));
        viewport.addView(content, -1, -2);

        TextView heading = style.heading(text(context, title, 21, style.foreground));
        content.addView(heading, -1, -2);

        LinearLayout field = new LinearLayout(context);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setPaddingRelative(style.dp(16), 0, style.dp(4), 0);
        LinearLayout.LayoutParams fieldSize = new LinearLayout.LayoutParams(-1, -2);
        fieldSize.topMargin = style.dp(17);
        field.setMinimumHeight(style.dp(56));
        content.addView(field, fieldSize);

        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | (signed ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        input.setBackground(null);
        input.setPadding(0, style.dp(12), 0, style.dp(12));
        input.setTextSize(20);
        input.setTextColor(style.foreground);
        input.setHighlightColor(style.selected);
        if (Build.VERSION.SDK_INT >= 29 && input.getTextCursorDrawable() != null) {
            android.graphics.drawable.Drawable cursor = input.getTextCursorDrawable().mutate();
            cursor.setTint(style.accent);
            input.setTextCursorDrawable(cursor);
        }
        input.setHintTextColor(style.muted);
        input.setFontFeatureSettings("tnum");
        input.setHint("输入数值");
        input.setText(initialValue);
        input.setSelectAllOnFocus(true);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.addView(input, new LinearLayout.LayoutParams(0, -2, 1));

        if (!unit.isEmpty()) {
            TextView units = text(context, unit, 13, style.muted);
            units.setPaddingRelative(style.dp(8), 0, style.dp(3), 0);
            field.addView(units, -2, -2);
        }
        Button clear = button(context, style, "×");
        clear.setTextSize(19);
        clear.setTextColor(style.muted);
        clear.setContentDescription("清除数值");
        clear.setBackground(style.press(Color.TRANSPARENT, 12));
        clear.setOnClickListener(view -> {
            input.getText().clear();
            input.requestFocus();
            InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        field.addView(clear, style.dp(44), style.dp(44));

        TextView helper = text(context, "范围 " + range, 12, style.muted);
        helper.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        helper.setPaddingRelative(style.dp(2), style.dp(8), style.dp(2), style.dp(8));
        helper.setMinHeight(style.dp(36));
        content.addView(helper, -1, -2);

        LinearLayout actions = new LinearLayout(context);
        actions.setPadding(0, style.dp(8), 0, 0);
        content.addView(actions, -1, -2);
        Button cancel = button(context, style, "取消");
        Button apply = button(context, style, "应用");
        style.action(cancel, false);
        style.action(apply, true);
        LinearLayout.LayoutParams cancelSize = new LinearLayout.LayoutParams(0, -2, 1);
        cancelSize.setMarginEnd(style.dp(10));
        actions.addView(cancel, cancelSize);
        actions.addView(apply, new LinearLayout.LayoutParams(0, -2, 1));

        final boolean[] invalid = {false};
        Runnable drawField = () -> {
            GradientDrawable background = style.rounded(style.control, 16);
            if (invalid[0] || input.hasFocus())
                background.setStroke(style.dp(1), invalid[0] ? style.error : style.focus);
            field.setBackground(background);
            clear.setVisibility(input.length() == 0 ? View.INVISIBLE : View.VISIBLE);
            helper.setTextColor(invalid[0] ? style.error : style.muted);
            helper.setText((invalid[0] ? "请输入范围内的数值  ·  " : "范围 ") + range);
        };
        input.setOnFocusChangeListener((view, focused) -> drawField.run());
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                invalid[0] = false;
                drawField.run();
            }
            @Override public void afterTextChanged(Editable value) { }
        });
        Runnable submit = () -> {
            if (commit.apply(input.getText().toString())) {
                dialog.dismiss();
            } else {
                invalid[0] = true;
                drawField.run();
            }
        };
        cancel.setOnClickListener(view -> dialog.dismiss());
        apply.setOnClickListener(view -> submit.run());
        input.setOnEditorActionListener((view, action, key) -> {
            if (action != EditorInfo.IME_ACTION_DONE
                    && (key == null || key.getKeyCode() != KeyEvent.KEYCODE_ENTER || key.getAction() != KeyEvent.ACTION_UP))
                return false;
            submit.run();
            return true;
        });

        dialog.setContentView(viewport);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(.42f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        input.requestFocus();
        drawField.run();
        dialog.show();
        if (window != null) {
            int available = style.dp(context.getResources().getConfiguration().screenWidthDp);
            window.setLayout(Math.min(style.dp(420), Math.max(style.dp(210), available - style.dp(32))), -2);
        }
        input.selectAll();
    }

    private static TextView text(Context context, String value, int size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private static Button button(Context context, AudioFxStyle style, String label) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setMinimumHeight(style.dp(45));
        button.setPadding(style.dp(5), style.dp(8), style.dp(5), style.dp(8));
        button.setSingleLine();
        button.setEllipsize(TextUtils.TruncateAt.END);
        return button;
    }
}
