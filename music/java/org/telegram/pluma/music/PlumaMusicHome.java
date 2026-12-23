package org.telegram.pluma.music;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.List;

// The home screen from the answer of plumaMusic.getHome: its sections by their kinds, the stable
// names of the server (ADR 0077, section 6). The app titles them; a kind it does not know is left
// out. Mixes stand together as cards: the three personal ones wide, those of genres in a shelf.
final class PlumaMusicHome {
    // A shelf with its title; open is what the title leads to, null for nothing.
    static final class Shelf {
        final CharSequence title;
        final PlumaMusicItem open;
        final PlumaMusicShelfCell.Content content;

        Shelf(CharSequence title, PlumaMusicItem open, PlumaMusicShelfCell.Content content) {
            this.title = title;
            this.open = open;
            this.content = content;
        }
    }

    final ArrayList<Shelf> shelves = new ArrayList<>();
    // What the search screen offers before a query: the charts and the mixes there are.
    final ArrayList<PlumaMusicItem> tiles = new ArrayList<>();

    private static final String CHART = "chart_";
    private static final String GENRE = "mix_genre_";

    // Something on it that is to have a picture has none yet.
    boolean isBare() {
        for (Shelf shelf : shelves) {
            for (PlumaMusicItem item : shelf.content.items) {
                if (item.cover == null && (item.kind == PlumaMusicItem.Kind.ALBUM || item.kind == PlumaMusicItem.Kind.ARTIST || item.kind == PlumaMusicItem.Kind.STATION)) {
                    return true;
                }
            }
        }
        return false;
    }

    PlumaMusicHome(List<TL_plumaMusic.TL_plumaMusicSection> sections) {
        final ArrayList<PlumaMusicItem> picks = new ArrayList<>(), genres = new ArrayList<>(), charts = new ArrayList<>();
        int picksAt = -1, genresAt = -1;
        for (TL_plumaMusic.TL_plumaMusicSection section : sections) {
            final int title = title(section.kind);
            if (title == 0) {
                continue;
            }
            final String name = LocaleController.getString(title);
            final boolean hasTracks = section.tracks != null && !section.tracks.isEmpty();
            if (section.kind.startsWith(GENRE)) {
                if (hasTracks) {
                    genresAt = genresAt < 0 ? shelves.size() : genresAt;
                    genres.add(PlumaMusicItem.mix(name, section.tracks).in(PlumaMusicPalette.ROW_MIXES, genres.size()));
                }
            } else if (section.kind.startsWith("mix_")) {
                if (hasTracks) {
                    picksAt = picksAt < 0 ? shelves.size() : picksAt;
                    picks.add(PlumaMusicItem.mix(name, section.tracks).in(PlumaMusicPalette.ROW_PICKS, picks.size()));
                }
            } else if (section.kind.startsWith(CHART)) {
                if (hasTracks) {
                    final PlumaMusicItem chart = PlumaMusicItem.chart(name, chart(section.kind), section.tracks);
                    charts.add(chart);
                    add(name, chart, section.kind, PlumaMusicShelfCell.Look.CHART, one(chart));
                }
            } else {
                final ArrayList<PlumaMusicItem> items = items(section);
                if (!items.isEmpty()) {
                    add(name, null, section.kind, section.kind.equals("artists") ? PlumaMusicShelfCell.Look.CIRCLES : PlumaMusicShelfCell.Look.SQUARES, items);
                }
            }
        }
        if (!genres.isEmpty()) {
            shelves.add(genresAt, new Shelf(LocaleController.getString(R.string.PlumaMusicHomeMadeForYou), null,
                    new PlumaMusicShelfCell.Content("genres", PlumaMusicShelfCell.Look.SQUARES, genres)));
        }
        if (!picks.isEmpty()) {
            shelves.add(picksAt, new Shelf(LocaleController.getString(R.string.PlumaMusicHomeTopPicks), null,
                    new PlumaMusicShelfCell.Content("picks", PlumaMusicShelfCell.Look.PICKS, picks)));
        }
        // In the tiles' grid of two columns the one beside and the one below have other colours too.
        for (PlumaMusicItem chart : charts) {
            tiles.add(PlumaMusicItem.chart(chart.title, (TL_plumaMusic.PlumaMusicChart) chart.source, chart.tracks));
        }
        for (PlumaMusicItem mix : picks) {
            tiles.add(PlumaMusicItem.mix(mix.title, mix.tracks));
        }
        for (PlumaMusicItem mix : genres) {
            tiles.add(PlumaMusicItem.mix(mix.title, mix.tracks));
        }
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).in(0, i);
        }
    }

    private void add(CharSequence title, PlumaMusicItem open, String key, PlumaMusicShelfCell.Look look, ArrayList<PlumaMusicItem> items) {
        shelves.add(new Shelf(title, open, new PlumaMusicShelfCell.Content(key, look, items)));
    }

    private static ArrayList<PlumaMusicItem> one(PlumaMusicItem item) {
        final ArrayList<PlumaMusicItem> list = new ArrayList<>();
        list.add(item);
        return list;
    }

    private static ArrayList<PlumaMusicItem> items(TL_plumaMusic.TL_plumaMusicSection section) {
        final ArrayList<PlumaMusicItem> items = new ArrayList<>();
        if (section.playlists != null) {
            for (TL_plumaMusic.TL_plumaMusicPlaylist playlist : section.playlists) {
                items.add(PlumaMusicItem.of(playlist).in(PlumaMusicPalette.ROW_PLAYLISTS, items.size()));
            }
        }
        if (section.albums != null) {
            for (TL_plumaMusic.TL_plumaMusicAlbum album : section.albums) {
                items.add(PlumaMusicItem.of(album));
            }
        }
        if (section.artists != null) {
            for (TL_plumaMusic.TL_plumaMusicArtist artist : section.artists) {
                items.add((section.kind.equals("stations") ? PlumaMusicItem.station(artist) : PlumaMusicItem.of(artist)).in(PlumaMusicPalette.ROW_STATIONS, items.size()));
            }
        }
        if (section.tracks != null) {
            for (TL_plumaMusic.TL_plumaMusicTrack track : section.tracks) {
                items.add(PlumaMusicItem.of(track));
            }
        }
        return items;
    }

    static TL_plumaMusic.PlumaMusicChart chart(String kind) {
        switch (kind) {
            case "chart_cis":
                return new TL_plumaMusic.TL_plumaMusicChartCis();
            case "chart_world":
                return new TL_plumaMusic.TL_plumaMusicChartWorld();
            default:
                return new TL_plumaMusic.TL_plumaMusicChartPluma();
        }
    }

    // The title of a section, 0 for a kind this version does not know.
    static int title(String kind) {
        switch (kind) {
            case "mix_deeper":
                return R.string.PlumaMusicHomeMixDeeper;
            case "mix_recall":
                return R.string.PlumaMusicHomeMixRecall;
            case "mix_new":
                return R.string.PlumaMusicHomeMixNew;
            case "recent":
                return R.string.PlumaMusicHomeRecent;
            case "stations":
                return R.string.PlumaMusicHomeStations;
            case "new_albums":
                return R.string.PlumaMusicHomeNewAlbums;
            case "artists":
                return R.string.PlumaMusicHomeArtists;
            case "chart_cis":
                return R.string.PlumaMusicHomeChartCis;
            case "chart_world":
                return R.string.PlumaMusicHomeChartWorld;
            case "chart_pluma":
                return R.string.PlumaMusicHomeChartPluma;
            case "mix_genre_pop":
                return R.string.PlumaMusicHomeMixGenrePop;
            case "mix_genre_rock":
                return R.string.PlumaMusicHomeMixGenreRock;
            case "mix_genre_alternative":
                return R.string.PlumaMusicHomeMixGenreAlternative;
            case "mix_genre_hiphop":
                return R.string.PlumaMusicHomeMixGenreHiphop;
            case "mix_genre_electronic":
                return R.string.PlumaMusicHomeMixGenreElectronic;
            case "mix_genre_soul":
                return R.string.PlumaMusicHomeMixGenreSoul;
            case "mix_genre_metal":
                return R.string.PlumaMusicHomeMixGenreMetal;
            case "mix_genre_folk":
                return R.string.PlumaMusicHomeMixGenreFolk;
            case "mix_genre_jazz":
                return R.string.PlumaMusicHomeMixGenreJazz;
            case "mix_genre_classical":
                return R.string.PlumaMusicHomeMixGenreClassical;
            case "mix_genre_blues":
                return R.string.PlumaMusicHomeMixGenreBlues;
            case "mix_genre_reggae":
                return R.string.PlumaMusicHomeMixGenreReggae;
            case "mix_genre_country":
                return R.string.PlumaMusicHomeMixGenreCountry;
            case "mix_genre_latin":
                return R.string.PlumaMusicHomeMixGenreLatin;
            default:
                return 0;
        }
    }
}
