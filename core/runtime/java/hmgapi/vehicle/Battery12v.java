package hmgapi.vehicle;

/**
 * battery12v.soc: the 12V battery's state of charge, %, from the first source with a value (1-100), in the order
 * the car's own telematics reads it (0 and -1 are no value): telematics getBatSoc, then body control's
 * getBatSoc_M, then the body bus's getSocStatus. The Creta Electric answers 0 from getBatSoc and -1 from
 * getBatSoc_M every time; getSocStatus has its level (87 when getBatSoc said 0, NEMESIS Battery Watchdog's log,
 * 11 Dec 2026). None with a value: null ("-"), never 0, which reads as a flat battery. A source that fails (its
 * service isn't up, this build has no such getter) is skipped.
 */
final class Battery12v {
    private Battery12v() {}

    interface Source {
        int read() throws Exception;
    }

    static String pick(Source... sources) {
        for (Source s : sources) {
            if (s == null) continue;
            int v;
            try {
                v = s.read();
            } catch (Exception e) {
                continue;
            }
            if (v >= 1 && v <= 100) return String.valueOf(v);
        }
        return null;
    }
}
