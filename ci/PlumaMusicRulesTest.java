package org.telegram.pluma.music;

import java.util.Arrays;

// Checks of PlumaMusicRules and PlumaMusicPalette on a JVM; ci/patch_test.py compiles and runs it
// (MusicAppTest).
public final class PlumaMusicRulesTest {
    private static int checks;

    public static void main(String[] args) {
        errors();
        start();
        queue();
        colours();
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

    private static void queue() {
        check(Arrays.equals(PlumaMusicRules.insertNext(4, 1, 2), new int[]{0, 1, 4, 5, 2, 3}), "after the current track");
        check(Arrays.equals(PlumaMusicRules.insertNext(3, 2, 1), new int[]{0, 1, 2, 3}), "at the end");
        check(Arrays.equals(PlumaMusicRules.insertNext(2, -1, 1), new int[]{2, 0, 1}), "before all, with none current");
        check(PlumaMusicRules.needsMore(7, 10) && !PlumaMusicRules.needsMore(6, 10) && !PlumaMusicRules.needsMore(-1, 10), "near the end");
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
