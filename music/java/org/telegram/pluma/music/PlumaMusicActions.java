package org.telegram.pluma.music;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// What a tap does on any screen of the section: opening a page, playing, the menus, saving, and
// the playlists.
final class PlumaMusicActions implements PlumaMusicShelfCell.Delegate {
    private final BaseFragment screen;
    private final int account;
    // The player lies over the screen: its menus are over it, and it goes when a page opens.
    private final ViewGroup over;
    private final Runnable leave;

    // screen is one of the section, or a chat that has something of it.
    PlumaMusicActions(BaseFragment screen) {
        this(screen, screen.getCurrentAccount(), null, null);
    }

    // The music of an account goes on when another is selected: the player acts for the one it plays for.
    PlumaMusicActions(BaseFragment screen, int account, ViewGroup over, Runnable leave) {
        this.account = account;
        this.screen = screen;
        this.over = over;
        this.leave = leave;
    }

    private ItemOptions options(View anchor) {
        PlumaMusicUi.tick();
        return over == null ? ItemOptions.makeOptions(screen, anchor) : ItemOptions.makeOptions(over, screen.getResourceProvider(), anchor);
    }

    private void open(BaseFragment page) {
        if (leave != null) {
            leave.run();
        }
        screen.presentFragment(page);
    }

    private void show(android.app.Dialog dialog) {
        if (over == null) {
            screen.showDialog(dialog);
        } else {
            dialog.show();
        }
    }

    private BulletinFactory bulletins() {
        return notices != null ? BulletinFactory.of(notices, screen == null ? null : screen.getResourceProvider())
                : over == null ? BulletinFactory.of(screen) : BulletinFactory.global();
    }

    // Where a sheet shows what was done: over itself, not under.
    private android.widget.FrameLayout notices;

    PlumaMusicActions noticesIn(android.widget.FrameLayout notices) {
        this.notices = notices;
        return this;
    }

    private boolean shows(PlumaMusicItem.Kind kind, long id) {
        return screen instanceof PlumaMusicScreen && ((PlumaMusicScreen) screen).shows(kind, id);
    }

    private int account() {
        return account;
    }

    private PlumaMusicLibrary library() {
        return PlumaMusicLibrary.getInstance(account());
    }

    private static String string(int key) {
        return LocaleController.getString(key);
    }

    private void done(int text) {
        PlumaMusicUi.done();
        bulletins().createSimpleBulletin(R.raw.contact_check, string(text)).show();
    }

    // What was done, and a way to where it is; page is null where the user is there already.
    private void done(int text, Utilities.Callback0Return<BaseFragment> page) {
        if (page == null) {
            done(text);
            return;
        }
        PlumaMusicUi.done();
        notice(R.raw.contact_check, text, page);
    }

    private void notice(int icon, int text, Utilities.Callback0Return<BaseFragment> page) {
        bulletins().createSimpleBulletin(icon, string(text), string(R.string.PlumaMusicGo), () -> open(page.run())).show();
    }

    private Utilities.Callback0Return<BaseFragment> liked() {
        return screen instanceof PlumaMusicListActivity && ((PlumaMusicListActivity) screen).isLiked() ? null : PlumaMusicListActivity::liked;
    }

    private Utilities.Callback0Return<BaseFragment> downloads() {
        return screen instanceof PlumaMusicDownloadsActivity ? null : PlumaMusicDownloadsActivity::new;
    }

    // A track the user waited for has come.
    void downloaded() {
        if (downloads() == null) {
            done(R.string.PlumaMusicDownloaded);
        } else {
            notice(R.raw.contact_check, R.string.PlumaMusicDownloaded, downloads());
        }
    }

    void removeDownload(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean tell) {
        PlumaMusicDownloads.getInstance(account()).remove(tracks);
        if (tell) {
            done(R.string.PlumaMusicDownloadRemoved);
        }
    }

    void removeDownload(PlumaMusicDownloads.Collection collection) {
        PlumaMusicDownloads.getInstance(account()).remove(collection);
        done(R.string.PlumaMusicDownloadRemoved);
    }

    private void failed(String error) {
        PlumaMusicUi.wrong();
        bulletins().createErrorBulletin(PlumaMusicApi.message(error, R.string.PlumaMusicActionFailed)).show();
    }

    // --- Opening and playing ---

    @Override
    public void onItemClick(PlumaMusicItem item) {
        PlumaMusicUi.tick();
        switch (item.kind) {
            case LIKED:
                open(PlumaMusicListActivity.liked());
                break;
            case RECENT:
                open(new PlumaMusicListActivity(PlumaMusicListActivity.Part.HISTORY));
                break;
            case DOWNLOADS:
                open(new PlumaMusicDownloadsActivity());
                break;
            case ARTIST:
                open(new PlumaMusicArtistActivity((TL_plumaMusic.TL_plumaMusicArtist) item.source));
                break;
            case STATION:
                playRadio(-item.id, item.title);
                break;
            case TRACK:
                playTrack((TL_plumaMusic.TL_plumaMusicTrack) item.source);
                break;
            default:
                open(new PlumaMusicCollectionActivity(item));
        }
    }

    @Override
    public void onItemPlay(PlumaMusicItem item, boolean shuffle) {
        if (item.tracks != null && !item.tracks.isEmpty()) {
            PlumaMusicUi.thud();
            PlumaMusicPlayer.getInstance().playAll(account(), item.tracks, shuffle, item.title, null);
        }
    }

    @Override
    public void onItemMenu(PlumaMusicItem item, View anchor) {
        itemMenu(item, anchor);
    }

    @Override
    public void onTrackClick(PlumaMusicItem list, int index) {
        play(list.tracks, index, list.title, list.kind == PlumaMusicItem.Kind.CHART
                ? PlumaMusicPages.queue(account(), PlumaMusicPages.chart((TL_plumaMusic.PlumaMusicChart) list.source), list.tracks.size()) : null);
    }

    @Override
    public void onTrackMenu(TL_plumaMusic.TL_plumaMusicTrack track, View anchor) {
        trackMenu(track, anchor, null);
    }

    // A tap on a track of a list: the one that plays is paused or goes on, another one starts the
    // list from it.
    void play(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, int index, CharSequence from, PlumaMusicQueue.Loader more) {
        PlumaMusicUi.tick();
        if (PlumaMusicPlayer.isCurrent(tracks.get(index).id)) {
            PlumaMusicPlayer.getInstance().toggle();
        } else {
            PlumaMusicPlayer.getInstance().play(account(), tracks, index, from, more, 0);
        }
    }

    private void playTrack(TL_plumaMusic.TL_plumaMusicTrack track) {
        play(Collections.singletonList(track), 0, track.title, null);
    }

    // The radio of a track (its id) or of an artist (the id with a minus): it goes on from its last
    // track for as long as it plays.
    private int radioRequest;

    void playRadio(long seed, CharSequence title) {
        PlumaMusicApi.cancel(account(), radioRequest);
        final AlertDialog progress = new AlertDialog(screen.getContext(), AlertDialog.ALERT_TYPE_SPINNER);
        radioRequest = radio(seed, tracks -> {
            radioRequest = 0;
            progress.dismiss();
            if (tracks.isEmpty()) {
                bulletins().createErrorBulletin(string(R.string.PlumaMusicRadioEmpty)).show();
            } else {
                PlumaMusicPlayer.getInstance().playAll(account(), tracks, false, LocaleController.getString(R.string.PlumaMusicStation) + ": " + title,
                        (last, more) -> radio(last.id, more, error -> more.run(null)));
            }
        }, error -> {
            radioRequest = 0;
            progress.dismiss();
            failed(error);
        });
        progress.setOnCancelListener(dialog -> PlumaMusicApi.cancel(account(), radioRequest));
        progress.showDelayed(400);
    }

    private static final int RADIO_PAGE = 25;

    private int radio(long seed, Utilities.Callback<List<TL_plumaMusic.TL_plumaMusicTrack>> done, Utilities.Callback<String> failed) {
        final TL_plumaMusic.TL_getRadio method = new TL_plumaMusic.TL_getRadio();
        method.track_id = seed;
        method.limit = RADIO_PAGE;
        return PlumaMusicApi.send(account(), method, (items, error) -> {
            if (items instanceof TL_plumaMusic.TL_items) {
                done.run(((TL_plumaMusic.TL_items) items).tracks);
            } else {
                failed.run(error == null ? PlumaMusicApi.NO_ANSWER : error);
            }
        });
    }

    // --- The menus ---

    // The player's "next", as large as the other icons of a menu.
    static Drawable next() {
        final LayerDrawable icon = new LayerDrawable(new Drawable[]{ApplicationLoader.applicationContext.getResources().getDrawable(R.drawable.ic_action_next).mutate()});
        icon.setLayerSize(0, dp(24), dp(24));
        return icon;
    }

    // playlist is the user's playlist the track is shown in, null elsewhere.
    void trackMenu(TL_plumaMusic.TL_plumaMusicTrack track, View anchor, TL_plumaMusic.TL_plumaMusicPlaylist playlist) {
        final ItemOptions options = options(anchor);
        final List<TL_plumaMusic.TL_plumaMusicTrack> one = Collections.singletonList(track);
        final boolean saved = library().hasTrack(track.id);
        options.addIf(!track.unavailable, 0, next(), string(R.string.PlumaMusicPlayNext), () -> PlumaMusicPlayer.getInstance().enqueue(account(), one, false));
        options.addIf(!track.unavailable, R.drawable.msg_list, string(R.string.PlumaMusicAddToQueue), () -> PlumaMusicPlayer.getInstance().enqueue(account(), one, true));
        options.add(saved ? R.drawable.media_like_active : R.drawable.msg_input_like, string(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary), () -> saveTrack(track, !saved));
        options.add(R.drawable.msg_add, string(R.string.PlumaMusicAddToPlaylist), () -> addToPlaylist(one));
        if (playlist != null && playlist.creator) {
            options.add(R.drawable.msg_delete, string(R.string.PlumaMusicRemoveFromPlaylist), true, () -> removeFromPlaylist(playlist, track));
        }
        options.addGap();
        options.addIf(!track.unavailable, R.drawable.live_stream, string(R.string.PlumaMusicStartRadio), () -> playRadio(track.id, track.title));
        options.addIf(track.album != null && !shows(PlumaMusicItem.Kind.ALBUM, track.album_id), R.drawable.msg_media, string(R.string.PlumaMusicOpenAlbum), () -> openAlbum(track));
        options.addIf(track.artist_id != 0 && !shows(PlumaMusicItem.Kind.ARTIST, track.artist_id), R.drawable.msg_openprofile, string(R.string.PlumaMusicOpenArtist), () -> openArtist(track.artist_id, track.performer));
        options.addGap();
        options.add(R.drawable.msg_forward, string(R.string.PlumaMusicSendToChat), () -> share(PlumaMusicItem.of(track)));
        downloadLine(options, one, null, track.unavailable);
        show(options, anchor);
    }

    void itemMenu(PlumaMusicItem item, View anchor) {
        if (item.kind == PlumaMusicItem.Kind.LIKED || item.kind == PlumaMusicItem.Kind.RECENT || item.kind == PlumaMusicItem.Kind.DOWNLOADS) {
            onItemClick(item);
            return;
        }
        final ItemOptions options = options(anchor);
        switch (item.kind) {
            case TRACK:
                trackMenu((TL_plumaMusic.TL_plumaMusicTrack) item.source, anchor, null);
                return;
            case STATION:
            case ARTIST: {
                final boolean saved = library().hasArtist(item.id);
                options.add(R.drawable.live_stream, string(R.string.PlumaMusicStartRadio), () -> playRadio(-item.id, item.title));
                options.add(saved ? R.drawable.media_like_active : R.drawable.msg_input_like, string(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary), () -> saveArtist(item.id, !saved));
                options.addIf(item.kind == PlumaMusicItem.Kind.STATION, R.drawable.msg_openprofile, string(R.string.PlumaMusicOpenArtist),
                        () -> open(new PlumaMusicArtistActivity((TL_plumaMusic.TL_plumaMusicArtist) item.source)));
                break;
            }
            case ALBUM: {
                final boolean saved = library().hasAlbum(item.id);
                final TL_plumaMusic.TL_plumaMusicAlbum album = (TL_plumaMusic.TL_plumaMusicAlbum) item.source;
                withTracks(options, item);
                options.add(saved ? R.drawable.media_like_active : R.drawable.msg_input_like, string(saved ? R.string.PlumaMusicRemoveFromLibrary : R.string.PlumaMusicAddToLibrary), () -> saveAlbum(item.id, !saved));
                options.addIf(album.artist_id != 0, R.drawable.msg_openprofile, string(R.string.PlumaMusicOpenArtist), () -> openArtist(album.artist_id, album.performer));
                break;
            }
            case PLAYLIST: {
                final TL_plumaMusic.TL_plumaMusicPlaylist playlist = (TL_plumaMusic.TL_plumaMusicPlaylist) item.source;
                withTracks(options, item);
                if (playlist.creator) {
                    options.add(R.drawable.msg_edit, string(R.string.PlumaMusicEditPlaylist), () -> editPlaylist(playlist));
                    options.add(R.drawable.msg_delete, string(R.string.PlumaMusicDeletePlaylist), true, () -> deletePlaylist(playlist, null));
                }
                break;
            }
            default:
                withTracks(options, item);
        }
        show(options, anchor);
    }

    private void show(ItemOptions options, View anchor) {
        options.setGravity(LocaleController.isRTL ? android.view.Gravity.LEFT : android.view.Gravity.RIGHT);
        if (!(anchor instanceof android.widget.ImageView)) {
            options.setScrimViewBackground(Theme.createRoundRectDrawable(dp(14), PlumaMusicUi.background(screen.getResourceProvider())));
        }
        options.show();
    }

    // Sending to chats, by the app's own window.
    void share(PlumaMusicItem item) {
        PlumaMusicShare.open(screen.getContext(), over == null ? screen : null, this::bulletins, item, screen.getResourceProvider());
    }

    // Keeping tracks on the device, or taking them off it.
    private void downloadLine(ItemOptions options, List<TL_plumaMusic.TL_plumaMusicTrack> tracks, PlumaMusicItem of, boolean gone) {
        final PlumaMusicDownloads downloads = PlumaMusicDownloads.getInstance(account());
        final PlumaMusicDownloads.State state = downloads.stateOf(tracks);
        if (state == PlumaMusicDownloads.State.DONE) {
            options.add(R.drawable.msg_delete, string(R.string.PlumaMusicRemoveDownload), () -> removeDownload(tracks, true));
        } else if (state == PlumaMusicDownloads.State.LOADING) {
            options.add(R.drawable.msg_cancel, string(R.string.AccActionCancelDownload), () -> downloads.remove(tracks));
        } else if (!gone) {
            options.add(R.drawable.msg_download, string(R.string.PlumaMusicDownload), () -> download(tracks, of));
        }
    }

    void download(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, PlumaMusicItem of) {
        PlumaMusicDownloads.getInstance(account()).download(tracks, of);
        if (over != null) {
            return; // the button of the player shows it itself
        }
        if (downloads() == null) {
            bulletins().createSimpleBulletin(R.raw.ic_download, string(R.string.PlumaMusicDownloading)).show();
        } else {
            notice(R.raw.ic_download, R.string.PlumaMusicDownloading, downloads());
        }
    }

    // Playing next, the queue and adding to a playlist, for everything that has tracks: those of an
    // album or a playlist are asked for first.
    private void withTracks(ItemOptions options, PlumaMusicItem item) {
        options.add(next(), string(R.string.PlumaMusicPlayNext), () -> tracksOf(item, tracks -> PlumaMusicPlayer.getInstance().enqueue(account(), tracks, false)));
        options.add(R.drawable.msg_list, string(R.string.PlumaMusicAddToQueue), () -> tracksOf(item, tracks -> PlumaMusicPlayer.getInstance().enqueue(account(), tracks, true)));
        options.add(R.drawable.msg_add, string(R.string.PlumaMusicAddToPlaylist), () -> tracksOf(item, this::addToPlaylist));
        if (item.kind == PlumaMusicItem.Kind.ALBUM || item.kind == PlumaMusicItem.Kind.PLAYLIST) {
            options.add(R.drawable.msg_forward, string(R.string.PlumaMusicSendToChat), () -> share(item));
        }
        options.add(R.drawable.msg_download, string(R.string.PlumaMusicDownload), () -> tracksOf(item, tracks -> download(tracks, item)));
    }

    private void tracksOf(PlumaMusicItem item, Utilities.Callback<List<TL_plumaMusic.TL_plumaMusicTrack>> done) {
        if (item.kind == PlumaMusicItem.Kind.MIX) {
            done.run(item.tracks);
            return;
        }
        PlumaMusicPages.all(account(), item, (tracks, error) -> {
            if (error != null) {
                failed(error);
            } else if (tracks.isEmpty()) {
                bulletins().createErrorBulletin(string(R.string.PlumaMusicEmpty)).show();
            } else {
                done.run(tracks);
            }
        });
    }

    private void openAlbum(TL_plumaMusic.TL_plumaMusicTrack track) {
        final TL_plumaMusic.TL_plumaMusicAlbum album = new TL_plumaMusic.TL_plumaMusicAlbum();
        album.id = track.album_id;
        album.title = track.album;
        album.performer = track.performer;
        album.cover = track.cover;
        open(new PlumaMusicCollectionActivity(PlumaMusicItem.of(album)));
    }

    void openArtist(long id, String name) {
        final TL_plumaMusic.TL_plumaMusicArtist artist = new TL_plumaMusic.TL_plumaMusicArtist();
        artist.id = id;
        artist.name = name;
        open(new PlumaMusicArtistActivity(artist));
    }

    // --- The library ---

    private Utilities.Callback<String> saved(boolean save) {
        return error -> {
            if (error != null) {
                failed(error);
            } else {
                done(save ? R.string.PlumaMusicAddedToLibrary : R.string.PlumaMusicRemovedFromLibrary);
            }
        };
    }

    void saveTrack(TL_plumaMusic.TL_plumaMusicTrack track, boolean save) {
        library().saveTrack(track.id, save, error -> {
            if (error != null) {
                failed(error);
            } else {
                done(save ? R.string.PlumaMusicAddedToLiked : R.string.PlumaMusicRemovedFromLiked, save ? liked() : null);
            }
        });
    }

    void saveAlbum(long id, boolean save) {
        library().saveAlbum(id, save, saved(save));
    }

    void saveArtist(long id, boolean save) {
        library().saveArtist(id, save, saved(save));
    }

    // --- Playlists ---

    // A picture of the user's own for a playlist; null for the one that is drawn of its tracks.
    void setCover(TL_plumaMusic.TL_plumaMusicPlaylist playlist, org.telegram.tgnet.TLRPC.InputFile picture) {
        final TL_plumaMusic.TL_setPlaylistCover method = new TL_plumaMusic.TL_setPlaylistCover();
        method.playlist = input(playlist);
        method.file = picture;
        PlumaMusicApi.send(account(), method, (changed, error) -> {
            if (error != null) {
                failed(error);
            } else {
                library().edited();
                done(R.string.PlumaMusicCoverChanged);
            }
        });
    }

    static TL_plumaMusic.TL_inputPlumaMusicPlaylist input(TL_plumaMusic.TL_plumaMusicPlaylist playlist) {
        final TL_plumaMusic.TL_inputPlumaMusicPlaylist input = new TL_plumaMusic.TL_inputPlumaMusicPlaylist();
        input.id = playlist.id;
        input.access_hash = playlist.access_hash;
        return input;
    }

    private static ArrayList<Long> ids(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        final ArrayList<Long> ids = new ArrayList<>();
        for (TL_plumaMusic.TL_plumaMusicTrack track : tracks) {
            ids.add(track.id);
        }
        return ids;
    }

    // A new playlist with tracks, maybe none; its page opens when it is made from the library.
    void createPlaylist(List<TL_plumaMusic.TL_plumaMusicTrack> tracks, boolean open) {
        nameDialog(R.string.PlumaMusicNewPlaylist, "", "", R.string.Create, (title, about) -> {
            final TL_plumaMusic.TL_createPlaylist method = new TL_plumaMusic.TL_createPlaylist();
            method.title = title;
            method.about = about.isEmpty() ? null : about;
            method.tracks = ids(tracks);
            PlumaMusicApi.send(account(), method, (playlist, error) -> {
                if (error != null) {
                    failed(error);
                    return;
                }
                library().edited();
                if (open) {
                    open(new PlumaMusicCollectionActivity(PlumaMusicItem.of(playlist)));
                } else {
                    done(R.string.PlumaMusicAddedToPlaylist, pageOf(playlist));
                }
            });
        });
    }

    void editPlaylist(TL_plumaMusic.TL_plumaMusicPlaylist playlist) {
        nameDialog(R.string.PlumaMusicEditPlaylist, playlist.title, playlist.about == null ? "" : playlist.about, R.string.Save, (title, about) -> {
            final TL_plumaMusic.TL_editPlaylist method = new TL_plumaMusic.TL_editPlaylist();
            method.playlist = input(playlist);
            method.title = title;
            method.about = about;
            edit(method, 0);
        });
    }

    private void removeFromPlaylist(TL_plumaMusic.TL_plumaMusicPlaylist playlist, TL_plumaMusic.TL_plumaMusicTrack track) {
        final TL_plumaMusic.TL_editPlaylist method = new TL_plumaMusic.TL_editPlaylist();
        method.playlist = input(playlist);
        method.remove = ids(Collections.singletonList(track));
        edit(method, 0);
    }

    // The order after the user moved a track: the server puts the named tracks first, in their order.
    void orderPlaylist(TL_plumaMusic.TL_plumaMusicPlaylist playlist, List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        final TL_plumaMusic.TL_editPlaylist method = new TL_plumaMusic.TL_editPlaylist();
        method.playlist = input(playlist);
        method.order = ids(tracks);
        edit(method, 0);
    }

    // Every change of a playlist: an error leaves it as the server has it, which the screens read again.
    private void edit(TL_plumaMusic.TL_editPlaylist method, int success) {
        PlumaMusicApi.send(account(), method, (playlist, error) -> {
            library().edited();
            if (error != null) {
                failed(error);
            } else if (success != 0) {
                done(success, shows(PlumaMusicItem.Kind.PLAYLIST, playlist.id) ? null : pageOf(playlist));
            }
        });
    }

    private static Utilities.Callback0Return<BaseFragment> pageOf(TL_plumaMusic.TL_plumaMusicPlaylist playlist) {
        return () -> new PlumaMusicCollectionActivity(PlumaMusicItem.of(playlist));
    }

    void deletePlaylist(TL_plumaMusic.TL_plumaMusicPlaylist playlist, Runnable deleted) {
        final AlertDialog dialog = new AlertDialog.Builder(screen.getContext(), screen.getResourceProvider())
                .setTitle(string(R.string.PlumaMusicDeletePlaylist))
                .setMessage(string(R.string.PlumaMusicDeletePlaylistText))
                .setNegativeButton(string(R.string.Cancel), null)
                .setPositiveButton(string(R.string.Delete), (d, which) -> {
                    final TL_plumaMusic.TL_deletePlaylist method = new TL_plumaMusic.TL_deletePlaylist();
                    method.playlist = input(playlist);
                    PlumaMusicApi.send(account(), method, (result, error) -> {
                        if (error != null) {
                            failed(error);
                        } else if (deleted != null) {
                            deleted.run();
                        }
                        library().edited();
                    });
                }).create();
        show(dialog);
        dialog.redPositive();
    }

    // The user's playlists, one of which takes the tracks, and a new one.
    void addToPlaylist(List<TL_plumaMusic.TL_plumaMusicTrack> tracks) {
        final Context context = screen.getContext();
        final Theme.ResourcesProvider resourcesProvider = screen.getResourceProvider();
        final BottomSheet sheet = new BottomSheet(context, false, resourcesProvider);
        sheet.setTitle(string(R.string.PlumaMusicAddToPlaylist), true);
        final ArrayList<TL_plumaMusic.TL_plumaMusicPlaylist> playlists = new ArrayList<>();
        final PlumaMusicPages pages = PlumaMusicPages.library(new TL_plumaMusic.TL_plumaMusicFilterPlaylists());
        final PlumaMusicCells.StateView state = new PlumaMusicCells.StateView(context, resourcesProvider);
        state.setPadding(dp(24), dp(40), dp(24), dp(40));
        final String[] failure = {null};
        final UniversalRecyclerView[] list = {null};
        final Runnable[] load = {null};
        load[0] = () -> {
            failure[0] = null;
            pages.load(account(), (items, error) -> {
                failure[0] = error;
                if (items != null) {
                    playlists.addAll(items.playlists);
                    if (pages.hasMore()) {
                        load[0].run();
                    }
                }
                list[0].adapter.update(true);
            });
        };
        list[0] = new UniversalRecyclerView(context, account(), 0, true, (items, adapter) -> {
            items.add(PlumaMusicCells.LineCell.Factory.of(1, R.drawable.msg_add, string(R.string.PlumaMusicNewPlaylist), true, false, playlists.isEmpty()));
            for (int i = 0; i < playlists.size(); i++) {
                final UItem row = PlumaMusicCells.ItemCell.Factory.of(PlumaMusicItem.of(playlists.get(i)).in(PlumaMusicPalette.ROW_PLAYLISTS, i), null, i == playlists.size() - 1);
                row.checked = true; // a tap takes it, and opens nothing
                items.add(row);
            }
            if (failure[0] != null) {
                items.add(UItem.asCustom(state.error(failure[0], () -> {
                    load[0].run();
                    list[0].adapter.update(true);
                })));
            } else if (playlists.isEmpty() && pages.hasMore()) {
                items.add(UItem.asCustom(state.loading()));
            }
        }, (item, view, position, x, y) -> {
            if (item.id == 1) {
                sheet.dismiss();
                createPlaylist(tracks, false);
            } else if (item.object instanceof PlumaMusicItem) {
                sheet.dismiss();
                final TL_plumaMusic.TL_editPlaylist method = new TL_plumaMusic.TL_editPlaylist();
                method.playlist = input((TL_plumaMusic.TL_plumaMusicPlaylist) ((PlumaMusicItem) item.object).source);
                method.add = ids(tracks);
                edit(method, R.string.PlumaMusicAddedToPlaylist);
            }
        }, null, resourcesProvider);
        list[0].adapter.setApplyBackground(false);
        sheet.setCustomView(list[0]);
        load[0].run();
        list[0].adapter.update(false);
        show(sheet);
    }

    private interface Named {
        void run(String title, String about);
    }

    // The name and the description of a playlist. The dialog stays while the name is empty.
    private void nameDialog(int header, String title, String about, int button, Named done) {
        final Context context = screen.getContext();
        final Theme.ResourcesProvider resourcesProvider = screen.getResourceProvider();
        final LinearLayout fields = new LinearLayout(context);
        fields.setOrientation(LinearLayout.VERTICAL);
        final EditTextBoldCursor name = field(context, resourcesProvider, R.string.PlumaMusicPlaylistName, title, PlumaMusicRules.MAX_PLAYLIST_TITLE, 1);
        final EditTextBoldCursor description = field(context, resourcesProvider, R.string.PlumaMusicPlaylistAbout, about, PlumaMusicRules.MAX_PLAYLIST_ABOUT, 4);
        fields.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 24, 4, 24, 0));
        fields.addView(description, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 8, 24, 8));
        final AlertDialog dialog = new AlertDialog.Builder(context, resourcesProvider)
                .setTitle(string(header))
                .setView(fields)
                .setNegativeButton(string(R.string.Cancel), null)
                .setPositiveButton(string(button), null)
                .create();
        dialog.setDismissDialogByButtons(false);
        final Runnable save = () -> {
            final String typed = PlumaMusicRules.playlistTitle(name.getText());
            if (typed == null) {
                AndroidUtilities.shakeView(name);
                return;
            }
            AndroidUtilities.hideKeyboard(name);
            dialog.dismiss();
            done.run(typed, description.getText().toString().trim());
        };
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> save.run());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                AndroidUtilities.hideKeyboard(name);
                dialog.dismiss();
            });
            AndroidUtilities.runOnUIThread(() -> {
                name.requestFocus();
                AndroidUtilities.showKeyboard(name);
            }, 100);
        });
        name.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_NEXT) {
                description.requestFocus();
                return true;
            }
            return false;
        });
        show(dialog);
    }

    private static EditTextBoldCursor field(Context context, Theme.ResourcesProvider resourcesProvider, int hint, String text, int most, int lines) {
        final EditTextBoldCursor view = new EditTextBoldCursor(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        view.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        view.setHintColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        view.setHintText(LocaleController.getString(hint));
        view.setCursorColor(PlumaMusicUi.accent(resourcesProvider));
        view.setCursorWidth(1.5f);
        view.setLineColors(Theme.getColor(Theme.key_dialogInputField, resourcesProvider), PlumaMusicUi.accent(resourcesProvider), Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
        view.setBackground(null);
        view.setPadding(0, dp(8), 0, dp(8));
        view.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | (lines > 1 ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        view.setImeOptions(lines > 1 ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        view.setMaxLines(lines);
        view.setFilters(new InputFilter[]{new InputFilter.LengthFilter(most)});
        view.setGravity(PlumaMusicUi.start() | android.view.Gravity.CENTER_VERTICAL);
        view.setText(text);
        view.setSelection(view.length());
        view.setContentDescription(LocaleController.getString(hint));
        return view;
    }
}
