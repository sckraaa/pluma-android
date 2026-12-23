package org.telegram.pluma.music;

import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.SerializedData;

import java.util.ArrayList;

// Where an account stopped listening: the queue, the track and the second, for as long as the
// account is here. The device keeps it as it plays, for the next start of the app, and the server
// for the user's other devices (plumaMusic.savePlayer); the later of the two is offered by the bar
// of the player when nothing plays.
final class PlumaMusicPlace {
    private static final String FILE = "pluma_music_place";
    // What the server keeps of a queue.
    private static final int MOST = 200;
    private static final int BEFORE = 50;
    private static final long EVERY_MS = 5000;

    private static final DispatchQueue queue = new DispatchQueue("plumaMusicPlace");
    private static final PlumaMusicPlace[] instances = new PlumaMusicPlace[UserConfig.MAX_ACCOUNT_COUNT];

    static PlumaMusicPlace getInstance(int account) {
        final long user = UserConfig.getInstance(account).getClientUserId();
        if (instances[account] == null || instances[account].user != user) {
            instances[account] = new PlumaMusicPlace(account, user);
        }
        return instances[account];
    }

    // The user signs out: nothing of theirs stays.
    static void signedOut(int account, long user) {
        instances[account] = null;
        queue.postRunnable(() -> preferences().edit().remove(user + "_queue").remove(user + "_second").remove(user + "_date").apply());
    }

    private static SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE);
    }

    private final int account;
    private final long user;
    // What was playing, null for nothing and until it is known.
    private TL_plumaMusic.TL_player place;
    private boolean asked;
    private long savedAt;
    private final ArrayList<Runnable> listeners = new ArrayList<>();

    private PlumaMusicPlace(int account, long user) {
        this.account = account;
        this.user = user;
        final SharedPreferences saved = preferences();
        final String kept = saved.getString(user + "_queue", null);
        if (kept != null) {
            try {
                final SerializedData data = new SerializedData(Utilities.hexToBytes(kept));
                place = TL_plumaMusic.TL_player.TLdeserialize(data, data.readInt32(true), true);
                place.position = saved.getInt(user + "_second", place.position);
                place.date = saved.getInt(user + "_date", place.date);
            } catch (Exception e) {
                FileLog.e(e); // written by another version of the app: the server has it
                place = null;
            }
        }
    }

    void addListener(Runnable listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
        ask();
    }

    void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    // Another device may have been the last.
    private void ask() {
        if (asked) {
            return;
        }
        asked = true;
        PlumaMusicApi.send(account, new TL_plumaMusic.TL_getPlayer(), (player, error) -> {
            if (player == null) {
                asked = false;
                return;
            }
            if (!player.queue.isEmpty() && (place == null || player.date > place.date) && PlumaMusicPlayer.current() == null) {
                place = player;
                for (Runnable listener : new ArrayList<>(listeners)) {
                    listener.run();
                }
            }
        });
    }

    // The track to go on with, null when there is none.
    TL_plumaMusic.TL_plumaMusicTrack track() {
        return place == null || place.queue.isEmpty() ? null : place.queue.get(Math.max(0, Math.min(place.index, place.queue.size() - 1)));
    }

    int second() {
        return place == null ? 0 : place.position;
    }

    // Goes on from there.
    void resume(CharSequence from) {
        final TL_plumaMusic.TL_plumaMusicTrack track = track();
        if (track != null) {
            final int second = place.position;
            PlumaMusicPlayer.getInstance().play(account, new ArrayList<>(place.queue), place.queue.indexOf(track), from, null,
                    PlumaMusicRules.takeOver(second, track.duration));
        }
    }

    // The track that plays, or stopped, is at this second. The queue is kept when the track is
    // another one, the second every few of them.
    void keep(PlumaMusicFile playing, int second, boolean now) {
        final long time = android.os.SystemClock.elapsedRealtime();
        final TL_plumaMusic.TL_plumaMusicTrack kept = track();
        final boolean another = kept == null || kept.id != playing.track.id;
        if (!another && !now && time - savedAt < EVERY_MS) {
            return;
        }
        savedAt = time;
        if (another || now) {
            place = of(playing);
        }
        place.position = second;
        place.date = org.telegram.tgnet.ConnectionsManager.getInstance(account).getCurrentTime();
        final TL_plumaMusic.TL_player whole = another || now ? place : null;
        final int date = place.date;
        queue.postRunnable(() -> {
            final SharedPreferences.Editor editor = preferences().edit().putInt(user + "_second", second).putInt(user + "_date", date);
            if (whole != null) {
                final SerializedData data = new SerializedData();
                whole.serializeToStream(data);
                editor.putString(user + "_queue", Utilities.bytesToHex(data.toByteArray()));
            }
            editor.apply();
        });
        if (another || now) {
            final TL_plumaMusic.TL_savePlayer method = new TL_plumaMusic.TL_savePlayer();
            for (TL_plumaMusic.TL_plumaMusicTrack track : place.queue) {
                method.queue.add(track.id);
            }
            method.index = place.index;
            method.position = second;
            PlumaMusicApi.send(account, method, (result, error) -> {
            });
        }
    }

    // The queue as it stands, the part of it around the track.
    private static TL_plumaMusic.TL_player of(PlumaMusicFile playing) {
        final TL_plumaMusic.TL_player player = new TL_plumaMusic.TL_player();
        final ArrayList<MessageObject> order = MediaController.getInstance().getPlumaOrder();
        final int at = Math.max(0, order.indexOf(playing.message)), first = Math.max(0, Math.min(at - BEFORE, order.size() - MOST));
        for (int i = first; i < order.size() && player.queue.size() < MOST; i++) {
            final PlumaMusicFile file = PlumaMusicFile.of(order.get(i));
            if (file != null) {
                if (file == playing) {
                    player.index = player.queue.size();
                }
                player.queue.add(file.track);
            }
        }
        if (player.queue.isEmpty()) {
            player.queue.add(playing.track);
        }
        return player;
    }
}
