package org.telegram.pluma.music;

import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

// The music an account keeps on the device. The files are in a folder of the app that its cleaning
// of the cache does not know, with an index by the track, not by the document: a copy the server has
// thrown out since, or has made anew, plays from here all the same, and without a network. Everything
// goes when the user signs out.
final class PlumaMusicDownloads implements NotificationCenter.NotificationCenterDelegate {
    enum State { NONE, WAITING, LOADING, DONE, FAILED }

    interface Listener {
        void onMusicDownloads();
    }

    // So many at a time: a playlist is not a race for the server.
    private static final int AT_ONCE = 2;
    // What is left free on the device whatever is downloaded.
    private static final long RESERVED_SPACE = 200L * 1024 * 1024;
    // The index of a long list is a few megabytes: it is written once in this time, not after every track.
    private static final int LONG_INDEX = 100;
    private static final long INDEX_EVERY_MS = 30 * 1000;
    private static final String FOLDER = "pluma_music";
    private static final String INDEX = "index.json";

    // Reading and writing the files and the index, in their order.
    private static final DispatchQueue queue = new DispatchQueue("plumaMusicDownloads");
    private static final PlumaMusicDownloads[] instances = new PlumaMusicDownloads[UserConfig.MAX_ACCOUNT_COUNT];

    static PlumaMusicDownloads getInstance(int account) {
        final long user = UserConfig.getInstance(account).getClientUserId();
        if (instances[account] == null || instances[account].user != user) {
            if (instances[account] != null) {
                instances[account].stop();
            }
            instances[account] = new PlumaMusicDownloads(account, user);
        }
        return instances[account];
    }

    // The user signs out: nothing of theirs stays.
    static void signedOut(int account, long user) {
        if (instances[account] != null) {
            instances[account].stop();
            instances[account] = null;
        }
        final File folder = folder(user);
        queue.postRunnable(() -> delete(folder));
    }

    static final class Entry {
        final TL_plumaMusic.TL_plumaMusicTrack track;
        State state;
        long size;
        float progress;
        // The message its file is loaded for, while it is.
        private PlumaMusicFile file;
        private String loading;
        private int attempts;
        private long askedAt;
        // The track as the index has it.
        private String written;

        private Entry(TL_plumaMusic.TL_plumaMusicTrack track, State state, long size) {
            this.track = track;
            this.state = state;
            this.size = size;
        }
    }

    // An album, a playlist or the liked tracks downloaded as a whole: their page opens without a network.
    // The liked ones have no source, for they are no object of the server's.
    static final class Collection {
        final TLObject source;
        final ArrayList<Long> tracks;

        private Collection(TLObject source, ArrayList<Long> tracks) {
            this.source = source;
            this.tracks = tracks;
        }

        PlumaMusicItem item() {
            return source == null ? PlumaMusicItem.own(PlumaMusicItem.Kind.LIKED) : source instanceof TL_plumaMusic.TL_plumaMusicAlbum ? PlumaMusicItem.of((TL_plumaMusic.TL_plumaMusicAlbum) source)
                    : PlumaMusicItem.of((TL_plumaMusic.TL_plumaMusicPlaylist) source);
        }
    }

    private final int account;
    private final long user;
    private final File folder;
    private final LinkedHashMap<Long, Entry> entries = new LinkedHashMap<>();
    private final HashMap<String, Collection> collections = new HashMap<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private long limit; // in bytes, 0 for none
    private boolean stopped;

    private static File folder(long user) {
        return new File(new File(ApplicationLoader.getFilesDirFixed(), FOLDER), String.valueOf(user));
    }

    private PlumaMusicDownloads(int account, long user) {
        this.account = account;
        this.user = user;
        folder = folder(user);
        read();
        final NotificationCenter center = NotificationCenter.getInstance(account);
        center.addObserver(this, NotificationCenter.fileLoaded);
        center.addObserver(this, NotificationCenter.fileLoadFailed);
        center.addObserver(this, NotificationCenter.fileLoadProgressChanged);
        AndroidUtilities.runOnUIThread(this::next);
        AndroidUtilities.runOnUIThread(this::words, 5000);
    }

    private void stop() {
        if (writeLater) {
            write();
        }
        stopped = true;
        final NotificationCenter center = NotificationCenter.getInstance(account);
        center.removeObserver(this, NotificationCenter.fileLoaded);
        center.removeObserver(this, NotificationCenter.fileLoadFailed);
        center.removeObserver(this, NotificationCenter.fileLoadProgressChanged);
        for (Entry entry : entries.values()) {
            cancel(entry);
        }
        listeners.clear();
    }

    void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void changed() {
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onMusicDownloads();
        }
    }

    // --- What there is ---

    State stateOf(long track) {
        final Entry entry = entries.get(track);
        return entry == null ? State.NONE : entry.state;
    }

    float progressOf(long track) {
        final Entry entry = entries.get(track);
        return entry == null ? 0 : entry.progress;
    }

    // How far all of them are, from 0 to 1.
    float progressOf(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        float sum = 0;
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            sum += stateOf(track.id) == State.DONE ? 1 : progressOf(track.id);
        }
        return tracks.isEmpty() ? 0 : sum / tracks.size();
    }

    // The state of several tracks as of one: all of them that can be are here, some are on their way,
    // or neither.
    State stateOf(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        boolean all = true, any = false;
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            final State state = stateOf(track.id);
            if (state == State.WAITING || state == State.LOADING) {
                return State.LOADING;
            }
            any |= state == State.DONE;
            all &= state == State.DONE || state == State.NONE && track.unavailable;
        }
        return all && any ? State.DONE : State.NONE;
    }

    // The state of what was downloaded as a whole, by its own list: the page may show only a part of it.
    // A recording the source no longer has is not waited for.
    State stateOf(Collection collection) {
        boolean all = true, any = false;
        for (long id : collection.tracks) {
            final Entry entry = entries.get(id);
            if (entry != null && (entry.state == State.WAITING || entry.state == State.LOADING)) {
                return State.LOADING;
            }
            any |= entry != null && entry.state == State.DONE;
            all &= entry != null && (entry.state == State.DONE || entry.track.unavailable);
        }
        return all && any ? State.DONE : State.NONE;
    }

    float progressOf(Collection collection) {
        float sum = 0;
        for (long id : collection.tracks) {
            sum += stateOf(id) == State.DONE ? 1 : progressOf(id);
        }
        return collection.tracks.isEmpty() ? 0 : sum / collection.tracks.size();
    }

    // The file of a track, null when it is not on the device.
    File fileOf(long track) {
        final Entry entry = entries.get(track);
        return entry != null && entry.state == State.DONE ? file(track) : null;
    }

    private File file(long track) {
        return new File(folder, track + ".m4a");
    }

    // --- The words of what is here ---

    private File words(long track) {
        return new File(folder, track + ".words");
    }

    // A few kilobytes, read when the user opens them.
    TL_plumaMusic.TL_lyrics lyricsOf(long track) {
        final File file = words(track);
        if (stateOf(track) != State.DONE || !file.exists()) {
            return null;
        }
        try {
            final SerializedData data = new SerializedData(Files.readAllBytes(file.toPath()));
            return TL_plumaMusic.TL_lyrics.TLdeserialize(data, data.readInt32(true), true);
        } catch (Exception e) {
            FileLog.e(e); // it is asked for again
            return null;
        }
    }

    void keepLyrics(long track, TL_plumaMusic.TL_lyrics lyrics) {
        if (stateOf(track) != State.DONE) {
            return;
        }
        final SerializedData data = new SerializedData();
        lyrics.serializeToStream(data);
        final byte[] bytes = data.toByteArray();
        queue.postRunnable(() -> {
            final File part = new File(folder, track + ".words.part");
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(bytes);
            } catch (IOException e) {
                FileLog.e(e);
                delete(part);
                return;
            }
            if (!part.renameTo(words(track))) {
                delete(part);
            }
        });
    }

    // One after another, what was downloaded before the words were kept too.
    private final HashSet<Long> askedWords = new HashSet<>();

    private void words() {
        if (stopped) {
            return;
        }
        for (Entry entry : entries.values()) {
            final long track = entry.track.id;
            if (entry.state == State.DONE && !askedWords.contains(track) && !words(track).exists()) {
                askedWords.add(track);
                final TL_plumaMusic.TL_getLyrics method = new TL_plumaMusic.TL_getLyrics();
                method.track_id = track;
                PlumaMusicApi.send(account, method, (lyrics, error) -> {
                    if (lyrics != null) {
                        keepLyrics(track, lyrics);
                        words();
                    } // else there is no network: the next start of the app, or the next download, goes on
                });
                return;
            }
        }
    }

    // The last downloaded first; those on their way before them.
    List<Entry> list(boolean done) {
        final ArrayList<Entry> list = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (done == (entry.state == State.DONE)) {
                list.add(entry);
            }
        }
        if (done) {
            Collections.reverse(list);
        }
        return list;
    }

    List<Collection> collections() {
        return new ArrayList<>(collections.values());
    }

    Collection collection(PlumaMusicItem item) {
        return collections.get(key(item));
    }

    // Its tracks that are on the device, in its order.
    ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracksOf(Collection collection) {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        for (long id : collection.tracks) {
            final Entry entry = entries.get(id);
            if (entry != null) {
                tracks.add(entry.track);
            }
        }
        return tracks;
    }

    long size() {
        long size = 0;
        for (Entry entry : entries.values()) {
            size += entry.state == State.DONE ? entry.size : 0;
        }
        return size;
    }

    long size(Collection collection) {
        long size = 0;
        for (long id : collection.tracks) {
            final Entry entry = entries.get(id);
            size += entry != null && entry.state == State.DONE ? entry.size : 0;
        }
        return size;
    }

    long limit() {
        return limit;
    }

    // What is here already stays: the limit is for what is downloaded from now on.
    void setLimit(long bytes) {
        if (limit != bytes) {
            limit = bytes;
            write();
            changed();
        }
    }

    // What is here and what is being loaded besides the entry.
    private boolean fits(Entry entry, long size) {
        long taken = size() + size;
        for (Entry other : entries.values()) {
            if (other != entry && other.state == State.LOADING && other.file != null) {
                taken += other.file.getDocument().size;
            }
        }
        return limit == 0 || taken <= limit;
    }

    private static boolean hasSpace(long size) {
        return ApplicationLoader.getFilesDirFixed().getUsableSpace() - size >= RESERVED_SPACE;
    }

    // Nothing more fits: the rest would only say the same. The files on their way still come.
    private void full(int why) {
        for (Entry entry : entries.values()) {
            if (entry.state == State.WAITING || entry.state == State.LOADING && entry.file == null) {
                entry.state = State.FAILED;
            }
        }
        write();
        changed();
        BulletinFactory.global().createErrorBulletin(LocaleController.getString(why)).show();
    }

    private static String key(PlumaMusicItem item) {
        return item.kind == PlumaMusicItem.Kind.LIKED ? "liked" : (item.kind == PlumaMusicItem.Kind.ALBUM ? "album " : "playlist ") + item.id;
    }

    // --- Changing it ---

    // collection is the album, the playlist or the liked ones the tracks are, null for tracks by themselves.
    void download(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, PlumaMusicItem collection) {
        final ArrayList<Long> ids = new ArrayList<>();
        final boolean liked = collection != null && collection.kind == PlumaMusicItem.Kind.LIKED;
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            final Entry entry = entries.get(track.id);
            if (!liked || !track.unavailable || entry != null) {
                ids.add(track.id);
            }
            if (entry == null ? !track.unavailable : entry.state == State.FAILED) {
                entries.remove(track.id);
                entries.put(track.id, new Entry(track, State.WAITING, 0));
            }
        }
        if (liked || collection != null && (collection.kind == PlumaMusicItem.Kind.ALBUM || collection.kind == PlumaMusicItem.Kind.PLAYLIST)) {
            collections.put(key(collection), new Collection(liked ? null : (TLObject) collection.source, ids));
        }
        write();
        changed();
        next();
    }

    void remove(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        final ArrayList<File> files = new ArrayList<>();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            final Entry entry = entries.remove(track.id);
            if (entry != null) {
                cancel(entry);
                files.add(file(track.id));
                files.add(words(track.id));
                askedWords.remove(track.id);
            }
        }
        // A collection with nothing left of it is not one.
        collections.values().removeIf(collection -> tracksOf(collection).isEmpty());
        write();
        queue.postRunnable(() -> {
            for (File file : files) {
                delete(file);
            }
        });
        changed();
        next();
    }

    // The rest of it is not downloaded; what has come stays, for it may have taken hours.
    void stop(Collection collection) {
        remove(collection, false);
    }

    void remove(Collection collection) {
        remove(collection, true);
    }

    // What another downloaded list has too stays with it.
    private void remove(Collection collection, boolean done) {
        collections.values().remove(collection);
        final HashSet<Long> others = new HashSet<>();
        for (Collection other : collections.values()) {
            others.addAll(other.tracks);
        }
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> tracks = new ArrayList<>();
        for (long id : collection.tracks) {
            final Entry entry = entries.get(id);
            if (entry != null && (done || entry.state != State.DONE) && !others.contains(id)) {
                tracks.add(entry.track);
            }
        }
        remove(tracks);
    }

    void removeAll() {
        final ArrayList<TL_plumaMusic.TL_plumaMusicTrack> all = new ArrayList<>();
        for (Entry entry : entries.values()) {
            all.add(entry.track);
        }
        remove(all);
    }

    // --- Loading ---

    private long startedAt, answered;

    private void next() {
        AndroidUtilities.cancelRunOnUIThread(nextLater);
        if (stopped) {
            return;
        }
        int loading = 0, waiting = 0;
        for (Entry entry : entries.values()) {
            loading += entry.state == State.LOADING ? 1 : 0;
            waiting += entry.state == State.WAITING ? 1 : 0;
        }
        final long now = SystemClock.elapsedRealtime(), wait = startedAt + PlumaMusicRules.downloadGap(waiting, answered) - now;
        if (waiting > 0 && loading < AT_ONCE && startedAt > 0 && wait > 0) {
            AndroidUtilities.runOnUIThread(nextLater, wait);
            return;
        }
        final int atOnce = waiting > PlumaMusicRules.LONG_LIST ? 1 : AT_ONCE;
        for (Entry entry : entries.values()) {
            if (loading >= atOnce) {
                break;
            }
            if (entry.state == State.WAITING) {
                loading++;
                entry.state = State.LOADING;
                entry.progress = 0;
                entry.attempts = 0;
                entry.askedAt = startedAt = now;
                ask(entry);
            }
        }
    }

    private final Runnable nextLater = this::next;

    private boolean isLoading(Entry entry) {
        return !stopped && entries.get(entry.track.id) == entry && entry.state == State.LOADING;
    }

    private void ask(Entry entry) {
        final TL_plumaMusic.TL_getTrackFile method = new TL_plumaMusic.TL_getTrackFile();
        method.id = entry.track.id;
        method.quality = new TL_plumaMusic.TL_plumaMusicQualityHigh();
        PlumaMusicApi.send(account, method, (answer, error) -> {
            if (!isLoading(entry)) {
                return;
            }
            if (answer != null && answer.document != null && answer.document.id != 0) {
                answered = SystemClock.elapsedRealtime() - entry.askedAt;
                load(entry, answer.document);
                return;
            }
            final long wait = PlumaMusicRules.afterError(answer != null ? PlumaMusicRules.UNAVAILABLE : error, ++entry.attempts, SystemClock.elapsedRealtime() - entry.askedAt);
            if (wait < 0) {
                answered = Long.MAX_VALUE; // the source was asked
                if (wait == PlumaMusicRules.GONE) {
                    entry.track.unavailable = true;
                    entry.written = null;
                }
                failed(entry);
            } else {
                AndroidUtilities.runOnUIThread(() -> {
                    if (isLoading(entry)) {
                        ask(entry);
                    }
                }, wait);
            }
        });
    }

    private void load(Entry entry, TLRPC.Document document) {
        if (!fits(entry, document.size)) {
            entry.file = null;
            full(R.string.PlumaMusicDownloadLimit);
            return;
        }
        // The app's cache has the file first, and the copy is made beside it.
        if (!hasSpace(2 * document.size)) {
            entry.file = null;
            full(R.string.PlumaMusicDownloadNoSpace);
            return;
        }
        entry.file = PlumaMusicFile.of(PlumaMusicMessage.of(account, entry.track));
        entry.file.setDocument(document);
        entry.loading = FileLoader.getAttachFileName(document);
        final File cached = FileLoader.getInstance(account).getPathToAttach(document, null, false, true);
        if (cached != null && cached.exists() && cached.length() == document.size) {
            keep(entry, cached);
        } else {
            FileLoader.getInstance(account).loadFile(document, entry.file.message, FileLoader.PRIORITY_NORMAL, 0);
        }
    }

    private void cancel(Entry entry) {
        if (entry.state == State.LOADING && entry.file != null && !isPlaying(entry)) {
            FileLoader.getInstance(account).cancelLoadFile(entry.file.getDocument());
        }
    }

    private static boolean isPlaying(Entry entry) {
        return PlumaMusicPlayer.isCurrent(entry.track.id);
    }

    private void failed(Entry entry) {
        entry.state = State.FAILED;
        entry.file = null;
        entry.loading = null;
        writeSoon();
        changed();
        next();
    }

    // The file has come into the app's cache: a copy of it stays here, and the cache keeps its own only
    // while the player reads it.
    private void keep(Entry entry, File cached) {
        final File to = file(entry.track.id), part = new File(folder, entry.track.id + ".part");
        final long expected = entry.file.getDocument().size;
        final boolean leave = isPlaying(entry);
        entry.loading = null;
        queue.postRunnable(() -> {
            boolean done = false;
            try {
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    throw new IOException("no folder for the music");
                }
                AndroidUtilities.copyFile(cached, part);
                done = part.length() == expected && part.renameTo(to);
            } catch (IOException e) {
                FileLog.e(e);
            }
            if (!done) {
                delete(part);
            } else if (!leave && !cached.delete()) {
                FileLog.d("pluma music: the cache keeps its copy of a track");
            }
            final boolean kept = done;
            AndroidUtilities.runOnUIThread(() -> {
                if (!isLoading(entry)) {
                    if (kept && entries.get(entry.track.id) == null) {
                        queue.postRunnable(() -> delete(to)); // it was removed meanwhile
                    }
                    return;
                }
                if (!kept) {
                    failed(entry);
                    return;
                }
                entry.state = State.DONE;
                entry.size = expected;
                entry.file = null;
                // The order of the index is that of the downloads.
                entries.remove(entry.track.id);
                entries.put(entry.track.id, entry);
                writeSoon();
                changed();
                next();
                words();
            });
        });
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        final Entry entry = loading((String) args[0]);
        if (entry == null) {
            return;
        }
        if (id == NotificationCenter.fileLoaded) {
            keep(entry, (File) args[1]);
        } else if (id == NotificationCenter.fileLoadFailed) {
            // The player may have stopped the same file: it is asked for again a few times.
            if (++entry.attempts > 3) {
                failed(entry);
            } else {
                AndroidUtilities.runOnUIThread(() -> {
                    if (isLoading(entry) && entry.loading != null) {
                        ask(entry);
                    }
                }, 1000L * entry.attempts);
            }
        } else {
            final long loaded = (Long) args[1], total = (Long) args[2];
            final float progress = total <= 0 ? 0 : Math.min(1f, loaded / (float) total);
            if (progress - entry.progress >= 0.02f) {
                entry.progress = progress;
                changed();
            }
        }
    }

    private Entry loading(String name) {
        if (name != null) {
            for (Entry entry : entries.values()) {
                if (entry.state == State.LOADING && name.equals(entry.loading)) {
                    return entry;
                }
            }
        }
        return null;
    }

    // --- The index ---

    private static String write(TLObject object) {
        final SerializedData data = new SerializedData();
        object.serializeToStream(data);
        return Utilities.bytesToHex(data.toByteArray());
    }

    private static SerializedData open(String hex) {
        return new SerializedData(Utilities.hexToBytes(hex));
    }

    private boolean writeLater;

    // A file that came is written into the index with those that came after it. An app that is ended
    // before that downloads them again.
    private void writeSoon() {
        if (entries.size() <= LONG_INDEX) {
            write();
        } else if (!writeLater) {
            writeLater = true;
            AndroidUtilities.runOnUIThread(() -> {
                if (writeLater && !stopped) {
                    write();
                }
            }, INDEX_EVERY_MS);
        }
    }

    private void write() {
        writeLater = false;
        final JSONObject index = new JSONObject();
        try {
            final JSONArray tracks = new JSONArray();
            for (Entry entry : entries.values()) {
                if (entry.written == null) {
                    entry.written = write(entry.track);
                }
                tracks.put(new JSONObject().put("track", entry.written).put("size", entry.size)
                        .put("state", entry.state == State.LOADING ? State.WAITING.name() : entry.state.name()));
            }
            index.put("tracks", tracks);
            final JSONArray lists = new JSONArray();
            for (Collection collection : collections.values()) {
                if (collection.source == null) {
                    lists.put(new JSONObject().put("liked", true).put("tracks", new JSONArray(collection.tracks)));
                    continue;
                }
                lists.put(new JSONObject().put("album", collection.source instanceof TL_plumaMusic.TL_plumaMusicAlbum)
                        .put("source", write(collection.source)).put("tracks", new JSONArray(collection.tracks)));
            }
            index.put("collections", lists);
            index.put("limit", limit);
        } catch (JSONException e) {
            FileLog.e(e);
            return;
        }
        final byte[] bytes = index.toString().getBytes(StandardCharsets.UTF_8);
        queue.postRunnable(() -> {
            final File part = new File(folder, INDEX + ".part");
            try {
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    throw new IOException("no folder for the music");
                }
                try (FileOutputStream out = new FileOutputStream(part)) {
                    out.write(bytes);
                    out.getFD().sync();
                }
                if (!part.renameTo(new File(folder, INDEX))) {
                    throw new IOException("the index of the music is not written");
                }
            } catch (IOException e) {
                FileLog.e(e);
            }
        });
    }

    // On the thread that asks for the first time: the index is small, and whether a track is here is
    // asked before it plays. A file that is gone is asked for again when its album or playlist is.
    private void read() {
        final File file = new File(folder, INDEX);
        if (!file.exists()) {
            return;
        }
        try (FileInputStream in = new FileInputStream(file)) {
            final byte[] bytes = new byte[(int) file.length()];
            int read = 0;
            while (read < bytes.length) {
                final int n = in.read(bytes, read, bytes.length - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            final JSONObject index = new JSONObject(new String(bytes, 0, read, StandardCharsets.UTF_8));
            limit = index.optLong("limit");
            final JSONArray tracks = index.getJSONArray("tracks");
            for (int i = 0; i < tracks.length(); i++) {
                final JSONObject saved = tracks.getJSONObject(i);
                final SerializedData data = open(saved.getString("track"));
                final TL_plumaMusic.TL_plumaMusicTrack track = TL_plumaMusic.TL_plumaMusicTrack.TLdeserialize(data, data.readInt32(true), true);
                final State state = State.valueOf(saved.getString("state"));
                if (state != State.DONE || file(track.id).length() == saved.getLong("size")) {
                    entries.put(track.id, new Entry(track, state, saved.getLong("size")));
                }
            }
            final JSONArray lists = index.getJSONArray("collections");
            for (int i = 0; i < lists.length(); i++) {
                final JSONObject saved = lists.getJSONObject(i);
                TLObject source = null;
                if (!saved.optBoolean("liked")) {
                    final SerializedData data = open(saved.getString("source"));
                    source = saved.getBoolean("album") ? TL_plumaMusic.TL_plumaMusicAlbum.TLdeserialize(data, data.readInt32(true), true)
                            : TL_plumaMusic.TL_plumaMusicPlaylist.TLdeserialize(data, data.readInt32(true), true);
                }
                final ArrayList<Long> ids = new ArrayList<>();
                final JSONArray list = saved.getJSONArray("tracks");
                for (int j = 0; j < list.length(); j++) {
                    ids.add(list.getLong(j));
                }
                final Collection collection = new Collection(source, ids);
                collections.put(key(collection.item()), collection);
            }
        } catch (Exception e) {
            FileLog.e(e); // an index that cannot be read is an empty one: the music is downloaded again
        }
    }

    private static void delete(File file) {
        final File[] inside = file.listFiles();
        if (inside != null) {
            for (File child : inside) {
                delete(child);
            }
        }
        if (file.exists() && !file.delete()) {
            FileLog.d("pluma music: a file of the downloads is not deleted");
        }
    }
}
