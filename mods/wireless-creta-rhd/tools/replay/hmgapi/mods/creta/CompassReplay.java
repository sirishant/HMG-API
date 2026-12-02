package hmgapi.mods.creta;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline replay of the compass dead band (CompassBand) over drive logs. Reads logcat files (or folders
 * of them; one drive per folder) given on the command line and nothing else:
 *
 *   - the compass frames as they went to the cluster: MicomD "send_data: c => m : ff 8f 0d 01 0d 04 ..."
 *     with type 08 (byte 3 = direction / 7.5); any other type there (a route on the cluster) clears the
 *     band. Frames with ff ff error bytes (the old EV build's own 7.5 degree feed, 31 Oct) are left out.
 *   - the car's heading: "gis.extra.HEADING=<deg>" lines (the NAVI_GPS_CHANGED payload the car logs as
 *     GisUtil; only drive1, 31 Oct, has them).
 *
 * Two runs per drive with headings:
 *   logged  the logged frames through the band, headings as logged
 *   model   a stand-in for the car navigation built from the heading stream (its heading LEAD ms ahead
 *           of the broadcast, checked every 0.67 s, a frame on each sector change, no hysteresis), for
 *           more boundary crossings than the logged frames have; a model, not the car
 * Drives with no heading only get the before numbers (the band can't act without a heading: on the car
 * it passes every change through then).
 *
 * Reported: changes, flips (A, B, A within 10 s and 30 s) before and after, held changes, and the lag
 * added to genuine changes (not undone within 30 s): median, p90, max.
 *
 * Usage: compass-replay.sh [--hold DEG] [--turn DEG_S] [--pair MS] [--lead MS] [--cap MS] [--sweep] PATH...
 */
public final class CompassReplay {
    static final Pattern TIME = Pattern.compile("^(\\d\\d)-(\\d\\d) (\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d+)");
    static final Pattern HEADING = Pattern.compile("gis\\.extra\\.HEADING=(\\d+)");
    static final int[] MONTH_DAYS = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    static final long FLIP_MS = 30000, FLIP_SHORT_MS = 10000, NAVI_TICK_MS = 670;

    /** one event: a frame (value in degrees, or -1 for a route frame) or a heading */
    static final class Ev {
        final long t;
        final boolean frame;
        final float v;

        Ev(long t, boolean frame, float v) {
            this.t = t;
            this.frame = frame;
            this.v = v;
        }
    }

    static float hold = CompassBand.HOLD_DEG, turn = CompassBand.TURN_DEG_S;
    static long pair = CompassBand.TURN_PAIR_MS, lead = 1000, cap = CompassBand.HOLD_MAX_MS;
    static boolean verbose;

    public static void main(String[] a) throws Exception {
        List<String> paths = new ArrayList<String>();
        boolean sweep = false;
        for (int i = 0; i < a.length; i++) {
            if ("--hold".equals(a[i])) hold = Float.parseFloat(a[++i]);
            else if ("--turn".equals(a[i])) turn = Float.parseFloat(a[++i]);
            else if ("--pair".equals(a[i])) pair = Long.parseLong(a[++i]);
            else if ("--lead".equals(a[i])) lead = Long.parseLong(a[++i]);
            else if ("--cap".equals(a[i])) cap = Long.parseLong(a[++i]);
            else if ("--sweep".equals(a[i])) sweep = true;
            else if ("-v".equals(a[i])) verbose = true;
            else paths.add(a[i]);
        }
        if (paths.isEmpty()) {
            System.err.println("usage: compass-replay.sh [--hold DEG] [--turn DEG_S] [--pair MS] [--lead MS] [--cap MS] [--sweep] [-v] LOGCAT_OR_DIR...");
            System.exit(2);
        }
        Map<String, List<File>> drives = new TreeMap<String, List<File>>();
        for (String p : paths) collect(new File(p), drives);
        List<List<Ev>> withHeading = new ArrayList<List<Ev>>();
        Stats before = new Stats(), noHeadingBefore = new Stats();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        int nDrives = 0, nHeading = 0, dupes = 0;
        for (Map.Entry<String, List<File>> d : drives.entrySet()) {
            List<Ev> evs = read(d.getValue());
            List<double[]> raw = frames(evs);
            if (raw.isEmpty()) continue;
            String key = raw.size() + "@" + (long) raw.get(0)[0];
            if (!seen.add(key)) {
                dupes++;
                continue;   // the same log twice (copied into two folders)
            }
            nDrives++;
            boolean heads = false;
            for (Ev e : evs) heads |= !e.frame;
            if (heads) {
                nHeading++;
                withHeading.add(evs);
                before.add(raw, null);
            } else {
                noHeadingBefore.add(raw, null);
            }
        }
        System.out.println("drives with compass frames: " + nDrives + (dupes > 0 ? " (" + dupes + " duplicate logs left out)" : "")
                + ", with the car's heading: " + nHeading);
        System.out.println("no heading (before only; the band passes everything through without one): " + noHeadingBefore.line());
        if (withHeading.isEmpty()) return;
        if (sweep) {
            for (float h : new float[] {2f, 3f, 4f, 5f, 6f}) {
                for (float tr : new float[] {0f, 6f, 10f, 15f}) {
                    for (long pr : new long[] {0L, 3000L}) {
                        for (long cp : new long[] {0L, 10000L, 20000L}) {
                            hold = h;
                            turn = tr;
                            pair = pr;
                            cap = cp;
                            Result[] r = runAll(withHeading);
                            System.out.println(String.format("hold %.0f turn %2.0f pair %4d cap %5d | logged: %s | model: %s", h, tr, pr, cp,
                                    r[0].shortLine(), r[1].shortLine()));
                        }
                    }
                }
            }
            return;
        }
        Result[] r = runAll(withHeading);
        System.out.println("band: hold " + hold + " deg (release at " + (CompassBand.HALF + hold) + " from the centre), turn "
                + turn + " deg/s, same-way pair " + pair + " ms, longest hold " + cap + " ms; navigation model lead " + lead + " ms");
        System.out.println("logged frames, before: " + r[0].before.line());
        System.out.println("logged frames, after:  " + r[0].after.line());
        System.out.println("  " + r[0].lagLine());
        System.out.println("model navigation (whole heading stream, as if no route), before: " + r[1].before.line());
        System.out.println("model navigation, after:  " + r[1].after.line());
        System.out.println("  " + r[1].lagLine());
    }

    static Result[] runAll(List<List<Ev>> drives) {
        Result logged = new Result(), model = new Result();
        for (List<Ev> evs : drives) {
            run(evs, logged);
            run(modelNavi(evs), model);
        }
        return new Result[] {logged, model};
    }

    // ---- reading

    static void collect(File f, Map<String, List<File>> drives) {
        if (f.isDirectory()) {
            File[] ls = f.listFiles();
            if (ls == null) return;
            Arrays.sort(ls);
            for (File x : ls) collect(x, drives);
        } else if (f.getName().startsWith("logcat") && f.getName().endsWith(".txt")) {
            String k = f.getAbsoluteFile().getParent();
            List<File> l = drives.get(k);
            if (l == null) drives.put(k, l = new ArrayList<File>());
            l.add(f);
        }
    }

    static long time(Matcher m) {
        int mon = Integer.parseInt(m.group(1)), day = Integer.parseInt(m.group(2));
        long days = day;
        for (int i = 0; i < mon - 1 && i < 12; i++) days += MONTH_DAYS[i];
        String frac = (m.group(6) + "000").substring(0, 3);
        return (((days * 24 + Integer.parseInt(m.group(3))) * 60 + Integer.parseInt(m.group(4))) * 60
                + Integer.parseInt(m.group(5))) * 1000L + Integer.parseInt(frac);
    }

    static List<Ev> read(List<File> files) throws Exception {
        List<Ev> out = new ArrayList<Ev>();
        for (File f : files) {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.ISO_8859_1));
            String line;
            while ((line = r.readLine()) != null) {
                boolean micom = line.contains("c => m : ff 8f 0d 01 0d 04");
                boolean head = !micom && line.contains("gis.extra.HEADING=");
                if (!micom && !head) continue;
                Matcher m = TIME.matcher(line);
                if (!m.find()) continue;
                long t = time(m);
                if (micom) {
                    String[] by = line.substring(line.indexOf("c => m :") + 8).trim().split("\\s+");
                    if (by.length < 15) continue;
                    String[] pl = Arrays.copyOfRange(by, 8, by.length);
                    if (!"08".equals(pl[0])) {
                        out.add(new Ev(t, true, -1f));
                        continue;
                    }
                    if (!"00".equals(pl[5]) || !"00".equals(pl[6])) continue;   // the old EV build's own feed
                    out.add(new Ev(t, true, Integer.parseInt(pl[3], 16) * 7.5f % 360f));
                } else {
                    Matcher h = HEADING.matcher(line);
                    if (h.find()) out.add(new Ev(t, false, Integer.parseInt(h.group(1))));
                }
            }
            r.close();
        }
        Collections.sort(out, (x, y) -> Long.compare(x.t, y.t));
        return out;
    }

    /** the frames as sent: (time, value or -1) */
    static List<double[]> frames(List<Ev> evs) {
        List<double[]> l = new ArrayList<double[]>();
        for (Ev e : evs) if (e.frame) l.add(new double[] {e.t, e.v});
        return l;
    }

    /**
     * A stand-in for the navigation over the whole heading stream, as if no route was on (a route
     * doesn't change how the heading moves): its heading is the broadcast's LEAD ms later value (it runs
     * about 1 s ahead), checked every 0.67 s, a frame on each new sector, no hysteresis.
     */
    static List<Ev> modelNavi(List<Ev> evs) {
        List<Ev> heads = new ArrayList<Ev>(), out = new ArrayList<Ev>();
        for (Ev e : evs) if (!e.frame) heads.add(e);
        out.addAll(heads);
        if (heads.size() >= 2) {
            float last = -1f;
            int k = 0;
            for (long t = heads.get(0).t - lead; t <= heads.get(heads.size() - 1).t - lead; t += NAVI_TICK_MS) {
                while (k + 1 < heads.size() && heads.get(k + 1).t <= t + lead) k++;
                if (heads.get(k + 1 < heads.size() ? k + 1 : k).t - heads.get(k).t > 5000 && t + lead - heads.get(k).t > 5000) {
                    if (last >= 0) out.add(new Ev(t, true, -1f));   // a gap in the headings: nothing known
                    last = -1f;
                    continue;
                }
                float s = CompassBand.sector((int) heads.get(k).v);
                if (s != last) out.add(new Ev(t, true, s));
                last = s;
            }
        }
        Collections.sort(out, (x, y) -> Long.compare(x.t, y.t));
        return out;
    }

    // ---- the run

    static final class Result {
        final Stats before = new Stats(), after = new Stats();
        final List<Long> lags = new ArrayList<Long>();
        int genuine, delayed, neverShown, held;

        String lagLine() {
            List<Long> l = new ArrayList<Long>(lags);
            Collections.sort(l);
            List<Long> d = new ArrayList<Long>();
            for (long x : l) if (x > 0) d.add(x);
            return "genuine changes (not undone within 30 s): " + genuine + ", shown late: " + delayed + " (of them skipped, the next one shown on time: "
                    + neverShown + "); added lag over all genuine: median " + pct(l, .5) + " s, p90 " + pct(l, .9) + " s, max "
                    + pct(l, 1) + " s; over the late ones: median " + pct(d, .5) + " s, p90 " + pct(d, .9) + " s, max " + pct(d, 1) + " s";
        }

        String shortLine() {
            List<Long> l = new ArrayList<Long>(lags);
            Collections.sort(l);
            return String.format("flips30 %d->%d, late %d/%d, lag p50 %s p90 %s max %s", before.flips, after.flips, delayed, genuine,
                    pct(l, .5), pct(l, .9), pct(l, 1));
        }
    }

    static String pct(List<Long> l, double p) {
        if (l.isEmpty()) return "-";
        return String.format("%.2f", l.get((int) Math.round(p * (l.size() - 1))) / 1000.0);
    }

    static final class Stats {
        int changes, flips, flipsShort;

        /** the stream's changes and flips (-1 values clear the history) */
        void add(List<double[]> seq, List<String> examples) {
            List<double[]> hist = new ArrayList<double[]>();
            for (double[] f : seq) {
                if (f[1] < 0) {
                    hist.clear();
                    continue;
                }
                if (!hist.isEmpty() && hist.get(hist.size() - 1)[1] == f[1]) continue;
                if (!hist.isEmpty()) changes++;
                hist.add(f);
                int n = hist.size();
                if (n >= 3 && hist.get(n - 3)[1] == f[1]) {
                    double dt = (double) f[0] - hist.get(n - 3)[0];
                    if (dt < FLIP_MS) flips++;
                    if (dt < FLIP_MS && examples != null) examples.add(clock((long) hist.get(n - 3)[0]) + " " + CompassBand.deg((float) hist.get(n - 3)[1])
                            + " -> " + CompassBand.deg((float) hist.get(n - 2)[1]) + " -> back after " + Math.round(dt / 100) / 10.0 + " s");
                    if (dt < FLIP_SHORT_MS) flipsShort++;
                }
            }
        }

        String line() {
            return changes + " changes, " + flips + " flips within 30 s (" + flipsShort + " within 10 s)";
        }
    }

    /** one drive through the band: what the cluster would get, against what the navigation sent */
    static void run(List<Ev> evs, Result res) {
        final List<double[]> out = new ArrayList<double[]>();
        final long[] now = {0};
        CompassBand band = new CompassBand(new CompassBand.Out() {
            @Override
            public void send(float direction) {
                out.add(new double[] {now[0], direction});
            }

            @Override
            public boolean shows() {
                return true;   // the logged frames say when the cluster showed something else (off)
            }

            @Override
            public void log(String line) {
                if (verbose) System.out.println("  " + line);
            }
        }, hold, turn, pair, cap);
        List<double[]> raw = new ArrayList<double[]>();
        long nextTick = Long.MAX_VALUE;
        for (Ev e : evs) {
            while (band.pending() && nextTick <= e.t) {
                now[0] = nextTick;
                band.tick(nextTick);
                nextTick += 1000;
            }
            now[0] = e.t;
            if (e.frame) {
                raw.add(new double[] {e.t, e.v});
                if (e.v < 0) {
                    band.off();
                    out.add(new double[] {e.t, -1f});
                    continue;
                }
                Object[] args = {8, 0, e.v, 0f, 0, 0, 0, 0, -1};
                boolean wasPending = band.pending();
                band.frame(args, e.t, true);
                if (band.pending() && !wasPending) res.held++;
                out.add(new double[] {e.t, (Float) args[2]});
            } else {
                band.heading((int) e.v, e.t);
            }
            if (band.pending() && nextTick == Long.MAX_VALUE) nextTick = e.t + 1000;
            if (!band.pending()) nextTick = Long.MAX_VALUE;
        }
        res.before.add(raw, null);
        List<String> ex = verbose ? new ArrayList<String>() : null;
        res.after.add(out, ex);
        if (ex != null) for (String x : ex) System.out.println("  flip left: " + x);
        lags(raw, out, res);
    }

    /** for each genuine change in raw: when the output first showed that value while raw still had it */
    static void lags(List<double[]> raw, List<double[]> out, Result res) {
        List<double[]> ch = dedupe(raw), shown = dedupe(out);
        for (int i = 1; i < ch.size(); i++) {
            double[] c = ch.get(i);
            if (c[1] < 0 || ch.get(i - 1)[1] < 0) continue;   // after a route: nothing to compare with
            long end = i + 1 < ch.size() ? (long) ch.get(i + 1)[0] : Long.MAX_VALUE;
            boolean undone = i + 1 < ch.size() && ch.get(i + 1)[1] == ch.get(i - 1)[1] && ch.get(i + 1)[0] - c[0] < FLIP_MS;
            if (undone) continue;
            res.genuine++;
            long at = -1;
            for (double[] s : shown) {
                if (s[0] <= c[0]) continue;
                if (s[0] >= end) break;
                if (s[1] == c[1] && at < 0) at = (long) s[0];
            }
            // shown at once if the output at c's time already had it (same event, the frame passed)
            double atC = valueAt(out, (long) c[0]);
            if (atC == c[1]) at = (long) c[0];
            if (at < 0) {
                // overtaken: the next change passed while this one was held; behind until the cluster caught up
                res.neverShown++;
                double next = i + 1 < ch.size() ? ch.get(i + 1)[1] : -1;
                for (double[] s : shown) {
                    if (s[0] >= end && s[1] == next) {
                        at = (long) s[0];
                        break;
                    }
                }
                if (at < 0 || next < 0) continue;
            }
            long lag = at - (long) c[0];
            if (lag > 0) res.delayed++;
            if (verbose && lag > 0) System.out.println("  late by " + lag + " ms: " + CompassBand.deg((float) c[1]) + " at " + clock((long) c[0]));
            res.lags.add(lag);
        }
    }

    static String clock(long t) {
        long s = t / 1000 % 86400;
        return String.format("%02d:%02d:%02d.%03d", s / 3600, s / 60 % 60, s % 60, t % 1000);
    }

    static double valueAt(List<double[]> seq, long t) {
        double v = -1;
        for (double[] s : seq) {
            if (s[0] > t) break;
            v = s[1];
        }
        return v;
    }

    static List<double[]> dedupe(List<double[]> seq) {
        List<double[]> l = new ArrayList<double[]>();
        for (double[] f : seq) if (l.isEmpty() || l.get(l.size() - 1)[1] != f[1]) l.add(f);
        return l;
    }

    private CompassReplay() {}
}
