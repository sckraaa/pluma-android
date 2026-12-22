package org.telegram.pluma.music;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;

// What is heard while the timecode of a track is chosen: the track that plays is rewound, any other
// plays from the chosen place, and what played before comes back, at its place, when the window of
// sending closes, whether the track was sent or not.
final class PlumaMusicPreview {
    // The finger moves the line many times a second, the player goes to a place a few.
    private static final long EVERY_MS = 200;

    private final int account;
    // What played before another track was tried; null for silence.
    private MediaController.PlumaPlayback before;
    private MessageObject tried;
    private TL_plumaMusic.TL_plumaMusicTrack track;
    private int second;
    private boolean planned;

    // The server is not told of a track that is only tried, and others do not see it.
    private static PlumaMusicPreview active;

    PlumaMusicPreview(int account) {
        this.account = account;
    }

    static boolean isTried(MessageObject message) {
        return active != null && message != null && active.tried == message;
    }

    // The line of the track stands at this second now; last when the finger has left it.
    void move(TL_plumaMusic.TL_plumaMusicTrack track, int second, boolean last) {
        this.track = track;
        this.second = second;
        if (last) {
            AndroidUtilities.cancelRunOnUIThread(go);
            planned = false;
            go();
        } else if (!planned) {
            planned = true;
            AndroidUtilities.runOnUIThread(go, EVERY_MS);
        }
    }

    private final Runnable go = () -> {
        planned = false;
        go();
    };

    private void go() {
        final MediaController controller = MediaController.getInstance();
        if (before != null && isOf(before.message)) {
            // Back to the track that played before the trial: it is rewound, and nothing is left to restore.
            final MediaController.PlumaPlayback back = before;
            forget();
            back.progress = fraction(back.message);
            back.paused = false;
            controller.restorePlumaPlayback(back);
            return;
        }
        final PlumaMusicFile playing = PlumaMusicPlayer.current();
        if (playing != null && playing.track.id == track.id) {
            if (PlumaMusicPlayer.isWaiting()) {
                playing.startAt = second;
            } else {
                controller.seekToProgress(playing.message, fraction(playing.message));
                if (controller.isMessagePaused()) {
                    controller.playMessage(playing.message);
                }
            }
            return;
        }
        if (tried == null) {
            before = controller.savePlumaPlayback();
        }
        final PlumaMusicQueue one = new PlumaMusicQueue(account, "", java.util.Collections.singletonList(track), null);
        one.setGoesOn(false);
        tried = one.list.get(0);
        active = this;
        PlumaMusicFile.of(tried).startAt = second;
        controller.playPlumaQueue(one, tried);
    }

    private boolean isOf(MessageObject message) {
        final PlumaMusicFile file = PlumaMusicFile.of(message);
        return file != null && file.track.id == track.id;
    }

    private float fraction(MessageObject message) {
        return Math.max(0, PlumaMusicRules.startFraction(second, message.getDuration()));
    }

    private void forget() {
        before = null;
        tried = null;
        if (active == this) {
            active = null;
        }
    }

    // The window has closed.
    void end() {
        AndroidUtilities.cancelRunOnUIThread(go);
        planned = false;
        if (tried == null) {
            return;
        }
        final MediaController controller = MediaController.getInstance();
        final MediaController.PlumaPlayback back = before;
        final boolean ours = controller.getPlayingMessageObject() == tried || controller.getPlayingMessageObject() == null;
        forget();
        if (!ours) {
            return; // something else was started meanwhile
        }
        if (back == null) {
            controller.cleanupPlayer(true, true);
        } else {
            controller.restorePlumaPlayback(back);
        }
    }
}
