package io.github.celozis.kzscrolling;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.Consumer;

/** Edits an isolated draft; it affects neither feed nor preview until Save. */
final class ThresholdDialog {
    static void show(Activity activity, GestureThresholds current, Consumer<GestureThresholds> apply) {
        GestureThresholds[] draft = {current};
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        body.setPadding(inset, inset, inset, inset);
        scroll.addView(body);
        TextView note = new TextView(activity);
        note.setText(R.string.cal_thresholds_hint);
        body.addView(note);

        String[] names = activity.getResources().getStringArray(R.array.cal_threshold_names);
        SeekBar[] sliders = new SeekBar[GestureThresholds.COUNT];
        float[] initial = current.values();
        for (int i = 0; i < sliders.length; i++) {
            int slot = i;
            float min = GestureThresholds.min(slot);
            float step = slot < 5 ? .5f : 1f;
            TextView label = new TextView(activity);
            label.setTextSize(15);
            body.addView(label);
            SeekBar bar = new SeekBar(activity);
            bar.setMax(Math.round((GestureThresholds.max(slot) - min) / step));
            bar.setProgress(Math.round((initial[slot] - min) / step));
            Runnable refresh = () -> {
                float value = draft[0].values()[slot];
                String text = activity.getString(R.string.cal_threshold_row,
                        names[slot], CalibrationLabels.number(value), slot < 5 ? "°" : "%");
                label.setText(text);
                bar.setContentDescription(text);
            };
            refresh.run();
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onStartTrackingTouch(SeekBar seek) {}
                @Override public void onStopTrackingTouch(SeekBar seek) {}
                @Override public void onProgressChanged(SeekBar seek, int progress, boolean user) {
                    draft[0] = draft[0].with(slot, min + progress * step);
                    refresh.run();
                }
            });
            body.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            sliders[i] = bar;
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.cal_thresholds).setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.cal_reset_thresholds, null)
                .setPositiveButton(R.string.cal_save_thresholds, (d, which) -> apply.accept(draft[0]))
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            float[] defaults = GestureThresholds.defaults().values();
            draft[0] = GestureThresholds.defaults();
            for (int i = 0; i < sliders.length; i++)
                sliders[i].setProgress(Math.round((defaults[i] - GestureThresholds.min(i)) / (i < 5 ? .5f : 1f)));
        }));
        dialog.show();
    }
}
