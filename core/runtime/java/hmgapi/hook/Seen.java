package hmgapi.hook;

import java.io.File;

/**
 * One small file's answer, read again only when the file may have changed (HmgApi.attention:
 * the launcher asks at every draw of HMG-API's tile). Each file keeps its own size and
 * modification time. Those times can be whole seconds, so a same-length rewrite within the
 * second of a read would look unchanged: a file modified less than 2 s before it was read is
 * read again next time (as git treats racy entries); only an older one is trusted as read.
 * Plain Java, so the off-car tests can drive it (hooks-test.sh, SeenTest).
 */
abstract class Seen {
    static final long RACY_MS = 2000;

    final File f;
    private long mtime = Long.MIN_VALUE, size = -1, readAt;
    private boolean was;

    Seen(String path) {
        f = new File(path);
    }

    /** the file's answer; a file that isn't there or can't be read: false */
    abstract boolean read(File f) throws Exception;

    long now() {
        return System.currentTimeMillis();
    }

    boolean value() {
        long m = f.lastModified(), n = f.length();
        if (m == mtime && n == size && readAt - m >= RACY_MS) return was;
        mtime = m;
        size = n;
        readAt = now();
        try {
            was = read(f);
        } catch (Exception e) {
            was = false;   // none yet, or being written: nothing waits
        }
        return was;
    }
}
