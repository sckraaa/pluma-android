package org.telegram.pluma.music;

import java.util.Arrays;

// Checks of PlumaMusicRules and PlumaMusicPalette on a JVM; ci/patch_test.py compiles and runs it
// (MusicAppTest).
public final class PlumaMusicRulesTest {
    private static int checks;

    public static void main(String[] args) {
        errors();
        start();
        timecode();
        lyrics();
        queue();
        colours();
        sizes();
        places();
        titles();
        System.out.println("PlumaMusicRulesTest: " + checks + " checks passed");
    }

    private static void check(boolean condition, String what) {
        checks++;
        if (!condition) {
            throw new AssertionError(what);
        }
    }

    // What an error of plumaMusic.getTrackFile does.
    private static void errors() {
        long waited = 0;
        int attempt = 0;
        while (true) {
            final long wait = PlumaMusicRules.afterError("MUSIC_TRACK_PREPARING", ++attempt, waited);
            if (wait < 0) {
                check(wait == PlumaMusicRules.FAILED, "a track that is never ready is given up, not called gone");
                break;
            }
            check(wait >= 500 && wait <= 3000, "attempt " + attempt + " waits " + wait);
            waited += wait;
        }
        check(waited > 100 * 1000 && waited <= PlumaMusicRules.GIVE_UP_MS, "given up after " + waited);
        check(attempt < 60, attempt + " requests are more than the server lets through at once");
        check(PlumaMusicRules.downloadGap(12, 5000) == 0, "an album is downloaded without pauses");
        check(PlumaMusicRules.downloadGap(2000, 5000) == 10_000, "a long list spares the source");
        check(PlumaMusicRules.downloadGap(2000, 300) == 0, "what the server keeps costs the source nothing");
        check(PlumaMusicRules.estimate(200 * 60) == 328_500_000L, "the size of 200 minutes");
        check(PlumaMusicRules.afterError("MUSIC_TRACK_UNAVAILABLE", 1, 0) == PlumaMusicRules.GONE, "no recording");
        check(PlumaMusicRules.afterError("MUSIC_TRACK_INVALID", 1, 0) == PlumaMusicRules.GONE, "no track");
        check(PlumaMusicRules.afterError("MUSIC_UNAVAILABLE", 1, 0) == PlumaMusicRules.FAILED, "the music is away");
        check(PlumaMusicRules.afterError("ERR_ENTERPRISE_IS_BLOCKED", 1, 0) == PlumaMusicRules.FAILED, "not served");
        check(PlumaMusicRules.afterError(null, 1, 0) == PlumaMusicRules.FAILED, "no answer");
        check(PlumaMusicRules.afterError("FLOOD_WAIT_3", 1, 0) == 3000, "a short wait is waited");
        check(PlumaMusicRules.afterError("FLOOD_WAIT_600", 1, 0) == PlumaMusicRules.FAILED, "a long one is not");
        check(PlumaMusicRules.floodWait("FLOOD_WAIT_x") == 0 && PlumaMusicRules.floodWait("MUSIC_UNAVAILABLE") == 0, "no wait");
    }

    // forceSeekTo of the player is a part of the track, not seconds.
    private static void start() {
        check(Math.abs(PlumaMusicRules.startFraction(47, 188) - 0.25f) < 1e-6, "47 s of 188 is a quarter");
        check(PlumaMusicRules.startFraction(0, 188) == -1, "the beginning");
        check(PlumaMusicRules.startFraction(188, 188) == -1, "the end is no place to start");
        check(PlumaMusicRules.startFraction(200, 188) == -1, "past the end: another recording may be shorter");
        check(PlumaMusicRules.startFraction(47, 0) == -1, "a length that is not known");
    }

    // The second a track is sent to start at, and the place of the line for it.
    private static void timecode() {
        check(PlumaMusicRules.isTimecode(72, 236) && PlumaMusicRules.isTimecode(235, 236), "within the track");
        check(!PlumaMusicRules.isTimecode(0, 236) && !PlumaMusicRules.isTimecode(-3, 236), "the beginning is no timecode");
        check(!PlumaMusicRules.isTimecode(236, 236), "the server drops one at the end");
        check(PlumaMusicRules.isTimecode(72, 0), "a length that is not known");
        check(PlumaMusicRules.secondAt(0, 236) == 0 && PlumaMusicRules.secondAt(1, 236) == 235, "the ends of the line");
        check(PlumaMusicRules.secondAt(-1, 236) == 0 && PlumaMusicRules.secondAt(2, 236) == 235, "a finger past the ends");
        for (int second = 0; second < 236; second++) {
            check(PlumaMusicRules.secondAt(PlumaMusicRules.placeOf(second, 236), 236) == second, "there and back at " + second);
        }
        check(PlumaMusicRules.placeOf(5, 1) == 0 && PlumaMusicRules.placeOf(5, 0) == 0, "no line for a track without a length");
    }

    private static void lyrics() {
        final int[] times = {1000, 4000, -1, 9000};
        check(PlumaMusicRules.lineAt(times, 0) == -1, "before the first line");
        check(PlumaMusicRules.lineAt(times, 1000) == 0 && PlumaMusicRules.lineAt(times, 3999) == 0, "the first line");
        check(PlumaMusicRules.lineAt(times, 5000) == 1, "a line without a time is not sung by itself");
        check(PlumaMusicRules.lineAt(times, 100000) == 3 && PlumaMusicRules.lineAt(new int[0], 5) == -1, "the last line, and none");
    }

    private static void queue() {
        check(Arrays.equals(PlumaMusicRules.insertNext(4, 1, 2), new int[]{0, 1, 4, 5, 2, 3}), "after the current track");
        check(Arrays.equals(PlumaMusicRules.insertNext(3, 2, 1), new int[]{0, 1, 2, 3}), "at the end");
        check(Arrays.equals(PlumaMusicRules.insertNext(2, -1, 1), new int[]{2, 0, 1}), "before all, with none current");
        check(PlumaMusicRules.needsMore(7, 10) && !PlumaMusicRules.needsMore(6, 10) && !PlumaMusicRules.needsMore(-1, 10), "near the end");
    }

    // No more than three digits, and gigabytes from a hundred megabytes on.
    private static void sizes() {
        final long mega = 1 << 20;
        final String[] sizes = {"0 MB", "7.4 MB", "8 MB", "42.7 MB", "99 MB", "0.1 GB", "0.15 GB", "1 GB", "12.5 GB", "128 GB"};
        final double[] of = {0, 7.4, 8, 42.7, 99, 102.4, 153.6, 1024, 12800, 131072};
        for (int i = 0; i < of.length; i++) {
            check(sizes[i].equals(PlumaMusicRules.size((long) (of[i] * mega))), "size " + of[i] + ": " + PlumaMusicRules.size((long) (of[i] * mega)));
        }
    }

    private static void places() {
        check(PlumaMusicRules.takeOver(42, 180) == 42 && PlumaMusicRules.takeOver(42, 0) == 42, "the same second");
        check(PlumaMusicRules.takeOver(200, 180) == 0 && PlumaMusicRules.takeOver(179, 180) == 0, "a second the clip does not have");
        check(PlumaMusicRules.jump(60_000, 5, 180_000) == 65_000 && PlumaMusicRules.jump(60_000, -5, 180_000) == 55_000, "a jump");
        check(PlumaMusicRules.jump(2_000, -5, 180_000) == 0 && PlumaMusicRules.jump(178_000, 5, 180_000) == 179_000, "a jump over an end");
    }

    private static void colours() {
        final int count = PlumaMusicPalette.count();
        for (int row : new int[]{PlumaMusicPalette.ROW_PICKS, PlumaMusicPalette.ROW_MIXES, PlumaMusicPalette.ROW_STATIONS, PlumaMusicPalette.ROW_PLAYLISTS}) {
            for (int place = 0; place < 40; place++) {
                final int[] now = PlumaMusicPalette.at(row, place);
                check(!Arrays.equals(now, PlumaMusicPalette.at(row, place + 1)), "neighbours of row " + row + " at " + place);
                // The one below in a grid of two columns.
                check(!Arrays.equals(now, PlumaMusicPalette.at(row, place + 2)), "one below of row " + row + " at " + place);
                check(Math.abs(hue(now[0]) - hue(PlumaMusicPalette.at(row, place + 1)[0])) > 40, "neighbours look alike at " + place);
            }
        }
        check(Arrays.equals(PlumaMusicPalette.at(0, count), PlumaMusicPalette.at(0, 0)), "the families go round");
        check(Arrays.equals(PlumaMusicPalette.of(-5), PlumaMusicPalette.of(-5)) && PlumaMusicPalette.of(Long.MIN_VALUE).length == 3, "by an id");
    }

    private static float hue(int color) {
        return java.awt.Color.RGBtoHSB(color >> 16 & 0xff, color >> 8 & 0xff, color & 0xff, null)[0] * 360;
    }

    private static void titles() {
        check("Утро".equals(PlumaMusicRules.playlistTitle("  Утро \n")), "trimmed");
        check(PlumaMusicRules.playlistTitle(" \t") == null && PlumaMusicRules.playlistTitle(null) == null, "no title");
        final String longest = "ж".repeat(PlumaMusicRules.MAX_PLAYLIST_TITLE);
        check(longest.equals(PlumaMusicRules.playlistTitle(longest)) && PlumaMusicRules.playlistTitle(longest + "ж") == null, "the longest");
        check("🎵".repeat(100).equals(PlumaMusicRules.playlistTitle("🎵".repeat(100))), "characters, not halves of them");
    }
}
