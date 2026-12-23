package org.telegram.pluma.music;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The covers that were not there yet when a track was shown: the server looks for the picture of
// what it has just met beside the answer. The tracks on the screen that have none are asked for
// again, all in one request, until it is found or the tries are over.
final class PlumaMusicCovers {
    interface Waiter {
        void onCover();
    }

    // When a page is read again for the pictures of its albums and artists, which cannot be asked for
    // one by one.
    static final long[] PAGE_AFTER_MS = {2500, 6000, 12000};
    private static final long[] AFTER_MS = {600, 1500, 3000, 6000, 12000, 25000};
    private static final int MOST_KEPT = 1000, MOST_ASKED = 100;

    // Main thread only.
    private static final PlumaMusicCovers[] instances = new PlumaMusicCovers[UserConfig.MAX_ACCOUNT_COUNT];

    static PlumaMusicCovers getInstance(int account) {
        if (instances[account] == null) {
            instances[account] = new PlumaMusicCovers(account);
        }
        return instances[account];
    }

    private static final class Wanted {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        final ArrayList<Waiter> waiters = new ArrayList<>();
        int tries;
    }

    private final int account;
    private final HashMap<Long, Wanted> wanted = new HashMap<>();
    private final Map<Long, TLRPC.Photo> found = new LinkedHashMap<Long, TLRPC.Photo>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, TLRPC.Photo> eldest) {
            return size() > MOST_KEPT;
        }
    };
    private boolean planned;

    private PlumaMusicCovers(int account) {
        this.account = account;
    }

    // Gives the track its cover: at once when it is known here, or later, and waiter is told then.
    void want(TL_plumaMusic.TL_plumaMusicTrack track, Waiter waiter) {
        if (track.cover != null) {
            return;
        }
        final TLRPC.Photo known = found.get(track.id);
        if (known != null) {
            track.cover = known;
            return;
        }
        Wanted of = wanted.get(track.id);
        if (of == null) {
            wanted.put(track.id, of = new Wanted());
        }
        if (of.tries >= AFTER_MS.length) {
            of.tries = 0; // it is wanted again
        }
        if (!of.tracks.contains(track)) {
            of.tracks.add(track);
        }
        if (!of.waiters.contains(waiter)) {
            of.waiters.add(waiter);
        }
        plan();
    }

    // Asks for the covers of tracks that will be shown later, so that they are there by then.
    void prepare(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            want(track, AHEAD);
        }
    }

    private static final Waiter AHEAD = () -> {
    };

    void forget(TL_plumaMusic.TL_plumaMusicTrack track, Waiter waiter) {
        final Wanted of = wanted.get(track.id);
        if (of != null) {
            of.waiters.remove(waiter);
        }
    }

    // The next request, as soon as the one that has waited least of all allows.
    private void plan() {
        int least = AFTER_MS.length;
        for (Wanted of : wanted.values()) {
            if (!of.waiters.isEmpty()) {
                least = Math.min(least, of.tries);
            }
        }
        if (planned || least == AFTER_MS.length) {
            return;
        }
        planned = true;
        AndroidUtilities.runOnUIThread(this::ask, AFTER_MS[least]);
    }

    private void ask() {
        final TL_plumaMusic.TL_getTracks method = new TL_plumaMusic.TL_getTracks();
        final ArrayList<Long> left = new ArrayList<>();
        for (Map.Entry<Long, Wanted> entry : wanted.entrySet()) {
            final Wanted of = entry.getValue();
            if (of.waiters.isEmpty()) {
                left.add(entry.getKey()); // nobody shows it any more
            } else if (of.tries < AFTER_MS.length && method.id.size() < MOST_ASKED) {
                of.tries++;
                method.id.add(entry.getKey());
            }
        }
        for (Long id : left) {
            wanted.remove(id);
        }
        if (method.id.isEmpty()) {
            planned = false;
            return;
        }
        PlumaMusicApi.send(account, method, (result, error) -> {
            planned = false;
            if (result != null) {
                for (TL_plumaMusic.TL_plumaMusicTrack track : result.objects) {
                    if (track.cover != null) {
                        take(track);
                    }
                }
            }
            dropAsked();
            plan();
        });
    }

    // What has been asked for often enough and nobody shows is asked for again only when it is wanted.
    private void dropAsked() {
        final java.util.Iterator<Wanted> each = wanted.values().iterator();
        while (each.hasNext()) {
            final Wanted of = each.next();
            if (of.tries >= AFTER_MS.length && (of.waiters.isEmpty() || of.waiters.size() == 1 && of.waiters.get(0) == AHEAD)) {
                each.remove();
            }
        }
    }

    private void take(TL_plumaMusic.TL_plumaMusicTrack answer) {
        found.put(answer.id, answer.cover);
        final Wanted of = wanted.remove(answer.id);
        if (of == null) {
            return;
        }
        for (TL_plumaMusic.TL_plumaMusicTrack track : of.tracks) {
            track.cover = answer.cover;
        }
        final List<Waiter> waiters = new ArrayList<>(of.waiters);
        for (Waiter waiter : waiters) {
            waiter.onCover();
        }
    }
}
