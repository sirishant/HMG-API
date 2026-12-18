package hmgapi.engine;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Pure-Java body-colour repainter for stock white car renders (cam_pdw_car*,
 * cam_img_cameraview*), matching ccNC's rearcam paint segmentation.
 *
 * Only white car bodies are recoloured: dark, grey or silver car renders fail the
 * white-region thresholds and are left untouched (returns false). Saturated pixels
 * (tail lamps, sensor waves, warning accents) and dark neutral pixels (glass, tyres,
 * shadows) are never modified.
 */
public final class CameraPaint {
    private CameraPaint() {}

    private static final int MIN_PAINT = 120;
    private static final int MIN_SHADE = 90;
    private static final int MAX_CHROMA = 30;
    private static final int MAX_PIXELS = 1920 * 1080;

    static int lum(int p) {
        int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
        return (r * 77 + g * 150 + b * 29) >> 8;
    }

    static boolean isPaint(int p) {
        if ((p >>> 24) == 0) return false;
        int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max - min <= MAX_CHROMA && ((r * 77 + g * 150 + b * 29) >> 8) >= MIN_PAINT;
    }

    static boolean isShade(int p) {
        if ((p >>> 24) <= 128) return false;
        int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max - min <= MAX_CHROMA && ((r * 77 + g * 150 + b * 29) >> 8) >= MIN_SHADE;
    }

    /**
     * Attempts to segment and repaint a white car render in place.
     * Returns true if a white car body was detected and recoloured, false if the image
     * should stay stock (e.g., dark/silver car, no car-sized region, or invalid bounds).
     */
    public static boolean repaintInPlace(int[] px, int w, int h, int bodyColor) {
        if (px == null || bodyColor == 0 || w < 16 || h < 16) return false;
        long total = (long) w * (long) h;
        if (total > MAX_PIXELS || px.length != (int) total) return false;
        int minCar = Math.max(120, px.length / 400);
        boolean[] mask = car(px, w, h, minCar, 0.18);
        if (mask == null) return false;
        return repaint(px, mask, bodyColor) > 0;
    }

    /** Segments connected white car paint regions, returning null if no white car is found. */
    public static boolean[] car(int[] px, int w, int h, int minCar, double minShare) {
        int n = px.length;
        int[] lab = new int[n];
        Arrays.fill(lab, -1);
        int[] stack = new int[n];
        ArrayList<int[]> reg = new ArrayList<int[]>();
        for (int i = 0; i < n; i++) {
            if (lab[i] >= 0 || !isPaint(px[i])) continue;
            int id = reg.size(), sp = 0, size = 0, x0 = w, y0 = h, x1 = -1, y1 = -1;
            lab[i] = id;
            stack[sp++] = i;
            while (sp > 0) {
                int k = stack[--sp], x = k % w, y = k / w;
                size++;
                if (x < x0) x0 = x;
                if (x > x1) x1 = x;
                if (y < y0) y0 = y;
                if (y > y1) y1 = y;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= h) continue;
                    int row = yy * w;
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx;
                        if (xx < 0 || xx >= w) continue;
                        int q = row + xx;
                        if (lab[q] < 0 && isPaint(px[q])) {
                            lab[q] = id;
                            stack[sp++] = q;
                        }
                    }
                }
            }
            reg.add(new int[] { size, x0, y0, x1, y1 });
        }
        int best = -1;
        boolean[] plate = new boolean[reg.size()];
        for (int k = 0; k < reg.size(); k++) {
            int[] r = reg.get(k);
            int bw = r[3] - r[1] + 1, bh = r[4] - r[2] + 1;
            if (bw > 0.6 * w && bh > 0.6 * h && r[0] > 0.85 * bw * bh) {
                plate[k] = true;
                continue;
            }
            if (best < 0 || r[0] > reg.get(best)[0]) best = k;
        }
        if (best < 0 || reg.get(best)[0] < minCar) return null;
        int[] c = reg.get(best);
        int mx = (int) Math.ceil(0.08 * (c[3] - c[1] + 1));
        int my = (int) Math.ceil(0.02 * (c[4] - c[2] + 1));
        int[] darkEdge = new int[reg.size()], allEdge = new int[reg.size()];
        for (int i = 0; i < n; i++) {
            if (lab[i] < 0) continue;
            int x = i % w, y = i / w;
            for (int dy = -1; dy <= 1; dy++) {
                int yy = y + dy;
                if (yy < 0 || yy >= h) continue;
                int row = yy * w;
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx;
                    if (xx < 0 || xx >= w) continue;
                    int q = row + xx;
                    if (lab[q] == lab[i]) continue;
                    allEdge[lab[i]]++;
                    if (lab[q] < 0 && (px[q] >>> 24) > 128 && lum(px[q]) < MIN_SHADE) darkEdge[lab[i]]++;
                }
            }
        }
        boolean[] keep = new boolean[reg.size()];
        for (int k = 0; k < reg.size(); k++) {
            int[] r = reg.get(k);
            keep[k] = k == best || (!plate[k] && r[0] * 1000L >= 3L * c[0]
                    && 10L * darkEdge[k] < 8L * allEdge[k]
                    && r[1] >= c[1] - mx && r[3] <= c[3] + mx
                    && r[2] >= c[2] - my && r[4] <= c[4] + my);
        }
        boolean[] m = new boolean[n];
        for (int i = 0; i < n; i++) m[i] = lab[i] >= 0 && keep[lab[i]];
        int opaque = 0, masked = 0, boxOpaque = 0, x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int i = 0; i < n; i++) {
            if ((px[i] >>> 24) > 128) opaque++;
            if (!m[i]) continue;
            masked++;
            int x = i % w, y = i / w;
            if (x < x0) x0 = x;
            if (x > x1) x1 = x;
            if (y < y0) y0 = y;
            if (y > y1) y1 = y;
        }
        if (masked == 0 || x1 < x0 || y1 < y0) return null;
        for (int y = y0; y <= y1; y++) {
            int row = y * w;
            for (int x = x0; x <= x1; x++) {
                if ((px[row + x] >>> 24) > 128) boxOpaque++;
            }
        }
        if (masked < minShare * opaque || masked > boxOpaque) return null;
        int[] lab2 = new int[n];
        Arrays.fill(lab2, -1);
        int[] area = new int[n];
        for (int i = 0; i < n; i++) {
            if (m[i] || lab2[i] >= 0 || !isShade(px[i])) continue;
            int sp = 0, cnt = 0, edgePaint = 0, edgeOther = 0;
            lab2[i] = i;
            stack[sp++] = i;
            while (sp > 0) {
                int k = stack[--sp], x = k % w, y = k / w;
                area[cnt++] = k;
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= h) continue;
                    int row = yy * w;
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;
                        int xx = x + dx;
                        if (xx < 0 || xx >= w) continue;
                        int q = row + xx;
                        if (m[q]) edgePaint++;
                        else if (lab[q] >= 0) continue;
                        else if (lab2[q] < 0 && isShade(px[q])) {
                            lab2[q] = i;
                            stack[sp++] = q;
                        } else if (lab2[q] != i && (px[q] >>> 24) > 128) {
                            edgeOther++;
                        }
                    }
                }
            }
            if (edgePaint > 0 && 2 * edgePaint >= 3 * edgeOther) {
                for (int j = 0; j < cnt; j++) m[area[j]] = true;
            }
        }
        return m;
    }

    /** Recolours masked pixels in place preserving stock shading relative to median lightness. */
    public static int repaint(int[] px, boolean[] mask, int body) {
        int br = (body >>> 16) & 0xFF, bg = (body >>> 8) & 0xFF, bb = body & 0xFF;
        int[] hist = new int[256];
        int cnt = 0;
        for (int i = 0; i < px.length; i++) {
            if (!mask[i]) continue;
            hist[lum(px[i])]++;
            cnt++;
        }
        if (cnt == 0) return 0;
        int med = 0, acc = 0;
        for (int l = 0; l < 256; l++) {
            acc += hist[l];
            if (acc * 2 >= cnt) {
                med = l;
                break;
            }
        }
        int spanLo = Math.max(1, med - MIN_SHADE);
        int spanHi = Math.max(1, 255 - med);
        int changed = 0;
        for (int i = 0; i < px.length; i++) {
            if (!mask[i]) continue;
            int p = px[i], a = p >>> 24;
            if (a == 0) continue;
            int l = lum(p);
            double nr, ng, nb;
            if (l <= med) {
                double t = Math.max(0.0, (double) (l - MIN_SHADE) / spanLo);
                double scale = 0.45 + 0.55 * t;
                nr = br * scale;
                ng = bg * scale;
                nb = bb * scale;
            } else {
                double t = Math.min(1.0, (double) (l - med) / spanHi);
                double lift = 0.45 * t;
                nr = br + (255 - br) * lift;
                ng = bg + (255 - bg) * lift;
                nb = bb + (255 - bb) * lift;
            }
            // Soft blend near MIN_SHADE so panel-gap edges don't step harshly
            int sr = (p >>> 16) & 0xFF, sg = (p >>> 8) & 0xFF, sb = p & 0xFF;
            if (l < MIN_SHADE + 16) {
                double blend = Math.max(0.0, Math.min(1.0, (l - MIN_SHADE) / 16.0));
                nr = sr + (nr - sr) * blend;
                ng = sg + (ng - sg) * blend;
                nb = sb + (nb - sb) * blend;
            }
            int out = (a << 24) | (clamp(nr) << 16) | (clamp(ng) << 8) | clamp(nb);
            if (out != p) {
                px[i] = out;
                changed++;
            }
        }
        return changed;
    }

    private static int clamp(double v) {
        int i = (int) Math.round(v);
        return i < 0 ? 0 : i > 255 ? 255 : i;
    }
}
