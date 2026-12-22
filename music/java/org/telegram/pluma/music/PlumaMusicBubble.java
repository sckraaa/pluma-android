package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.Paint;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.Theme;

// A track in a bubble of a chat (ChatMessageCell and ChatMessageAudio, by the edits of ci/patch.py),
// by the owner's rules: nobody moves its line, neither the sender nor the reader; one that was sent
// with a timecode shows the line at once, at the timecode, with the time under it, and goes back to
// that when the strip of the player is closed; one without shows the line while it plays.
public final class PlumaMusicBubble {
    // What a line of its own adds to the height of the app's music message, in dp.
    public static final int LINE = 16;

    private PlumaMusicBubble() {
    }

    public static boolean hasTimecode(MessageObject message) {
        return PlumaMusicMedia.startOf(message) > 0;
    }

    // The second the caption under the line tells.
    public static int second(MessageObject message, int playing) {
        return MediaController.getInstance().isPlayingMessage(message) ? playing : PlumaMusicMedia.startOf(message);
    }

    public static String time(MessageObject message, int second, int duration) {
        return hasTimecode(message) ? AndroidUtilities.formatShortDuration(second) : AndroidUtilities.formatShortDuration(second, duration);
    }

    // Where the line stands, 0..1.
    public static float progress(MessageObject message) {
        if (!hasTimecode(message) || MediaController.getInstance().isPlayingMessage(message)) {
            return message.audioProgress;
        }
        return Math.max(0, PlumaMusicRules.startFraction(PlumaMusicMedia.startOf(message), message.getDuration()));
    }

    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // The line itself, in the box of the app's own of this width and height: from under the first
    // letter of the names, and without a knob, for there is nothing to move.
    public static void drawLine(Canvas canvas, MessageObject message, float width, float height, int color) {
        final float left = dp(11), right = width - dp(9), top = height / 2 - dpf2(1.5f), bottom = height / 2 + dpf2(1.5f), r = dpf2(1.5f);
        paint.setColor(Theme.multAlpha(color, 0.3f));
        canvas.drawRoundRect(left, top, right, bottom, r, r, paint);
        final float at = left + (right - left) * Math.max(0, Math.min(1, progress(message)));
        if (at - left > r) {
            paint.setColor(color);
            canvas.drawRoundRect(left, top, at, bottom, r, r, paint);
        }
    }

    // The button turns while the server prepares the track the user has asked for here.
    public static boolean isWaiting(MessageObject message) {
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        return playing != null && message != null && playing.getId() == message.getId() && playing.getDialogId() == message.getDialogId()
                && PlumaMusicPlayer.isWaiting(playing);
    }
}
