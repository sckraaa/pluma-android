package org.telegram.pluma.music;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

// What plays after what: the list of the section the player goes through. The app's player already
// has lists that are no chat, the music of a profile (MediaController.currentSavedMusicList): in the
// order they are given and asked for more when they end; this is one of them.
public final class PlumaMusicQueue extends MessagesController.SavedMusicList {
    // Gives the tracks after the last one; an empty list ends the queue, null is a failed request.
    interface Loader {
        void load(TL_plumaMusic.TL_plumaMusicTrack last, Utilities.Callback<List<TL_plumaMusic.TL_plumaMusicTrack>> done);
    }

    private final CharSequence title;
    private final Loader loader;
    // The tracks the user put to play next, in their order: a shuffled queue plays them first too.
    private final LinkedHashSet<MessageObject> next = new LinkedHashSet<>();

    PlumaMusicQueue(int account, CharSequence title, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, Loader loader) {
        super(account, 0); // of nobody's profile
        this.title = title;
        this.loader = loader;
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            list.add(PlumaMusicMessage.of(account, track));
        }
        totalCount = list.size();
        endReached = loader == null;
    }

    // Where the queue comes from: the album, the playlist, the chart.
    public CharSequence getTitle() {
        return title;
    }

    @Override
    public void load() {
        if (loading || endReached || list.isEmpty()) {
            return;
        }
        loading = true;
        loader.load(((PlumaMusicMessage) list.get(list.size() - 1)).track, tracks -> {
            loading = false;
            if (tracks == null) {
                return; // asked again when the next track starts
            }
            final HashSet<Long> known = new HashSet<>();
            for (MessageObject message : list) {
                known.add(((PlumaMusicMessage) message).track.id);
            }
            final int before = list.size();
            for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
                if (!track.unavailable && known.add(track.id)) {
                    list.add(PlumaMusicMessage.of(currentAccount, track));
                }
            }
            totalCount = list.size();
            endReached = list.size() == before;
            if (!endReached) {
                changed();
            }
        });
    }

    // Puts tracks after the one that plays, or at the end.
    void add(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, MessageObject playing, boolean atEnd) {
        final ArrayList<MessageObject> all = new ArrayList<>(list);
        final ArrayList<MessageObject> added = new ArrayList<>();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            added.add(PlumaMusicMessage.of(currentAccount, track));
        }
        final int size = all.size();
        final int current = atEnd ? size - 1 : all.indexOf(playing);
        all.addAll(added);
        if (!atEnd) {
            final ArrayList<MessageObject> before = new ArrayList<>(next);
            next.clear();
            next.addAll(added);
            next.addAll(before);
        }
        list.clear();
        for (int place : PlumaMusicRules.insertNext(size, current, added.size())) {
            list.add(all.get(place));
        }
        // The player keeps a list by the ids of its messages, a local one falling with each: those
        // after the one that plays get new ids, in the new order.
        for (int i = current + 1; i < list.size(); i++) {
            list.get(i).messageOwner.id = SharedConfig.getLastLocalId();
        }
        totalCount = list.size();
        changed();
    }

    // The order of a shuffled queue: the track that plays, those put to play next, the rest by chance.
    public void shuffle(ArrayList<MessageObject> playlist, MessageObject playing, ArrayList<MessageObject> shuffled) {
        next.remove(playing);
        next.retainAll(playlist);
        final ArrayList<MessageObject> rest = new ArrayList<>(playlist);
        rest.remove(playing);
        rest.removeAll(next);
        shuffled.clear();
        shuffled.add(playing);
        shuffled.addAll(next);
        while (!rest.isEmpty()) {
            shuffled.add(rest.remove(Utilities.random.nextInt(rest.size())));
        }
    }

    // A track put to play next has had its turn.
    void started(MessageObject message) {
        next.remove(message);
    }

    // Changes of a profile's music, which this is not.
    @Override
    public void updateFirstMusic() {
    }

    private void changed() {
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.musicListLoaded, this);
    }
}
