package hmgapi.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The narrow icon rail on the left: HMG-API's mark at the top (the logo's H, its centre cell
 * the status light), then one icon per screen. Drawn in code (no image files): the icons
 * are the 24-unit line icons from the design.
 */
final class Rail extends LinearLayout {
    /** the status light: all good, changes to apply / restart, a problem, safe mode, an install running */
    static final int OK = 0, APPLY = 1, PROBLEM = 2, SAFE = 3, UPDATING = 4;
    static final int ICON_MODS = 0, ICON_GET = 1, ICON_SETTINGS = 2, ICON_REPORT = 3, ICON_LOGS = 4;

    interface Pick {
        void pick(int n);
    }

    private final Mark mark;
    private final FrameLayout[] items;
    private final Glyph[] glyphs;
    private final TextView[] badges;

    Rail(Context c, String[] labels, int[] icons, final Pick pick) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable back = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { Color.rgb(17, 26, 20), Color.rgb(11, 17, 13) });
        setBackground(back);
        setPadding(0, Ui.dp(c, 22), 0, Ui.dp(c, 18));
        mark = new Mark(c);
        LayoutParams ml = new LayoutParams(Ui.dp(c, 60), Ui.dp(c, 60));
        ml.bottomMargin = Ui.dp(c, 26);
        addView(mark, ml);
        items = new FrameLayout[labels.length];
        glyphs = new Glyph[labels.length];
        badges = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int n = i;
            FrameLayout f = new FrameLayout(c);
            f.setContentDescription(labels[i]);
            glyphs[i] = new Glyph(c, icons[i]);
            FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(Ui.dp(c, 34), Ui.dp(c, 34), Gravity.CENTER);
            f.addView(glyphs[i], gl);
            TextView b = new TextView(c);
            Ui.size(b, 16);
            b.setTypeface(Ui.bold());
            b.setTextColor(Color.rgb(6, 22, 10));
            b.setGravity(Gravity.CENTER);
            b.setBackground(Ui.box(c, Ui.ACCENT, 0, 13));
            b.setMinWidth(Ui.dp(c, 26));
            b.setPadding(Ui.dp(c, 6), 0, Ui.dp(c, 6), 0);
            b.setVisibility(GONE);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, Ui.dp(c, 26),
                    Gravity.TOP | Gravity.RIGHT);
            bl.setMargins(0, Ui.dp(c, 4), Ui.dp(c, 4), 0);
            f.addView(b, bl);
            badges[i] = b;
            f.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick.pick(n);
                }
            });
            LayoutParams lp = new LayoutParams(Ui.dp(c, 76), Ui.dp(c, 76));
            lp.bottomMargin = Ui.dp(c, 14);
            addView(f, lp);
            items[i] = f;
        }
        View fill = new View(c);
        addView(fill, new LayoutParams(1, 0, 1));
        TextView name = new TextView(c);
        name.setText("HMG-API");
        Ui.size(name, 16);
        name.setTextColor(Color.rgb(141, 153, 143));
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        addView(name, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    void select(int n) {
        Context c = getContext();
        for (int i = 0; i < items.length; i++) {
            boolean on = i == n;
            items[i].setBackground(on ? Ui.box(c, Color.rgb(21, 48, 28), Color.rgb(42, 103, 50), 18) : null);
            glyphs[i].color(on ? Color.rgb(111, 214, 122) : Color.rgb(195, 204, 198));
        }
    }

    /** a number on an item (updates waiting), or none for 0 */
    void badge(int n, int count) {
        badges[n].setText(String.valueOf(count));
        badges[n].setVisibility(count > 0 ? VISIBLE : GONE);
    }

    void status(int s) {
        mark.status(s);
    }

    /** the H: six cells in two columns, the centre cell round, coloured by status */
    static final class Mark extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int status = OK;
        private int step;
        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                step++;
                invalidate();
                if (status == UPDATING) postDelayed(this, 350);   // the one chain: onDraw never posts
            }
        };

        Mark(Context c) {
            super(c);
        }

        void status(int s) {
            if (s == status) return;   // polled every 500 ms by the progress screen: no redraw, no second chain
            status = s;
            removeCallbacks(tick);
            // only once attached: before that, Android 4.4 keeps a post in a queue that removeCallbacks
            // on the attached view no longer reaches, and onAttachedToWindow starts the chain anyway
            if (s == UPDATING && getWindowToken() != null) postDelayed(tick, 350);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float k = Math.min(getWidth(), getHeight()) / 512f;
            float ox = (getWidth() - 512 * k) / 2, oy = (getHeight() - 512 * k) / 2;
            int cellOn = status == SAFE ? Color.rgb(111, 122, 116) : Color.rgb(242, 251, 244);
            // updating: three of the six cells lit, going round
            int[][] cells = { { 0, 0 }, { 0, 1 }, { 0, 2 }, { 2, 2 }, { 2, 1 }, { 2, 0 } };
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < cells.length; i++) {
                boolean lit = status != UPDATING || ((i - step % 6 + 6) % 6) < 3;
                p.setColor(lit ? cellOn : Color.rgb(43, 58, 49));
                cv.drawRoundRect(cell(ox, oy, k, cells[i][0], cells[i][1], 0), 24 * k, 24 * k, p);
            }
            int light = status == APPLY ? Color.rgb(230, 196, 90) : status == PROBLEM ? Color.rgb(232, 96, 79) : Color.rgb(95, 211, 106);
            if (status == SAFE) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(12 * k);
                p.setColor(cellOn);
                cv.drawOval(cell(ox, oy, k, 1, 1, 6 + 6), p);
            } else {
                p.setColor(light);
                cv.drawOval(cell(ox, oy, k, 1, 1, 0), p);
            }
        }

        private static RectF cell(float ox, float oy, float k, int col, int row, float inset) {
            float x = 100 + col * 110 + inset, y = 100 + row * 110 + inset, s = 92 - 2 * inset;
            return new RectF(ox + x * k, oy + y * k, ox + (x + s) * k, oy + (y + s) * k);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            removeCallbacks(tick);
            if (status == UPDATING) postDelayed(tick, 350);
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            super.onDetachedFromWindow();
        }
    }

    /** a line icon on a 24-unit grid */
    static final class Glyph extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int kind;

        Glyph(Context c, int kind) {
            super(c);
            this.kind = kind;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Color.rgb(195, 204, 198));
        }

        void color(int c) {
            p.setColor(c);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float k = Math.min(getWidth(), getHeight()) / 24f;
            cv.save();
            cv.scale(k, k);
            p.setStrokeWidth(1.8f);
            Path a = new Path();
            switch (kind) {
                case ICON_MODS:
                    for (int[] o : new int[][] { { 3, 3 }, { 14, 3 }, { 3, 14 }, { 14, 14 } }) {
                        cv.drawRoundRect(new RectF(o[0], o[1], o[0] + 7, o[1] + 7), 1.5f, 1.5f, p);
                    }
                    break;
                case ICON_GET:
                    a.moveTo(12, 3); a.lineTo(12, 15);
                    a.moveTo(7, 10); a.lineTo(12, 15); a.lineTo(17, 10);
                    a.moveTo(4, 19); a.lineTo(20, 19);
                    break;
                case ICON_SETTINGS:
                    cv.drawCircle(12, 12, 3, p);
                    a.moveTo(12, 2); a.lineTo(12, 5); a.moveTo(12, 19); a.lineTo(12, 22);
                    a.moveTo(2, 12); a.lineTo(5, 12); a.moveTo(19, 12); a.lineTo(22, 12);
                    a.moveTo(4.9f, 4.9f); a.lineTo(7, 7); a.moveTo(17, 17); a.lineTo(19.1f, 19.1f);
                    a.moveTo(4.9f, 19.1f); a.lineTo(7, 17); a.moveTo(17, 7); a.lineTo(19.1f, 4.9f);
                    break;
                case ICON_REPORT:
                    a.moveTo(9, 3); a.lineTo(15, 3); a.lineTo(16, 6); a.lineTo(19, 6);
                    a.quadTo(20, 6, 20, 7); a.lineTo(20, 20); a.quadTo(20, 21, 19, 21);
                    a.lineTo(5, 21); a.quadTo(4, 21, 4, 20); a.lineTo(4, 7); a.quadTo(4, 6, 5, 6);
                    a.lineTo(8, 6); a.close();
                    a.moveTo(9, 13); a.lineTo(11, 15); a.lineTo(15, 11);
                    break;
                default:   // logs: a trace
                    a.moveTo(3, 12); a.lineTo(7, 12); a.lineTo(10, 4); a.lineTo(14, 20); a.lineTo(17, 12); a.lineTo(21, 12);
                    break;
            }
            cv.drawPath(a, p);
            cv.restore();
        }
    }
}
