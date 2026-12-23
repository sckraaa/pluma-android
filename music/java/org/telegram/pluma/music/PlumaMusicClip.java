package org.telegram.pluma.music;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

// The clip of a track: the server gives it as a video of its own (plumaMusic.getTrackClip). It plays
// in the place of the track's sound, by the same player: its sound goes on in the background, on the
// lock screen and into the next track as any music does, and the player's sheet shows its picture
// while it is open (PlumaMusicStage). The two are different recordings, often of different lengths,
// so each plays its own sound: that is what the lips in the picture sing to.
final class PlumaMusicClip {
    private PlumaMusicClip() {
    }

    // The server may have to fetch a clip first, for 10 to 15 seconds.
    static final class Asking {
        private final int account;
        private final long track;
        private final Utilities.Callback2<TLRPC.Document, String> done;
        private final long since = SystemClock.elapsedRealtime();
        private int attempts, request;
        private boolean over;

        private Asking(int account, long track, Utilities.Callback2<TLRPC.Document, String> done) {
            this.account = account;
            this.track = track;
            this.done = done;
        }

        private void ask() {
            if (over) {
                return;
            }
            final TL_plumaMusic.TL_getTrackClip method = new TL_plumaMusic.TL_getTrackClip();
            method.id = track;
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

    static Asking ask(int account, long track, Utilities.Callback2<TLRPC.Document, String> done) {
        final Asking asking = new Asking(account, track, done);
        asking.ask();
        return asking;
    }

    // Width over height of the picture of a clip.
    static float aspectOf(TLRPC.Document clip) {
        for (TLRPC.DocumentAttribute attribute : clip.attributes) {
            if (attribute.w > 0 && attribute.h > 0) {
                return Math.max(0.5f, Math.min(2.4f, attribute.w / (float) attribute.h));
            }
        }
        return 16 / 9f;
    }

    // The player takes a video for a message that is watched, not for music. The clip as music: the
    // same file under the names of the track.
    private static TLRPC.Document asMusic(TLRPC.Document clip, TL_plumaMusic.TL_plumaMusicTrack track) {
        final TLRPC.TL_document music = new TLRPC.TL_document();
        music.id = clip.id;
        music.access_hash = clip.access_hash;
        music.file_reference = clip.file_reference;
        music.dc_id = clip.dc_id;
        music.size = clip.size;
        music.date = clip.date;
        music.mime_type = clip.mime_type;
        final TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
        audio.title = track.title;
        audio.performer = track.performer;
        audio.flags |= TLObject.FLAG_0 | TLObject.FLAG_1;
        audio.duration = track.duration;
        for (TLRPC.DocumentAttribute attribute : clip.attributes) {
            if (attribute.duration > 0) {
                audio.duration = attribute.duration;
            }
        }
        music.attributes.add(audio);
        return music;
    }

    // The clip takes over from the sound of the track at the second it is at; null brings the sound
    // back at the second the clip is at. Playing goes on playing, and what is paused stays so.
    static void take(PlumaMusicFile file, TLRPC.Document clip) {
        if (clip == null && !file.watched) {
            return;
        }
        final MediaController controller = MediaController.getInstance();
        final boolean current = controller.getPlayingMessageObject() == file.message;
        final int second = current ? (int) (Math.max(0, controller.getProgressMs(file.message)) / 1000) : 0;
        file.watch(clip == null ? null : asMusic(clip, file.track));
        if (current) {
            final double duration = file.message.getDuration();
            final float at = PlumaMusicRules.startFraction(PlumaMusicRules.takeOver(second, (int) duration), duration);
            file.message.audioProgress = Math.max(0, at);
            controller.replayPlumaTrack(file.message);
        }
    }

    // The file_reference of the clip that plays has expired: it is asked for again.
    static void renew(PlumaMusicFile file, Utilities.Callback2<TLObject, TLRPC.TL_error> done) {
        ask(file.message.currentAccount, file.track.id, (document, error) -> {
            TLRPC.TL_error answer = null;
            TLRPC.Document music = null;
            if (document != null) {
                music = asMusic(document, file.track);
                if (file.watched) {
                    file.watch(music);
                }
            } else {
                answer = new TLRPC.TL_error();
                answer.code = 400;
                answer.text = error;
            }
            final TLRPC.TL_error failure = answer;
            final TLRPC.Document renewed = music;
            Utilities.stageQueue.postRunnable(() -> done.run(renewed, failure));
        });
    }
}
