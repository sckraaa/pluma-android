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
    // A queue of the user's own listening goes on with similar music; one track that is only tried
    // for its timecode does not.
    private boolean goesOn = true;
    private boolean radio;
    // The user has put the shuffled tracks in an order of their own.
    private boolean ordered;

    private static final String ENDLESS = "plumaMusicEndless";

    static boolean isEndless() {
        return MessagesController.getGlobalMainSettings().getBoolean(ENDLESS, true);
    }

    static void setEndless(boolean on) {
        MessagesController.getGlobalMainSettings().edit().putBoolean(ENDLESS, on).apply();
        final PlumaMusicQueue queue = PlumaMusicPlayer.queue();
        if (on && queue != null) {
            queue.load();
        }
    }

    void setGoesOn(boolean goesOn) {
        this.goesOn = goesOn;
    }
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
        if (loading || list.isEmpty()) {
            return;
        }
        final TL_plumaMusic.TL_plumaMusicTrack last = ((PlumaMusicMessage) list.get(list.size() - 1)).track();
        if (!endReached) {
            loading = true;
            loader.load(last, tracks -> loaded(tracks, false));
        } else if (goesOn && !radio && isEndless() && SharedConfig.repeatMode == 0) {
            loading = true;
            final TL_plumaMusic.TL_getRadio method = new TL_plumaMusic.TL_getRadio();
            method.track_id = last.id;
            method.limit = RADIO_PAGE;
            PlumaMusicApi.send(currentAccount, method, (items, error) ->
                    loaded(items instanceof TL_plumaMusic.TL_items ? ((TL_plumaMusic.TL_items) items).tracks : null, true));
        }
    }

    private static final int RADIO_PAGE = 25;

    // tracks is null for a request that failed: it is made again when the next track starts.
    private void loaded(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean similar) {
        loading = false;
        if (tracks == null) {
            return;
        }
        final HashSet<Long> known = new HashSet<>();
        for (MessageObject message : list) {
            known.add(((PlumaMusicMessage) message).track().id);
        }
        final int before = list.size();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            if (!track.unavailable && known.add(track.id)) {
                list.add(PlumaMusicMessage.of(currentAccount, track));
            }
        }
        totalCount = list.size();
        final boolean nothing = list.size() == before;
        if (similar) {
            radio = nothing; // there is nothing like it that has not played
        } else {
            endReached = nothing;
        }
        if (!nothing) {
            changed();
        }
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
        renumber(current);
        changed();
    }

    // The player keeps a list by the ids of its messages, a local one falling with each: those after
    // this place get new ids, in the new order.
    private void renumber(int current) {
        for (int i = current + 1; i < list.size(); i++) {
            list.get(i).messageOwner.id = SharedConfig.getLastLocalId();
        }
        totalCount = list.size();
    }

    // The user has moved or taken out tracks of what the player goes through.
    void ordered(ArrayList<MessageObject> order, boolean shuffled) {
        if (shuffled) {
            ordered = true;
            list.retainAll(order);
            totalCount = list.size();
        } else {
            list.clear();
            list.addAll(order);
            renumber(list.indexOf(org.telegram.messenger.MediaController.getInstance().getPlayingMessageObject()));
        }
    }

    // Shuffling was turned on or off: the order is made anew.
    void reshuffled() {
        ordered = false;
    }

    // The order of a shuffled queue: the track that plays, those put to play next, the rest by chance.
    public void shuffle(ArrayList<MessageObject> playlist, MessageObject playing, ArrayList<MessageObject> shuffled) {
        next.remove(playing);
        next.retainAll(playlist);
        if (ordered && shuffled.contains(playing)) {
            // The user's order stays, and what the queue got since comes after it.
            shuffled.retainAll(playlist);
            final ArrayList<MessageObject> added = new ArrayList<>(playlist);
            added.removeAll(shuffled);
            java.util.Collections.shuffle(added, Utilities.random);
            shuffled.addAll(added);
            final ArrayList<MessageObject> played = new ArrayList<>(shuffled.subList(0, shuffled.indexOf(playing)));
            shuffled.removeAll(played);
            shuffled.addAll(played);
            return;
        }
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
        org.telegram.messenger.AndroidUtilities.runOnUIThread(PlumaMusicNext::prepareCovers);
    }
}
