package hmgapi.app;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * engine map's one line (CarMap.describe: "hook map: verified for Kia EV6 (usa 260507), hooks on,
 * 3 point(s) mapped on this car (reads and observe hooks), 2 point(s) not mapped (…) (reason)") as
 * facts for Settings, Hook map: the map's state in words, hooks on or off, the points mapped on this
 * car and those not mapped, and why. Plain Java, so core/app/plan-test.sh runs it off-car.
 */
final class MapLine {
    String status = "", car, reason;
    boolean hooksOn;
    int local = -1, missing = -1;

    static MapLine parse(String line) {
        MapLine m = new MapLine();
        String s = line == null ? "" : line.trim().replaceFirst("^hook map: ", "");
        Matcher st = Pattern.compile("^([a-z-]+)").matcher(s);
        if (st.find()) m.status = st.group(1);
        Matcher car = Pattern.compile("^[a-z-]+ for (.+?\\))(?=, hooks )").matcher(s);
        if (car.find()) m.car = car.group(1);
        m.hooksOn = s.contains(", hooks on");
        Matcher lo = Pattern.compile(", (\\d+) point\\(s\\) mapped on this car").matcher(s);
        if (lo.find()) m.local = Integer.parseInt(lo.group(1));
        Matcher mi = Pattern.compile(", (\\d+) point\\(s\\) not mapped").matcher(s);
        if (mi.find()) m.missing = Integer.parseInt(mi.group(1));
        // the reason: the last bracket, when it isn't one of the counts' own words
        Matcher re = Pattern.compile("\\(([^()]*(?:\\([^()]*\\)[^()]*)*)\\)$").matcher(s);
        if (re.find() && !re.group(1).startsWith("reads and observe") && !re.group(1).startsWith("their features")
                && (m.car == null || !s.endsWith(m.car))) m.reason = re.group(1);
        return m;
    }

    /** the map's state for people */
    String state() {
        if ("verified".equals(status)) return "Checked on a car";
        if ("probed".equals(status)) return "Mapped on this car, checked here";
        if ("mapped".equals(status)) return "Mapped from stock files, not yet checked on a car";
        if ("mismatch".equals(status)) return "Doesn't fit this car's software";
        if ("none".equals(status)) return "No map for this car yet";
        return status.isEmpty() ? "Unknown" : status;
    }

    /** the facts, as "name: value" pairs in order */
    List<String[]> facts() {
        List<String[]> out = new ArrayList<String[]>();
        out.add(new String[] { "Hook map", state() });
        out.add(new String[] { "HMG-API's hooks", hooksOn ? "On" : "Off" });
        if (local >= 0) out.add(new String[] { "Points mapped on this car", local + (local == 1 ? " point" : " points") });
        if (missing >= 0) out.add(new String[] { "Points not mapped", missing + (missing == 1 ? " point (its features and mods are off)" : " points (their features and mods are off)") });
        if (reason != null) out.add(new String[] { "Why", reason });
        return out;
    }

    /** test: one engine map line per argument */
    public static void main(String[] a) {
        for (String l : a) for (String[] f : parse(l).facts()) System.out.println(f[0] + ": " + f[1]);
    }
}
