package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.LayoutHelper;

// The moment a track is sent to start at: the check and the words of the app's own "Start at" of a
// video with the player's line under them. Moving the line turns the option on, and is heard
// (PlumaMusicPreview). It stands in the window of sharing and in the sheet of the paperclip.
@SuppressLint("ViewConstructor")
public final class PlumaMusicTimecode extends LinearLayout {
    // The height of the panel in the window of sharing, in dp, with the 9 dp of its glass around it.
    public static final int HEIGHT = 96;

    private final Theme.ResourcesProvider resourcesProvider;
    private final TL_plumaMusic.TL_plumaMusicTrack track;
    private final PlumaMusicPreview preview;
    private final Runnable changed;
    private final CheckBox2 check;
    private final TextView label, time, length;
    private final PlumaMusicLine line;
    private final FrameLayout option;
    private final boolean had;
    private int second;

    // second is where the line starts; on when the track already has this timecode.
    PlumaMusicTimecode(Context context, Theme.ResourcesProvider resourcesProvider, TL_plumaMusic.TL_plumaMusicTrack track, int second, boolean on,
                       PlumaMusicPreview preview, Runnable changed) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.track = track;
        this.preview = preview;
        this.changed = changed;
        this.second = second;
        had = on;
        setOrientation(VERTICAL);

        option = new FrameLayout(context);
        final LinearLayout words = new LinearLayout(context);
        words.setGravity(Gravity.CENTER_VERTICAL);
        check = new CheckBox2(context, 21, resourcesProvider);
        check.setColor(Theme.key_radioBackgroundChecked, Theme.key_checkboxDisabled, Theme.key_checkboxCheck);
        check.setDrawUnchecked(true);
        check.setDrawBackgroundAsArc(10);
        check.setChecked(on, false);
        label = PlumaMusicUi.textView(context, 14, false, 1);
        label.setText(LocaleController.getString(R.string.PlumaMusicStartAt));
        time = PlumaMusicUi.textView(context, 14, true, 1);
        time.setGravity(Gravity.CENTER);
        final android.view.View[] parts = LocaleController.isRTL ? new android.view.View[]{time, label, check} : new android.view.View[]{check, label, time};
        for (android.view.View part : parts) {
            if (part == check) {
                words.addView(part, LayoutHelper.createLinear(22, 22, Gravity.CENTER_VERTICAL));
            } else {
                words.addView(part, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, part == label ? 8 : 5, 0, part == label ? 0 : 0, 0));
            }
        }
        option.addView(words, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        option.setOnClickListener(v -> setOn(!check.isChecked()));

        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        line = new PlumaMusicLine(context, 5, (value, last) -> {
            this.second = PlumaMusicRules.secondAt(value, track.duration);
            if (!check.isChecked()) {
                setOn(true);
            } else {
                update();
                changed.run();
            }
            preview.move(track, this.second, last);
        });
        length = PlumaMusicUi.textView(context, 12, false, 1);
        length.setText(AndroidUtilities.formatShortDuration(track.duration));
        length.setGravity(Gravity.CENTER);
        final LinearLayout.LayoutParams wide = LayoutHelper.createLinear(0, 36, 1f, Gravity.CENTER_VERTICAL, LocaleController.isRTL ? 10 : 0, 0, LocaleController.isRTL ? 0 : 10, 0);
        if (LocaleController.isRTL) {
            row.addView(length);
            row.addView(line, wide);
        } else {
            row.addView(line, wide);
            row.addView(length);
        }
        // The line is above: at the very bottom of the window the system takes a movement along the edge
        // for its own, a change of apps.
        addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36));
        addView(option, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36));
        line.setValue(PlumaMusicRules.placeOf(second, track.duration));
        update();
    }

    private void setOn(boolean on) {
        check.setChecked(on, true);
        update();
        changed.run();
    }

    void update() {
        final boolean on = check.isChecked();
        time.setText(AndroidUtilities.formatShortDuration(second));
        label.setTextColor(PlumaMusicUi.text(resourcesProvider));
        time.setTextColor(on ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.gray(resourcesProvider));
        length.setTextColor(PlumaMusicUi.gray(resourcesProvider));
        line.setColor(on ? PlumaMusicUi.accent(resourcesProvider) : PlumaMusicUi.gray(resourcesProvider));
        option.setBackground(Theme.createRadSelectorDrawable(PlumaMusicUi.press(resourcesProvider), 8, 8));
        option.setContentDescription(label.getText() + " " + time.getText());
        line.setContentDescription(option.getContentDescription());
    }

    // The timecode to send, 0 for none.
    int get() {
        return check.isChecked() ? second : 0;
    }

    // For messages.forwardMessages: -1 leaves what the message has, which a track without a timecode
    // does not need to change; 0 takes it away.
    public int toForward() {
        return check.isChecked() ? second : had ? 0 : -1;
    }

    public void end() {
        preview.end();
    }
}
