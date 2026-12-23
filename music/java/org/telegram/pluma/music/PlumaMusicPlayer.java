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
    // It may be of a queue of the section or of a chat.
    static PlumaMusicFile current() {
        return PlumaMusicFile.of(MediaController.getInstance().getPlayingMessageObject());
    }

    static boolean isCurrent(long trackId) {
        final PlumaMusicFile playing = current();
        return playing != null && playing.track.id == trackId;
    }

    // The current track waits for the server to have its file.
    static boolean isWaiting() {
        return current() != null && MediaController.getInstance().isDownloadingCurrentMessage();
    }

    static boolean isPlaying() {
        return current() != null && !MediaController.getInstance().isMessagePaused();
    }

    // A track the source has no recording of any more still plays from the device.
    static boolean isPlayable(int account, TL_plumaMusic.TL_plumaMusicTrack track) {
        return !track.unavailable || PlumaMusicDownloads.getInstance(account).fileOf(track.id) != null;
    }

    // Plays tracks from the one at index on; from names where they are of, and more gives what
    // follows the last one (null: nothing does). startAt is in seconds.
    void play(int account, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, int index, CharSequence from,
              PlumaMusicQueue.Loader more, int startAt) {
        final TL_plumaMusic.TL_plumaMusicTrack first = tracks.get(index);
        if (!isPlayable(account, first)) {
            tell(PlumaMusicRules.TRACK_UNAVAILABLE);
            return;
        }
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> playable = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < tracks.size(); i++) {
            if (i == index) {
                start = playable.size();
            }
            if (isPlayable(account, tracks.get(i))) {
                playable.add(tracks.get(i));
            }
        }
        failures = 0;
        final PlumaMusicQueue queue = new PlumaMusicQueue(account, from, playable, more);
        final PlumaMusicMessage message = (PlumaMusicMessage) queue.list.get(start);
        PlumaMusicFile.of(message).startAt = startAt;
        MediaController.getInstance().playPlumaQueue(queue, message);
    }

    // Plays tracks in their order, or shuffled: the switch is the player's own.
    void playAll(int account, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean shuffle, CharSequence from, PlumaMusicQueue.Loader more) {
        final ArrayList<Integer> playable = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) {
            if (isPlayable(account, tracks.get(i))) {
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

    // Goes some seconds on, or back, in the current track. False: there is nothing to move in.
    static boolean skip(int seconds) {
        final PlumaMusicFile playing = current();
        if (playing == null || isWaiting()) {
            return false;
        }
        final MediaController controller = MediaController.getInstance();
        final long to = PlumaMusicRules.jump(Math.max(0, controller.getProgressMs(playing.message)), seconds, (long) (playing.message.getDuration() * 1000));
        if (!controller.seekToProgressMs(playing.message, to)) {
            return false;
        }
        NotificationCenter.getInstance(playing.message.currentAccount).postNotificationName(NotificationCenter.messagePlayingDidSeek, playing.message.getId(), playing.message.audioProgress);
        return true;
    }

    // The play button of the current track.
    void toggle() {
        final PlumaMusicFile playing = current();
        if (playing == null || isWaiting()) {
            return;
        }
        if (MediaController.getInstance().isMessagePaused()) {
            MediaController.getInstance().playMessage(playing.message);
        } else {
            MediaController.getInstance().pauseMessage(playing.message);
        }
    }

    // Puts tracks after the current one, or at the end of the queue; with nothing of the section
    // playing they start one.
    void enqueue(int account, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean atEnd) {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> playable = new ArrayList<>();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            if (isPlayable(account, track)) {
                playable.add(track);
            }
        }
        if (playable.isEmpty()) {
            tell(PlumaMusicRules.TRACK_UNAVAILABLE);
            return;
        }
        final PlumaMusicFile playing = current();
        final PlumaMusicQueue queue = queue();
        if (playing == null || queue == null || queue.currentAccount != account) {
            play(account, playable, 0, LocaleController.getString(R.string.PlumaMusic), null, 0);
            return;
        }
        queue.add(playable, playing.message, atEnd);
        BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, LocaleController.getString(atEnd ? R.string.PlumaMusicAddedToQueue : R.string.PlumaMusicPlaysNext)).show();
    }

    // Plays a track of the queue now, wherever it stands in it.
    static void playNow(MessageObject message) {
        final MediaController controller = MediaController.getInstance();
        final int place = controller.getPlumaOrder().indexOf(message);
        if (place >= 0) {
            controller.playPlumaPlace(place);
        }
    }

    // Where what plays is from: the album, the playlist, the chart, or the chat.
    static CharSequence source() {
        final PlumaMusicQueue queue = queue();
        if (queue != null) {
            return queue.getTitle();
        }
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        if (playing != null && playing.getDialogId() == org.telegram.messenger.UserConfig.getInstance(playing.currentAccount).getClientUserId()) {
            return LocaleController.getString(R.string.SavedMessages);
        }
        return playing == null ? "" : org.telegram.messenger.DialogObject.getName(playing.currentAccount, playing.getDialogId());
    }

    // The queue of the section the player goes through, null for one of a chat.
    static PlumaMusicQueue queue() {
        final Object list = MediaController.getInstance().currentSavedMusicList;
        return list instanceof PlumaMusicQueue ? (PlumaMusicQueue) list : null;
    }

    private static void tell(String error) {
        BulletinFactory.global().createErrorBulletin(PlumaMusicApi.message(error, R.string.PlumaMusicPlayFailed)).show();
    }

    // --- What the player asks (ci/patch.py) ---

    // The app's player gave up on what it was playing. A clip the device cannot decode gives its place
    // back to the sound of the track, which goes on from the same second.
    public static void failed(MessageObject message) {
        final PlumaMusicFile file = PlumaMusicFile.of(message);
        if (file == null || !file.watched || file != current()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (file.watched && file == current()) {
                PlumaMusicClip.take(file, null);
                BulletinFactory.global().createErrorBulletin(LocaleController.getString(R.string.PlumaMusicClipUnavailable)).show();
            }
        });
    }

    public static boolean isTrack(MessageObject message) {
        return PlumaMusicFile.of(message) != null;
    }

    // The track of message is current and waits for its file.
    static boolean isWaiting(MessageObject message) {
        return isTrack(message) && message == MediaController.getInstance().getPlayingMessageObject() && isWaiting();
    }

    // The player is about to play message. True: the track has no file yet; the player shows that it
    // waits, as for a file it downloads, and is called again when the file is known.
    public static boolean prepare(MessageObject message) {
        final PlumaMusicFile track = PlumaMusicFile.of(message);
        if (track == null) {
            return false;
        }
        final PlumaMusicPlayer player = getInstance();
        if (track.watched || track.ready || localFile(message) != null) {
            if (track.startAt > 0) {
                message.forceSeekTo = PlumaMusicRules.startFraction(track.startAt, message.getDuration());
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
                if (MediaController.getInstance().getPlayingMessageObject() != track.message) {
                    return; // the user is at another one by now
                }
                if (document != null) {
                    MediaController.getInstance().replayPlumaTrack(track.message);
                } else {
                    player.failed(track, error);
                }
            });
        }
        return true;
    }

    // The file of the track kept on the device, null when it is not: it needs neither the server nor
    // the cache of the app.
    public static File localFile(MessageObject message) {
        final PlumaMusicFile track = PlumaMusicFile.of(message);
        return track == null || track.watched ? null : PlumaMusicDownloads.getInstance(message.currentAccount).fileOf(track.track.id);
    }

    // The button of a message in a chat: a track that was sent with a timecode starts from it.
    public static void startFromTimecode(MessageObject message) {
        final PlumaMusicFile track = PlumaMusicFile.of(message);
        if (track != null && message != MediaController.getInstance().getPlayingMessageObject()) {
            track.startAt = PlumaMusicMedia.startOf(message);
        }
    }

    // The track after the current one: its file is asked for ahead, and downloaded where the user
    // lets the next track be. False: not a track of the section.
    public static boolean prefetch(MessageObject message, boolean download) {
        final PlumaMusicFile track = PlumaMusicFile.of(message);
        if (track == null) {
            return false;
        }
        final PlumaMusicPlayer player = getInstance();
        player.ahead = track;
        if (track.track.unavailable || localFile(message) != null) {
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

    private void download(PlumaMusicFile track, boolean allowed) {
        if (allowed && !track.message.mediaExists && localFile(track.message) == null) {
            FileLoader.getInstance(track.message.currentAccount).loadFile(track.getDocument(), track.message, FileLoader.PRIORITY_LOW, 0);
        }
    }

    // The file_reference of a track's file has expired: the track is asked for again. False: not a
    // track of the section. done gets the document on the stage queue; one with another id is a new
    // file of the track, which the download under way cannot use: the player starts it anew from
    // where it is.
    public static boolean requestReference(Object message, Utilities.Callback2<TLObject, TLRPC.TL_error> done) {
        final PlumaMusicFile track = message instanceof MessageObject ? PlumaMusicFile.of((MessageObject) message) : null;
        if (track == null) {
            return false;
        }
        if (track.watched) {
            AndroidUtilities.runOnUIThread(() -> PlumaMusicClip.renew(track, done));
            return true;
        }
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
                if (MediaController.getInstance().getPlayingMessageObject() != track.message) {
                    return;
                }
                if (document == null) {
                    getInstance().failed(track, error);
                } else if (document.id != old) {
                    MediaController.getInstance().replayPlumaTrack(track.message);
                }
            });
        });
        return true;
    }

    // The picture of a track for the player's screens, null for any other message or none.
    public static ImageLocation cover(MessageObject message, int side) {
        final PlumaMusicFile track = PlumaMusicFile.of(message);
        final TLRPC.Photo photo = track == null ? null : track.track.cover;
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
        final PlumaMusicFile track = PlumaMusicFile.of(message);
        if (track == null || track.track.cover == null) {
            return null;
        }
        final TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(track.track.cover.sizes, COVER_SIDE);
        return size == null || size.location == null ? null : size;
    }

    // --- The request for a track's file ---

    // The track after the current one.
    private PlumaMusicFile ahead;
    // Tracks in a row that did not play.
    private int failures;

    private void ask(PlumaMusicFile track, PlumaMusicFile.Waiter waiter) {
        track.waiters.add(waiter);
        if (track.waiters.size() > 1) {
            return;
        }
        track.attempts = 0;
        track.askedAt = SystemClock.elapsedRealtime();
        request(track);
    }

    private void request(PlumaMusicFile track) {
        final TL_plumaMusic.TL_getTrackFile method = new TL_plumaMusic.TL_getTrackFile();
        method.id = track.track.id;
        method.quality = new TL_plumaMusic.TL_plumaMusicQualityHigh();
        PlumaMusicApi.send(track.message.currentAccount, method, (file, error) -> {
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
                    PlumaMusicLibrary.getInstance(track.message.currentAccount).changed();
                }
                answer(track, null, error == null ? PlumaMusicRules.UNAVAILABLE : error);
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (track.renewing || track == ahead || track.message == MediaController.getInstance().getPlayingMessageObject()) {
                    request(track);
                } else {
                    answer(track, null, error); // nobody waits for it any more
                }
            }, wait);
        });
    }

    private static void answer(PlumaMusicFile track, TLRPC.Document document, String error) {
        final ArrayList<PlumaMusicFile.Waiter> waiters = new ArrayList<>(track.waiters);
        track.waiters.clear();
        for (PlumaMusicFile.Waiter waiter : waiters) {
            waiter.run(document, error);
        }
    }

    // The current track does not play: one the source does not have gives way to the next, and when
    // the music does not answer the player stops. The user is told either way.
    private void failed(PlumaMusicFile track, String error) {
        final MediaController controller = MediaController.getInstance();
        if (controller.getPlayingMessageObject() != track.message) {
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

    // The track whose clip played: it is a song again the next time.
    private PlumaMusicFile watched;

    // The track the server was told of, where it was last and whether it was playing.
    private PlumaMusicFile reported;
    private int position;
    private boolean reportedPlaying;

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        final PlumaMusicFile now = current();
        if (now != null && PlumaMusicPreview.isTried(now.message)) {
            return; // tried for its timecode, not listened to
        }
        if (id == NotificationCenter.messagePlayingProgressDidChanged) {
            if (reported != null && now == reported && now.message.audioProgressSec > 0) {
                position = now.message.audioProgressSec;
                PlumaMusicPlace.getInstance(now.message.currentAccount).keep(now, position, false);
            }
        } else if (id == NotificationCenter.messagePlayingDidStart) {
            if (watched != null && watched != now) {
                PlumaMusicClip.take(watched, null);
            }
            watched = now != null && now.watched ? now : null;
            if (now == null) {
                stopped();
                return;
            }
            failures = 0;
            final PlumaMusicQueue queue = queue();
            if (queue != null) {
                queue.started(now.message);
                if (PlumaMusicRules.needsMore(queue.list.indexOf(now.message), queue.list.size())) {
                    queue.load();
                }
            }
            AndroidUtilities.runOnUIThread(PlumaMusicNext::prepareCovers); // after the player has put its list in order
            reported = now;
            position = now.message.audioProgress > 0 ? (int) (now.message.audioProgress * now.message.getDuration()) : 0;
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
                position = (int) ((Float) args[1] * now.message.getDuration());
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
        PlumaMusicPlace.getInstance(reported.message.currentAccount).keep(reported, position, true);
    }

    private void stopped() {
        if (reported == null) {
            return;
        }
        AndroidUtilities.cancelRunOnUIThread(tick);
        send(new TL_plumaMusic.TL_plumaMusicPlaybackStopped());
        if (watched != null) {
            PlumaMusicClip.take(watched, null);
            watched = null;
        }
        reported = null;
        reportedPlaying = false;
    }

    private void send(TL_plumaMusic.PlumaMusicPlaybackState state) {
        final TL_plumaMusic.TL_reportPlayback method = new TL_plumaMusic.TL_reportPlayback();
        method.id = reported.track.id;
        method.position = position;
        method.state = state;
        // A report that is refused is not sent again: the next one says where the track is by then.
        PlumaMusicApi.send(reported.message.currentAccount, method, (result, error) -> {
        });
    }
}
