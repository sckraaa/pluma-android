package org.telegram.pluma.music;

import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.PhotoViewer;

import java.util.ArrayList;
import java.util.Collections;

// The clip of a track: the server gives it as a video of its own (plumaMusic.getTrackClip), which
// plays in the app's viewer of videos. The server may have to fetch it first, for 10 to 15 seconds:
// the user sees that it is being prepared and can go away.
public final class PlumaMusicClip extends MessageObject {
    private final long track;
    private final CharSequence names;

    private PlumaMusicClip(int account, TLRPC.Message message, TL_plumaMusic.TL_plumaMusicTrack track) {
        super(account, message, false, false);
        this.track = track.id;
        names = PlumaMusicUi.join(track.performer, track.title);
    }

    // Under the title of the viewer, where a message has its date; null for any other video.
    public static CharSequence subtitle(MessageObject message) {
        return message instanceof PlumaMusicClip ? ((PlumaMusicClip) message).names : null;
    }

    private static PlumaMusicClip of(int account, TL_plumaMusic.TL_plumaMusicTrack track, TLRPC.Document document) {
        final TLRPC.TL_message message = new TLRPC.TL_message();
        final long me = UserConfig.getInstance(account).getClientUserId();
        message.id = SharedConfig.getLastLocalId();
        message.peer_id = message.from_id = MessagesController.getInstance(account).getPeer(me);
        message.noforwards = true;
        message.message = "";
        message.media = new TLRPC.TL_messageMediaDocument();
        message.media.flags = TLObject.FLAG_0;
        message.media.document = document;
        return new PlumaMusicClip(account, message, track);
    }

    // One request at a time; it ends with the viewer, an error or the user's "back".
    private static final class Asking {
        final int account;
        final TL_plumaMusic.TL_plumaMusicTrack track;
        final Utilities.Callback2<TLRPC.Document, String> done;
        final long since = SystemClock.elapsedRealtime();
        int attempts, request;
        boolean over;

        Asking(int account, TL_plumaMusic.TL_plumaMusicTrack track, Utilities.Callback2<TLRPC.Document, String> done) {
            this.account = account;
            this.track = track;
            this.done = done;
        }

        void ask() {
            if (over) {
                return;
            }
            final TL_plumaMusic.TL_getTrackClip method = new TL_plumaMusic.TL_getTrackClip();
            method.id = track.id;
            request = PlumaMusicApi.send(account, method, (document, error) -> {
                request = 0;
                if (over) {
                    return;
                }
                if (document != null) {
                    over = true;
                    done.run(document, null);
                    return;
                }
                final long wait = PlumaMusicRules.afterError(error, ++attempts, SystemClock.elapsedRealtime() - since);
                if (wait < 0) {
                    over = true;
                    done.run(null, error);
                } else {
                    AndroidUtilities.runOnUIThread(this::ask, wait);
                }
            });
        }

        void cancel() {
            over = true;
            PlumaMusicApi.cancel(account, request);
        }
    }

    // How far the server is it does not say: a circle that turns, not a line of percents.
    private static View preparing(Context context) {
        final LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(14), AndroidUtilities.dp(20), AndroidUtilities.dp(14));
        final RadialProgressView circle = new RadialProgressView(context);
        circle.setSize(AndroidUtilities.dp(26));
        circle.setProgressColor(Theme.getColor(Theme.key_dialogTextBlue));
        final TextView text = PlumaMusicUi.textView(context, 16, false, 1);
        text.setText(LocaleController.getString(R.string.PlumaMusicClipPreparing));
        text.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        final View[] parts = LocaleController.isRTL ? new View[]{text, circle} : new View[]{circle, text};
        for (View part : parts) {
            row.addView(part, part == circle ? LayoutHelper.createLinear(32, 32, Gravity.CENTER_VERTICAL) : LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 14, 0, 14, 0));
        }
        return row;
    }

    static void open(BottomSheet over, int account, TL_plumaMusic.TL_plumaMusicTrack track) {
        final AlertDialog progress = new AlertDialog.Builder(over.getContext()).setView(preparing(over.getContext())).create();
        final Asking asking = new Asking(account, track, (document, error) -> {
            progress.dismiss();
            if (document != null) {
                watch(account, track, document);
            } else {
                BulletinFactory.of(over.topBulletinContainer, null).createErrorBulletin(PlumaMusicRules.PREPARING.equals(error) || PlumaMusicRules.floodWait(error) > 0
                        ? PlumaMusicApi.message(error, R.string.PlumaMusicClipUnavailable) : LocaleController.getString(R.string.PlumaMusicClipUnavailable)).show();
            }
        });
        progress.setCanCancel(true);
        progress.setOnCancelListener(dialog -> asking.cancel());
        progress.showDelayed(500);
        asking.ask();
    }

    private static void watch(int account, TL_plumaMusic.TL_plumaMusicTrack track, TLRPC.Document document) {
        if (LaunchActivity.instance == null) {
            return;
        }
        // The clip has the same music: the track waits, and goes on when the viewer is closed.
        final MediaController controller = MediaController.getInstance();
        final MessageObject playing = controller.getPlayingMessageObject();
        final boolean played = playing != null && !controller.isMessagePaused();
        if (played) {
            controller.pauseMessage(playing);
        }
        final PhotoViewer viewer = PhotoViewer.getInstance();
        viewer.setParentActivity(LaunchActivity.instance);
        viewer.openPhoto(new ArrayList<>(Collections.singletonList((MessageObject) of(account, track, document))), 0, 0, 0, 0, new PhotoViewer.EmptyPhotoViewerProvider() {
            @Override
            public void onClose() {
                if (played && controller.getPlayingMessageObject() == playing && controller.isMessagePaused()) {
                    controller.playMessage(playing);
                }
            }
        });
    }

    // The file_reference of the clip has expired: it is asked for again (PlumaMusicPlayer.requestReference).
    static boolean requestReference(Object message, Utilities.Callback2<TLObject, TLRPC.TL_error> done) {
        if (!(message instanceof PlumaMusicClip)) {
            return false;
        }
        final PlumaMusicClip clip = (PlumaMusicClip) message;
        final TL_plumaMusic.TL_plumaMusicTrack track = new TL_plumaMusic.TL_plumaMusicTrack();
        track.id = clip.track;
        AndroidUtilities.runOnUIThread(() -> new Asking(clip.currentAccount, track, (document, error) -> {
            TLRPC.TL_error answer = null;
            if (document != null) {
                clip.messageOwner.media.document = document;
            } else {
                answer = new TLRPC.TL_error();
                answer.code = 400;
                answer.text = error;
            }
            final TLRPC.TL_error failure = answer;
            Utilities.stageQueue.postRunnable(() -> done.run(document, failure));
        }).ask());
        return true;
    }
}
