package org.telegram.pluma.music;

// The colours of the section's drawn cards and covers: those of the mixes and of whatever has no
// picture of its own. Items of one row take their family by their place in it, so that two
// neighbours never look alike, whatever is in them. No Android here: ci/patch_test.py runs it.
public final class PlumaMusicPalette {
    // A family: the start and the end of its gradient and its highlight. In an order where each is
    // about 135 degrees of hue away from the next: red, green, indigo, amber, teal, pink, lime, blue.
    private static final int[][] FAMILIES = {
        {0xffff453a, 0xffff7a59, 0xffffb199},
        {0xff1fb86a, 0xff6bd66b, 0xffc6f432},
        {0xff4b5bff, 0xff6e8bff, 0xffa7b8ff},
        {0xffff9f0a, 0xffffc53d, 0xffffe58a},
        {0xff00b8b0, 0xff2ed3c6, 0xff9af0e6},
        {0xffff3d9a, 0xffff6fb5, 0xffffb3d9},
        {0xffa4d420, 0xffc9f04d, 0xffeafb9a},
        {0xff0a84ff, 0xff46a6ff, 0xff9dd0ff},
    };

    // Where each kind of row starts, so that rows one above the other differ too.
    public static final int ROW_PICKS = 1;
    public static final int ROW_MIXES = 0;
    public static final int ROW_STATIONS = 3;
    public static final int ROW_PLAYLISTS = 5;

    private PlumaMusicPalette() {
    }

    public static int count() {
        return FAMILIES.length;
    }

    // The family of the item at place of a row that starts at row: {start, end, highlight}.
    public static int[] at(int row, int place) {
        return FAMILIES[Math.floorMod(row + place, FAMILIES.length)].clone();
    }

    // The family of an item shown alone, by its id: always the same for it.
    public static int[] of(long id) {
        return FAMILIES[(int) Math.floorMod(id * 31 + 7, (long) FAMILIES.length)].clone();
    }
}
