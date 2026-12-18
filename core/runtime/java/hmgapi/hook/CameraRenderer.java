package hmgapi.hook;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import hmgapi.artwork.ButtonIcon;
import java.nio.ByteBuffer;
import java.security.MessageDigest;

/**
 * One first-party, UI-thread binding. The host owns the draw pass and all signals.
 * False always means continue the original draw. No changes to views, input or video.
 */
final class CameraRenderer implements Runnable {
    static final class Tile {
        private final String key;
        private final Bitmap[] images = new Bitmap[3];
        private Tile(String key, byte[] raw) {
            this.key = key;
            ByteBuffer bytes = ByteBuffer.wrap(raw);
            int[] pixels = new int[10000];
            for (int state=0; state<3; state++) {
                for (int i=0; i<pixels.length; i++) pixels[i]=bytes.getInt();
                images[state]=Bitmap.createBitmap(pixels,100,100,Bitmap.Config.ARGB_8888);
                images[state].setDensity(Bitmap.DENSITY_NONE);
            }
        }

        // Worker only. No decoding foreign files, resource lookups or hashing during draw.
        static Tile prepare(String key, byte[] payload) {
            String expected=CameraPins.digest(key);
            if (expected==null || payload==null || payload.length!=120000) return null;
            try {
                byte[] raw=payload.clone();
                byte[] hash=MessageDigest.getInstance("SHA-256").digest(raw);
                for (int i=0; i<hash.length; i++)
                    if ((hash[i]&255)!=Integer.parseInt(expected.substring(2*i,2*i+2),16)) return null;
                return new Tile(key,raw);
            } catch (Exception failure) { return null; }
            catch (OutOfMemoryError pressure) { return null; }
        }
    }

    private final CameraGate gate=new CameraGate();
    private final LinearLayout button;
    private final ImageView icon;
    private final String digest, owner;
    private final int layout;
    private Tile tile;
    private Drawable original;
    private long generation, expires;
    private int mode, selector;

    CameraRenderer(LinearLayout button, ImageView icon, String digest, String owner, int layout) {
        this.button=button;
        this.icon=icon;
        this.digest=digest;
        this.owner=owner;
        this.layout=layout;
    }

    private void redraw() {
        if (icon.getParent() instanceof View) ((View)icon.getParent()).invalidate();
        button.invalidate();
    }

    long begin(int mode, int selector) {
        lost();
        this.mode=mode;
        this.selector=selector;
        original=icon.getDrawable();
        return generation=gate.begin(mode);
    }

    void handover(long token) {
        if (token==generation && tile!=null) { lost(); return; }
        gate.handover(token);
    }
    void presented(long token) { gate.presented(token); }
    void warnings(long token, boolean clear) {
        gate.warnings(token,clear);
        if (!clear && token==generation) lost();
    }

    // Also called on EarlyCam, loss of surface or ownership, suspend, fault and detach.
    void lost() {
        gate.invalidate();
        button.removeCallbacks(this);
        tile=null;
        original=null;
        expires=0;
        redraw();
    }

    private String key() {
        return ButtonIcon.resolve(digest,owner,layout,button.getId(),icon.getId(),selector,
                button.getWidth(),button.getHeight(),icon.getWidth(),icon.getHeight(),mode);
    }

    boolean grant(long token, Tile image, long until) {
        long now=SystemClock.elapsedRealtime();
        if (token!=generation || !gate.allows(token,mode)) return false;
        if (tile!=null && now>=expires) { lost(); return false; }
        if (original==null
                || original!=icon.getDrawable() || image==null || !image.key.equals(key())
                || until<=now || !button.isAttachedToWindow()) { lost(); return false; }
        expires=Math.min(until,now+1000);
        button.removeCallbacks(this);
        if (!button.postDelayed(this,expires-now)) { lost(); return false; }
        tile=image;
        redraw();
        return true;
    }

    @Override public void run() {
        if (tile==null) return;
        long left=expires-SystemClock.elapsedRealtime();
        if (left<=0 || !button.postDelayed(this,left)) lost();
    }

    boolean drawChild(ViewGroup parent, View child, Canvas canvas) {
        if (tile==null || child!=icon) return false;
        boolean nested=ButtonIcon.nested(button.getId());
        if (parent==null || parent!=icon.getParent() || (nested ?
                !(parent instanceof FrameLayout) || parent.getParent()!=button
                || parent.getWidth()!=123 || parent.getHeight()!=129 || parent.getLeft()!=0 || parent.getTop()!=0
                : parent!=button)
                || !gate.allows(generation,mode) || SystemClock.elapsedRealtime()>=expires
                || original!=icon.getDrawable() || !tile.key.equals(key()) || !icon.isShown()
                || !icon.isAttachedToWindow() || icon.getLeft()!=27 || icon.getTop()!=21
                || icon.getAlpha()!=1f || !icon.getMatrix().isIdentity()
                || parent.getScrollX()!=0 || parent.getScrollY()!=0) {
            lost();
            return false;
        }
        if (!icon.isEnabled() || !button.isEnabled()) return false;
        int state=button.isPressed() || icon.isPressed() ? 2 :
                button.isSelected() || icon.isSelected() ? 1 : 0;
        int saved=canvas.save();
        try {
            if (!canvas.clipRect(11,14,111,114)) return false;
            canvas.drawBitmap(tile.images[state],11,14,null);
            return true;
        } catch (RuntimeException failure) {
            lost();
            return false;
        } finally {
            canvas.restoreToCount(saved);
        }
    }
}
