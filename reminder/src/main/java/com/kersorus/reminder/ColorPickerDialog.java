package com.kersorus.reminder;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

public final class ColorPickerDialog extends DialogFragment {
    private String[] channels;
    private final SeekBar[] sliders = new SeekBar[3];
    private final TextView[] values = new TextView[3];
    private Screen screen;
    private EditText hex, name;
    private TextView preview;
    private int color;

    static void open(EditorActivity editor, int selected) {
        ColorPickerDialog picker = new ColorPickerDialog();
        Bundle args = new Bundle();
        args.putInt("color", selected);
        picker.setArguments(args);
        picker.show(editor.getFragmentManager(), "color-picker");
    }

    @Override public Dialog onCreateDialog(Bundle state) {
        screen = (Screen) getActivity();
        channels = screen.getResources().getStringArray(R.array.rgb_channels);
        color = getArguments().getInt("color");
        if (state != null) color = state.getInt("color", color);
        LinearLayout form = screen.column();
        form.setFocusableInTouchMode(true);
        screen.pad(form, 20, 8);
        preview = screen.text("", 18, screen.ink, "sans-serif-medium");
        preview.setGravity(Gravity.CENTER);
        preview.setMinHeight(screen.dp(54));
        form.addView(preview);
        for (int i = 0; i < channels.length; i++) {
            final int shift = (2 - i) * 8;
            values[i] = screen.text("", 14, screen.ink, "sans-serif");
            form.addView(values[i]);
            SeekBar slider = new SeekBar(screen);
            slider.setMax(255);
            slider.setMinimumHeight(screen.dp(40));
            slider.setContentDescription(channels[i]);
            sliders[i] = slider;
            form.addView(slider);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                    if (!fromUser) return;
                    color = (color & ~(255 << shift)) | (value << shift);
                    hex.setText(Labels.hex(color));
                    hex.setSelection(hex.length());
                }
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
        }
        form.addView(screen.text(getString(R.string.color_code), 14, screen.ink, "sans-serif-medium"));
        hex = new EditText(screen);
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setContentDescription(getString(R.string.color_code));
        hex.setSelectAllOnFocus(true);
        hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
        form.addView(hex);
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                Integer parsed = parseColor(s.toString());
                if (parsed != null) {
                    color = parsed;
                    updatePreview();
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        updatePreview();
        hex.setText(state == null ? Labels.hex(color) : state.getString("hex", Labels.hex(color)));
        name = new EditText(screen);
        name.setSingleLine(true);
        name.setHint(R.string.color_name_hint);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        if (state != null) name.setText(state.getString("name"));
        form.addView(name);
        AlertDialog dialog = new AlertDialog.Builder(screen).setTitle(R.string.custom_color)
                .setView(screen.scroll(form)).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save_color, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Integer parsed = parseColor(hex.getText().toString());
            if (parsed == null) {
                hex.setError(getString(R.string.invalid_hex));
                hex.requestFocus();
                return;
            }
            ((EditorActivity) getActivity()).chooseCustomColor(parsed, name.getText().toString());
            dismiss();
        }));
        return dialog;
    }

    private static Integer parseColor(String text) {
        if (!text.matches("#?[0-9a-fA-F]{6}")) return null;
        return Color.parseColor(text.startsWith("#") ? text : "#" + text);
    }

    private void updatePreview() {
        preview.setBackground(screen.shape(color, 12, screen.lineColor));
        preview.setTextColor(Color.luminance(color) > 0.18 ? Color.BLACK : Color.WHITE);
        preview.setText(Labels.hex(color));
        int[] rgb = {Color.red(color), Color.green(color), Color.blue(color)};
        for (int i = 0; i < rgb.length; i++) {
            sliders[i].setProgress(rgb[i]);
            values[i].setText(channels[i] + " · " + rgb[i]);
        }
    }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (hex == null || name == null) return;
        state.putInt("color", color);
        state.putString("hex", hex.getText().toString());
        state.putString("name", name.getText().toString());
    }
}
