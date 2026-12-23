package org.telegram.pluma.music;

// The section's decisions that need no screen: what an answer of the server means for a track that
// is to play, and where it starts. No Android here: ci/patch_test.py runs it.
public final class PlumaMusicRules {
    // The server's errors (ADR 0077, section 6).
    public static final String PREPARING = "MUSIC_TRACK_PREPARING";
    public static final String TRACK_UNAVAILABLE = "MUSIC_TRACK_UNAVAILABLE";
    public static final String TRACK_INVALID = "MUSIC_TRACK_INVALID";
    public static final String UNAVAILABLE = "MUSIC_UNAVAILABLE";
    public static final String LINK_INVALID = "MUSIC_LINK_INVALID";
    public static final String FILE_INVALID = "MUSIC_FILE_INVALID";
    public static final String TRANSFERS_TOO_MUCH = "MUSIC_TRANSFERS_TOO_MUCH";
    public static final String SIGN_IN_INVALID = "MUSIC_SIGN_IN_INVALID";
    // What a sign-in to another service ended with: the server had these to say (plumaMusicSignIn).
    public static final String SIGN_IN_EMPTY = "EMPTY", SIGN_IN_REFUSED = "REFUSED", SIGN_IN_LIMITED = "LIMITED";
    public static final String SIGN_IN_PARTIAL = "PARTIAL", SIGN_IN_TOO_MUCH = "TOO_MUCH", SIGN_IN_FAILED = "FAILED";
    private static final String FLOOD_WAIT = "FLOOD_WAIT_";

    // The server holds a request for the file for up to 8 seconds before it says PREPARING, so the
    // next one follows soon; after this long the track is given up.
    public static final long GIVE_UP_MS = 2 * 60 * 1000;
    private static final long LONGEST_FLOOD_WAIT_MS = 30 * 1000;

    // What to do after an error of plumaMusic.getTrackFile.
    public static final long GONE = -1;    // the source has no such recording: the next track plays
    public static final long FAILED = -2;  // the music does not answer: say so and stop

    private PlumaMusicRules() {
    }

    // The milliseconds to wait before asking for a track's file again, GONE or FAILED. attempt
    // counts the answers so far from 1, waited is the time since the first request.
    public static long afterError(String error, int attempt, long waited) {
        if (error == null) {
            return FAILED;
        }
        if (TRACK_UNAVAILABLE.equals(error) || TRACK_INVALID.equals(error)) {
            return GONE;
        }
        long delay;
        if (PREPARING.equals(error)) {
            delay = Math.min(500L * Math.max(1, attempt), 3000);
        } else if (floodWait(error) > 0) {
            delay = floodWait(error) * 1000L;
            if (delay > LONGEST_FLOOD_WAIT_MS) {
                return FAILED;
            }
        } else {
            return FAILED;
        }
        return waited + delay > GIVE_UP_MS ? FAILED : delay;
    }

    // A list longer than this is downloaded at a walk: every track of it is asked of the server's source,
    // which shuts out an address that asks for too much, and the music stops for everybody.
    public static final int LONG_LIST = 50;
    private static final long LONG_LIST_GAP_MS = 10 * 1000;
    // An answer as quick as this came from what the server keeps, and cost its source nothing.
    private static final long KEPT_ANSWER_MS = 1000;

    // The least time between the starts of two downloads. waiting is how many are still to come,
    // answered how long the server took to give the file of the last one.
    public static long downloadGap(int waiting, long answered) {
        return waiting <= LONG_LIST || answered < KEPT_ANSWER_MS ? 0 : LONG_LIST_GAP_MS;
    }

    // About how many bytes so many seconds take: the average of the server's files (219 kbit/s).
    public static long estimate(long seconds) {
        return Math.max(0, seconds) * 219_000 / 8;
    }

    // The seconds of a FLOOD_WAIT_X, 0 for any other error.
    public static int floodWait(String error) {
        if (error == null || !error.startsWith(FLOOD_WAIT)) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(error.substring(FLOOD_WAIT.length())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // Where the player starts: MessageObject.forceSeekTo is a part of the track, 0..1, not seconds;
    // -1 is the beginning.
    public static float startFraction(int startSeconds, double duration) {
        if (startSeconds <= 0 || duration <= 0 || startSeconds >= duration) {
            return -1;
        }
        return (float) (startSeconds / duration);
    }

    // Whether a track can be sent to start at this second: the server drops one that is not within it.
    public static boolean isTimecode(int second, int duration) {
        return second > 0 && (duration <= 0 || second < duration);
    }

    // The second at a place of the line of a timecode, 0..1: its end is the last second a track can start at.
    public static int secondAt(float place, int duration) {
        return Math.round(Math.max(0, Math.min(1, place)) * Math.max(0, duration - 1));
    }

    public static float placeOf(int second, int duration) {
        return duration <= 1 ? 0 : Math.max(0, Math.min(1, second / (float) (duration - 1)));
    }

    // The line of the lyrics that is sung at this moment: the last one that has begun, -1 before the
    // first. Lines without a time belong to the one before them.
    public static int lineAt(int[] times, long now) {
        int line = -1;
        for (int i = 0; i < times.length; i++) {
            if (times[i] >= 0) {
                if (times[i] > now) {
                    break;
                }
                line = i;
            }
        }
        return line;
    }

    // A track is reported as playing when it starts, when it goes on after a pause or a seek, and
    // then every minute; the server keeps what it heard for no longer than 90 seconds.
    public static final long REPORT_EVERY_MS = 60 * 1000;

    // Whether the queue is close enough to its end to ask for more of it.
    public static boolean needsMore(int index, int size) {
        return index >= 0 && size - index <= 3;
    }

    // The queue's next tracks move behind the ones put to play next: the places of the queue, as
    // indexes of the old one followed by those of the added tracks (size, size + 1, ...).
    public static int[] insertNext(int size, int current, int added) {
        final int[] order = new int[size + added];
        final int head = Math.min(Math.max(current + 1, 0), size);
        for (int i = 0; i < head; i++) {
            order[i] = i;
        }
        for (int i = 0; i < added; i++) {
            order[head + i] = size + i;
        }
        for (int i = head; i < size; i++) {
            order[added + i] = i;
        }
        return order;
    }

    public static final int MAX_PLAYLIST_TITLE = 128;
    public static final int MAX_PLAYLIST_ABOUT = 255;

    // The title of a playlist as the server takes it, or null for one it refuses.
    public static String playlistTitle(CharSequence typed) {
        final String title = typed == null ? "" : typed.toString().trim();
        return title.isEmpty() || title.codePointCount(0, title.length()) > MAX_PLAYLIST_TITLE ? null : title;
    }

    // How much room music takes, in no more than three digits: megabytes to the tens of them, from
    // a hundred on gigabytes.
    public static String size(long bytes) {
        final double mega = Math.max(0, bytes) / 1048576.0;
        if (Math.round(mega) < 100) {
            return digits(mega, 1) + " MB";
        }
        return digits(mega / 1024, 2) + " GB";
    }

    private static String digits(double value, int most) {
        final int after = value >= 99.95 ? 0 : value >= 9.995 ? 1 : most;
        final String text = String.format(java.util.Locale.US, "%." + after + "f", value);
        return after == 0 ? text : text.replaceAll("\\.?0+$", "");
    }

    // Where a clip starts that takes over at this second of the song, or the song that takes over
    // from its clip: at the same second, or at the beginning where there is no such second.
    public static int takeOver(int second, int duration) {
        return duration > 0 && second >= duration - 2 ? 0 : Math.max(0, second);
    }

    // Where a jump of some seconds leads, within the track; one over the end stops just before it.
    public static long jump(long nowMs, int seconds, long durationMs) {
        final long to = nowMs + seconds * 1000L;
        return Math.max(0, durationMs > 0 ? Math.min(to, Math.max(0, durationMs - 1000)) : to);
    }
}
