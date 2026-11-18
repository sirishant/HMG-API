package hmgapi.mods.creta;

/**
 * Android Auto's lanes as the Creta cluster draws them (the 0xF1 lane frame).
 *
 * From the parked lane test (18 Nov 2026, run 2, video of the cluster):
 *  - byte 1: the number of lanes (1 to 8 drawn); byte 2: pocket lanes (a bracket, left
 *    count in the high nibble): Maps has none, so 0; bytes 11-18: nothing visible;
 *  - byte 3+k: lane k's status, two bits per arrow slot (slot j in bits 2j, 2j+1):
 *    0 hidden, 1 white, 2 blue, 3 grey. The EV6 layout's single 1/2 per lane hid every
 *    arrow after the first: "left + straight" showed as left only (17 Nov 08:07);
 *  - bytes 19+3k..21+3k: up to three arrows. 1-8 are whole arrows (1 straight, 2 slight
 *    right, 3 right, 4 sharp right, 5 U-turn, 6 sharp left, 7 left, 8 slight left);
 *    9 and up are pieces of combined arrows: the car's own "left and straight" lane is
 *    0x09 (the straight stem) with 0x0c (the left branch), drawn as one arrow.
 *  - a lane with nothing to show keeps its place as an empty cell (status 0).
 *
 * Colours (owner's choice, 18 Nov): with one recommended lane its recommended directions
 * are blue; with several, white; the other directions grey; all white when Maps marks none. Combinations other than left + straight aren't known yet (second test): such a
 * lane shows its recommended direction, else its first, as a whole arrow. Maps' U-turn
 * right (India's U-turn) has no known arrow yet, so it isn't drawn.
 */
final class CretaLanes {
    static final byte LANES = (byte) 0xF1;
    static final int LEN = 81, MAX_LANES = 8, MAX_ARROWS = 3;
    static final int HIDDEN = 0, WHITE = 1, BLUE = 2, GREY = 3;

    /** Android Auto's lane shapes */
    static final int S = 1, SL = 2, SR = 3, L = 4, R = 5, SHL = 6, SHR = 7, UL = 8, UR = 9;
    /** whole arrows, by Android Auto shape (0: none known) */
    private static final int[] WHOLE = {0, 1, 8, 2, 7, 3, 6, 4, 5, 0};
    /** combined arrows the car itself draws: shapes in order, and their pieces */
    private static final int[][][] COMBOS = {
        {{S, L}, {0x09, 0x0c}},
    };

    private CretaLanes() {}

    static int whole(int shape) {
        return shape >= 0 && shape < WHOLE.length ? WHOLE[shape] : 0;
    }

    /**
     * shapes[k][j], lit[k][j]: lane k's directions as Maps sends them (left lane first).
     * Returns the cluster's 81-byte frame.
     */
    static byte[] frame(int[][] shapes, boolean[][] lit) {
        byte[] f = new byte[LEN];
        f[0] = LANES;
        int n = shapes == null ? 0 : Math.min(shapes.length, MAX_LANES);
        f[1] = (byte) n;
        int litLanes = 0;
        for (int k = 0; k < n; k++) {
            if (shapes[k] == null || lit == null || lit[k] == null || lit[k].length != shapes[k].length) {
                shapes[k] = new int[0];
                if (lit != null) lit[k] = new boolean[0];
            }
            boolean laneLit = false;
            for (int j = 0; j < shapes[k].length; j++) laneLit |= lit[k][j] && whole(shapes[k][j]) != 0;
            if (laneLit) litLanes++;
        }
        for (int k = 0; k < n; k++) {
            int[] codes = new int[MAX_ARROWS], colour = new int[MAX_ARROWS];
            int m = lane(shapes[k], lit[k], litLanes, codes, colour);
            int status = 0;
            for (int j = 0; j < m; j++) {
                status |= colour[j] << (2 * j);
                f[19 + 3 * k + j] = (byte) codes[j];
            }
            f[3 + k] = (byte) status;
        }
        return f;
    }

    /** one lane's arrows and colours; returns how many */
    static int lane(int[] shapes, boolean[] lit, int litLanes, int[] codes, int[] colour) {
        // the drawable directions, each once
        int[] sh = new int[shapes.length];
        boolean[] on = new boolean[shapes.length];
        int d = 0;
        for (int j = 0; j < shapes.length; j++) {
            if (whole(shapes[j]) == 0) continue;
            int at = -1;
            for (int i = 0; i < d; i++) if (sh[i] == shapes[j]) at = i;
            if (at >= 0) {
                on[at] |= lit[j];
            } else {
                sh[d] = shapes[j];
                on[d++] = lit[j];
            }
        }
        if (d == 0) return 0;
        for (int[][] c : COMBOS) {
            if (c[0].length != d) continue;
            boolean all = true;
            for (int i = 0; i < d && all; i++) all = indexOf(sh, d, c[0][i]) >= 0;
            if (!all) continue;
            for (int i = 0; i < d; i++) {
                codes[i] = c[1][i];
                colour[i] = col(on[indexOf(sh, d, c[0][i])], litLanes);
            }
            return d;
        }
        int pick = 0;
        for (int i = 0; i < d; i++) {
            if (on[i]) {
                pick = i;
                break;
            }
        }
        codes[0] = whole(sh[pick]);
        colour[0] = col(on[pick], litLanes);
        return 1;
    }

    /** litLanes: how many lanes Maps recommends */
    private static int col(boolean lit, int litLanes) {
        if (litLanes == 0) return WHITE;
        if (!lit) return GREY;
        return litLanes == 1 ? BLUE : WHITE;
    }

    private static int indexOf(int[] a, int n, int v) {
        for (int i = 0; i < n; i++) if (a[i] == v) return i;
        return -1;
    }
}
