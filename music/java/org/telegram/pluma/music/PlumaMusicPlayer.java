package org.telegram.pluma.music;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// The section's side of the app's player (MediaController), which plays a track of the section as it
// plays any music: in the background, on the lock screen, with the system's controls. The player
// turns here, by the edits of ci/patch.py, for what it cannot know: a track has no file until
// plumaMusic.getTrackFile gives one, which the server may still be fetching, and the file's
// file_reference is renewed by the same method. It also tells the server what plays
// (plumaMusic.reportPlayback).
public final class PlumaMusicPlayer implements NotificationCenter.NotificationCenterDelegate {
    private static PlumaMusicPlayer instance;

    static PlumaMusicPlayer getInstance() {
        if (instance == null) {
            instance = new PlumaMusicPlayer();
        }
        return instance;
    }

    private PlumaMusicPlayer() {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            final NotificationCenter center = NotificationCenter.getInstance(account);
            center.addObserver(this, NotificationCenter.messagePlayingDidStart);
            center.addObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
            center.addObserver(this, NotificationCenter.messagePlayingDidReset);
            center.addObserver(this, NotificationCenter.messagePlayingDidSeek);
            center.addObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
        }
    }

    // --- What the section plays ---

    // The section's track the player is at, playing, paused or waiting for its file.
    static PlumaMusicMessage current() {
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        return playing instanceof PlumaMusicMessage ? (PlumaMusicMessage) playing : null;
    }

    static boolean isCurrent(long trackId) {
        final PlumaMusicMessage message = current();
        return message != null && message.track.id == trackId;
    }

    // The current track waits for the server to have its file.
    static boolean isWaiting() {
        return current() != null && MediaController.getInstance().isDownloadingCurrentMessage();
    }

    static boolean isPlaying() {
        return current() != null && !MediaController.getInstance().isMessagePaused();
    }

    // Plays tracks from the one at index on; from names where they are of, and more gives what
    // follows the last one (null: nothing does). startAt is in seconds.
    void play(int account, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, int index, CharSequence from,
              PlumaMusicQueue.Loader more, int startAt) {
        final TL_plumaMusic.TL_plumaMusicTrack first = tracks.get(index);
        if (first.unavailable) {
            tell(PlumaMusicRules.TRACK_UNAVAILABLE);
            return;
        }
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> playable = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < tracks.size(); i++) {
            if (i == index) {
                start = playable.size();
            }
            if (!tracks.get(i).unavailable) {
                playable.add(tracks.get(i));
            }
        }
        failures = 0;
        final PlumaMusicQueue queue = new PlumaMusicQueue(account, from, playable, more);
        final PlumaMusicMessage message = (PlumaMusicMessage) queue.list.get(start);
        message.startAt = startAt;
        MediaController.getInstance().playPlumaQueue(queue, message);
    }

    // Plays tracks in their order, or shuffled: the switch is the player's own.
    void playAll(int account, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean shuffle, CharSequence from, PlumaMusicQueue.Loader more) {
        final ArrayList<Integer> playable = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) {
            if (!tracks.get(i).unavailable) {
                playable.add(i);
            }
        }
        if (playable.isEmpty()) {
            tell(PlumaMusicRules.TRACK_UNAVAILABLE);
            return;
        }
        MediaController.getInstance().setPlaybackOrderType(shuffle ? 2 : 0);
        play(account, tracks, playable.get(shuffle ? Utilities.random.nextInt(playable.size()) : 0), from, more, 0);
    }

    // The play button of the current track.
    void toggle() {
        final PlumaMusicMessage message = current();
        if (message == null || isWaiting()) {
            return;
        }
        if (MediaController.getInstance().isMessagePaused()) {
            MediaController.getInstance().playMessage(message);
        } else {
            MediaController.getInstance().pauseMessage(message);
        }
    }

    // Puts tracks after the current one, or at the end of the queue; with nothing of the section
    // playing they start one.
    void enqueue(int account, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean atEnd) {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> playable = new ArrayList<>();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            if (!track.unavailable) {
                playable.add(track);
            }
        }
        if (playable.isEmpty()) {
            tell(PlumaMusicRules.TRACK_UNAVAILABLE);
            return;
        }
        final PlumaMusicMessage message = current();
        final PlumaMusicQueue queue = queue();
        if (message == null || queue == null || queue.currentAccount != account) {
            play(account, playable, 0, LocaleController.getString(R.string.PlumaMusic), null, 0);
            return;
        }
        queue.add(playable, message, atEnd);
        BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, LocaleController.getString(atEnd ? R.string.PlumaMusicAddedToQueue : R.string.PlumaMusicPlaysNext)).show();
    }

    private static PlumaMusicQueue queue() {
        final Object list = MediaController.getInstance().currentSavedMusicList;
        return list instanceof PlumaMusicQueue ? (PlumaMusicQueue) list : null;
    }

    private static void tell(String error) {
        BulletinFactory.global().createErrorBulletin(PlumaMusicApi.message(error, R.string.PlumaMusicPlayFailed)).show();
    }

    // --- What the player asks (ci/patch.py) ---

    public static boolean isTrack(MessageObject message) {
        return message instanceof PlumaMusicMessage;
    }

    // The track of message is current and waits for its file.
    public static boolean isWaiting(MessageObject message) {
        return isTrack(message) && message == current() && isWaiting();
    }

    // A line of the player's screens about message: shown, or that the track is being prepared.
    public static String line(MessageObject message, String shown) {
        return isWaiting(message) ? LocaleController.getString(R.string.PlumaMusicPreparing) : shown;
    }

    // The player is about to play message. True: the track has no file yet; the player shows that it
    // waits, as for a file it downloads, and is called again when the file is known.
    public static boolean prepare(MessageObject message) {
        if (!(message instanceof PlumaMusicMessage)) {
            return false;
        }
        final PlumaMusicMessage track = (PlumaMusicMessage) message;
        final PlumaMusicPlayer player = getInstance();
        if (track.ready || track.attachPathExists) {
            if (track.startAt > 0) {
                track.forceSeekTo = PlumaMusicRules.startFraction(track.startAt, track.getDuration());
                track.startAt = 0;
            }
            return false;
        }
        if (track.track.unavailable) {
            AndroidUtilities.runOnUIThread(() -> player.failed(track, PlumaMusicRules.TRACK_UNAVAILABLE));
            return true;
        }
        if (!track.playWhenReady) {
            track.playWhenReady = true;
            player.ask(track, (document, error) -> {
                track.playWhenReady = false;
                if (MediaController.getInstance().getPlayingMessageObject() != track) {
                    return; // the user is at another one by now
                }
                if (document != null) {
                    MediaController.getInstance().replayPlumaTrack(track);
                } else {
                    player.failed(track, error);
                }
            });
        }
        return true;
    }

    // The track after the current one: its file is asked for ahead, and downloaded where the user
    // lets the next track be. False: not a track of the section.
    public static boolean prefetch(MessageObject message, boolean download) {
        if (!(message instanceof PlumaMusicMessage)) {
            return false;
        }
        final PlumaMusicMessage track = (PlumaMusicMessage) message;
        final PlumaMusicPlayer player = getInstance();
        player.ahead = track;
        if (track.track.unavailable) {
            return true;
        }
        if (track.ready) {
            player.download(track, download);
        } else if (track.waiters.isEmpty()) {
            player.ask(track, (document, error) -> {
                if (document != null) {
                    player.download(track, download);
                }
                // An error is told when the track's turn comes and it is asked for again.
            });
        }
        return true;
    }

    private void download(PlumaMusicMessage track, boolean allowed) {
        if (allowed && !track.mediaExists && !track.attachPathExists) {
            FileLoader.getInstance(track.currentAccount).loadFile(track.getDocument(), track, FileLoader.PRIORITY_LOW, 0);
        }
    }

    // The file_reference of a track's file has expired: the track is asked for again. False: not a
    // track of the section. done gets the document on the stage queue; one with another id is a new
    // file of the track, which the download under way cannot use: the player starts it anew from
    // where it is.
    public static boolean requestReference(Object message, Utilities.Callback2<TLObject, TLRPC.TL_error> done) {
        if (!(message instanceof PlumaMusicMessage)) {
            return false;
        }
        final PlumaMusicMessage track = (PlumaMusicMessage) message;
        AndroidUtilities.runOnUIThread(() -> {
            final long old = track.getDocument().id;
            track.renewing = true;
            getInstance().ask(track, (document, error) -> {
                track.renewing = false;
                TLRPC.TL_error answer = null;
                if (document == null) {
                    answer = new TLRPC.TL_error();
                    answer.code = 400;
                    answer.text = error;
                }
                final TLRPC.TL_error failure = answer;
                Utilities.stageQueue.postRunnable(() -> done.run(document, failure));
                if (MediaController.getInstance().getPlayingMessageObject() != track) {
                    return;
                }
                if (document == null) {
                    getInstance().failed(track, error);
                } else if (document.id != old) {
                    MediaController.getInstance().replayPlumaTrack(track);
                }
            });
        });
        return true;
    }

    // The picture of a track for the player's screens, null for any other message or none.
    public static ImageLocation cover(MessageObject message, int side) {
        if (!(message instanceof PlumaMusicMessage)) {
            return null;
        }
        final TLRPC.Photo photo = ((PlumaMusicMessage) message).track.cover;
        return photo == null ? null : ImageLocation.getForPhoto(FileLoader.getClosestPhotoSizeWithSize(photo.sizes, side), photo);
    }

    // The file of that picture for the system's controls, downloaded if it is not there: null then,
    // and its name comes in fileLoaded (coverName).
    public static File coverFile(MessageObject message) {
        final TLRPC.PhotoSize size = coverSize(message);
        if (size == null) {
            return null;
        }
        final FileLoader loader = FileLoader.getInstance(message.currentAccount);
        final File file = loader.getPathToAttach(size, true);
        if (file != null && file.exists()) {
            return file;
        }
        loader.loadFile(cover(message, COVER_SIDE), message, "jpg", FileLoader.PRIORITY_HIGH, 1);
        return null;
    }

    public static String coverName(MessageObject message) {
        final TLRPC.PhotoSize size = coverSize(message);
        return size == null ? null : FileLoader.getAttachFileName(size);
    }

    private static final int COVER_SIDE = 640;

    private static TLRPC.PhotoSize coverSize(MessageObject message) {
        if (!(message instanceof PlumaMusicMessage) || ((PlumaMusicMessage) message).track.cover == null) {
            return null;
        }
        final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(((PlumaMusicMessage) message).track.cover.sizes, COVER_SIDE);
        return size == null || size.location == null ? null : size;
    }

    // --- The request for a track's file ---

    // The track after the current one.
    private PlumaMusicMessage ahead;
    // Tracks in a row that did not play.
    private int failures;

    private void ask(PlumaMusicMessage track, PlumaMusicMessage.Waiter waiter) {
        track.waiters.add(waiter);
        if (track.waiters.size() > 1) {
            return;
        }
        track.attempts = 0;
        track.askedAt = SystemClock.elapsedRealtime();
        request(track);
    }

    private void request(PlumaMusicMessage track) {
        final TL_plumaMusic.TL_getTrackFile method = new TL_plumaMusic.TL_getTrackFile();
        method.id = track.track.id;
        method.quality = new TL_plumaMusic.TL_plumaMusicQualityHigh();
        PlumaMusicApi.send(track.currentAccount, method, (file, error) -> {
            if (file != null && file.document != null && file.document.id != 0) {
                track.setDocument(file.document);
                answer(track, file.document, null);
                return;
            }
            final long wait = PlumaMusicRules.afterError(file != null ? PlumaMusicRules.UNAVAILABLE : error, ++track.attempts,
                    SystemClock.elapsedRealtime() - track.askedAt);
            if (wait < 0) {
                if (wait == PlumaMusicRules.GONE) {
                    track.track.unavailable = true;
                    PlumaMusicLibrary.getInstance(track.currentAccount).changed();
                }
                answer(track, null, error == null ? PlumaMusicRules.UNAVAILABLE : error);
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (track.renewing || track == ahead || track == MediaController.getInstance().getPlayingMessageObject()) {
                    request(track);
                } else {
                    answer(track, null, error); // nobody waits for it any more
                }
            }, wait);
        });
    }

    private static void answer(PlumaMusicMessage track, TLRPC.Document document, String error) {
        final ArrayList<PlumaMusicMessage.Waiter> waiters = new ArrayList<>(track.waiters);
        track.waiters.clear();
        for (PlumaMusicMessage.Waiter waiter : waiters) {
            waiter.run(document, error);
        }
    }

    // The current track does not play: one the source does not have gives way to the next, and when
    // the music does not answer the player stops. The user is told either way.
    private void failed(PlumaMusicMessage track, String error) {
        final MediaController controller = MediaController.getInstance();
        if (controller.getPlayingMessageObject() != track) {
            return;
        }
        tell(error);
        final boolean gone = PlumaMusicRules.TRACK_UNAVAILABLE.equals(error) || PlumaMusicRules.TRACK_INVALID.equals(error);
        if (gone && ++failures < Math.min(controller.getPlaylist().size(), MOST_FAILURES)) {
            controller.playNextMessage();
        } else {
            failures = 0;
            controller.cleanupPlayer(true, true);
        }
    }

    // So many tracks in a row without a recording are not passed over one by one.
    private static final int MOST_FAILURES = 5;

    // --- What the server is told ---

    // The track the server was told of, where it was last and whether it was playing.
    private PlumaMusicMessage reported;
    private int position;
    private boolean reportedPlaying;

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        final PlumaMusicMessage now = current();
        if (id == NotificationCenter.messagePlayingProgressDidChanged) {
            if (reported != null && now == reported && now.audioProgressSec > 0) {
                position = now.audioProgressSec;
            }
        } else if (id == NotificationCenter.messagePlayingDidStart) {
            if (now == null) {
                stopped();
                return;
            }
            failures = 0;
            final PlumaMusicQueue queue = queue();
            if (queue != null) {
                queue.started(now);
                if (PlumaMusicRules.needsMore(queue.list.indexOf(now), queue.list.size())) {
                    queue.load();
                }
            }
            reported = now;
            position = now.audioProgress > 0 ? (int) (now.audioProgress * now.getDuration()) : 0;
            report(true);
        } else if (id == NotificationCenter.messagePlayingPlayStateChanged) {
            if (now == null || now != reported || isWaiting()) {
                return;
            }
            final boolean playing = !MediaController.getInstance().isMessagePaused();
            if (playing != reportedPlaying) {
                report(playing);
            }
        } else if (id == NotificationCenter.messagePlayingDidSeek) {
            if (now != null && now == reported && reportedPlaying) {
                position = (int) ((Float) args[1] * now.getDuration());
                AndroidUtilities.cancelRunOnUIThread(tick);
                AndroidUtilities.runOnUIThread(tick, AFTER_SEEK_MS); // a finger on the line seeks many times
            }
        } else if (id == NotificationCenter.messagePlayingDidReset) {
            if (now == null) {
                stopped();
            }
        }
    }

    private static final long AFTER_SEEK_MS = 1500;

    private final Runnable tick = () -> {
        if (reported != null && reported == current() && isPlaying()) {
            report(true);
        }
    };

    private void report(boolean playing) {
        reportedPlaying = playing;
        AndroidUtilities.cancelRunOnUIThread(tick);
        if (playing) {
            AndroidUtilities.runOnUIThread(tick, PlumaMusicRules.REPORT_EVERY_MS);
        }
        send(playing ? new TL_plumaMusic.TL_plumaMusicPlaybackPlaying() : new TL_plumaMusic.TL_plumaMusicPlaybackPaused());
    }

    private void stopped() {
        if (reported == null) {
            return;
        }
        AndroidUtilities.cancelRunOnUIThread(tick);
        send(new TL_plumaMusic.TL_plumaMusicPlaybackStopped());
        reported = null;
        reportedPlaying = false;
    }

    private void send(TL_plumaMusic.PlumaMusicPlaybackState state) {
        final TL_plumaMusic.TL_reportPlayback method = new TL_plumaMusic.TL_reportPlayback();
        method.id = reported.track.id;
        method.position = position;
        method.state = state;
        // A report that is refused is not sent again: the next one says where the track is by then.
        PlumaMusicApi.send(reported.currentAccount, method, (result, error) -> {
        });
    }
}
