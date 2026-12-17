package hmgapi.hook;

import java.io.File;
import java.io.FileOutputStream;

/** Seen: re-read on a change of size or time, and while a same-length rewrite can't be told apart */
public class SeenTest {
    static int failed;
    static int reads;
    static long clock;

    static void check(String what, Object want, Object got) {
        if (want.equals(got)) {
            System.out.println("ok    " + what);
        } else {
            System.out.println("FAIL  " + what + ": wanted " + want + ", got " + got);
            failed++;
        }
    }

    static void write(File f, String s, long mtime) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        o.write(s.getBytes("UTF-8"));
        o.close();
        f.setLastModified(mtime);
    }

    public static void main(String[] a) throws Exception {
        File f = new File(a[0], "updates.json");
        Seen s = new Seen(f.getPath()) {
            @Override
            boolean read(File file) throws Exception {
                reads++;
                java.util.Scanner sc = new java.util.Scanner(file, "UTF-8").useDelimiter("\\A");
                String t = sc.hasNext() ? sc.next() : "";
                sc.close();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"count\": *(\\d+)").matcher(t);
                return m.find() && Integer.parseInt(m.group(1)) > 0;
            }

            @Override
            long now() {
                return clock;
            }
        };
        long t0 = 1_700_000_000_000L;   // whole seconds, as a coarse file system keeps them
        check("no file: nothing waits", false, s.value());
        write(f, "{\"count\": 3}", t0);
        clock = t0 + 500;   // read in the same second it was written
        check("updates found", true, s.value());
        // the review's case: rewritten to 0 in that second, same length, same whole-second time
        write(f, "{\"count\": 0}", t0);
        check("a same-length rewrite in the second of the read is seen", false, s.value());
        int before = reads;
        clock = t0 + 5000;
        s.value();
        int after = reads;
        check("read again while it was fresh when read", before + 1, after);
        clock = t0 + 9000;
        s.value();
        s.value();
        check("then kept: no read while nothing changed", after, reads);
        write(f, "{\"count\": 12}", t0 + 10000);
        clock = t0 + 20000;
        check("a new time or size: read again", true, s.value());
        check("... and the answer kept", true, s.value());
        if (failed > 0) System.exit(1);
    }
}
