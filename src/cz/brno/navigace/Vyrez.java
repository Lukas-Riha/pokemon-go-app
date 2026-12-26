package cz.brno.navigace;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Malá mapka v okénku: ty uprostřed, kolem očíslované zastávky a čára cesty. Nahoře je to, co máš před sebou. Bez ulic, nic se nestahuje. */
class Vyrez extends View {
    /** Zastávka; x na východ a y na sever od tebe v metrech, kus = kolik je to od předchozí. */
    static class Bod { float x, y; Bitmap obr; String kratce, kus; }
    private static final int[] DOSAHY = {25, 35, 50, 70, 90, 120, 170, 230, 300};   // po skocích, ať se měřítko nemění každým krokem
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path cesta = new Path();
    private final RectF r = new RectF();
    private final float d;
    private List<Bod> body = new ArrayList<>();
    private List<float[]> cary = new ArrayList<>();
    private float smer, dosah, meritko;

    Vyrez(Context c) { super(c); d = c.getResources().getDisplayMetrics().density; }

    /** smer: kam míříš, NaN = nevím, pak je nahoře sever */
    void nastav(List<Bod> body, List<float[]> cary, float smer, float dosah) {
        this.body = body; this.cary = cary; this.smer = Float.isNaN(smer) ? 0 : (float) Math.toRadians(smer); this.dosah = dosah;
        invalidate();
    }

    private float vodorovne(float x, float y) { return getWidth() / 2f + (float) (x * Math.cos(smer) - y * Math.sin(smer)) * meritko; }
    private float svisle(float x, float y) { return getHeight() / 2f - (float) (x * Math.sin(smer) + y * Math.cos(smer)) * meritko; }

    @Override protected void onDraw(Canvas g) {
        float w = getWidth(), h = getHeight(), kraj = 13 * d, nej = 0;
        for (Bod b : body) nej = Math.max(nej, (float) Math.hypot(b.x, b.y));
        int metru = DOSAHY[DOSAHY.length - 1];
        for (int x : DOSAHY) if (x >= nej) { metru = x; break; }
        meritko = (Math.min(w, h) / 2 - kraj) / metru;
        r.set(0, 0, w, h); cesta.rewind(); cesta.addRoundRect(r, 10 * d, 10 * d, Path.Direction.CW);
        g.save(); g.clipPath(cesta); g.drawColor(0xFF0E1D26);
        p.setStyle(Paint.Style.FILL); p.setColor(0x1697F0D0); g.drawCircle(w / 2, h / 2, dosah * meritko, p);   // kam už dosáhneš
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d); p.setColor(0x6697F0D0); g.drawCircle(w / 2, h / 2, dosah * meritko, p);
        p.setStrokeWidth(3 * d); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        for (int i = cary.size() - 1; i >= 0; i--) {
            float[] c = cary.get(i); cesta.rewind();
            for (int k = 0; k < c.length; k += 2) { float x = vodorovne(c[k], c[k + 1]), y = svisle(c[k], c[k + 1]); if (k == 0) cesta.moveTo(x, y); else cesta.lineTo(x, y); }
            p.setColor(i == 0 ? 0xFF5AA9FF : 0xFF3A648F); g.drawPath(cesta, p);
        }
        // zastávky na stejném místě by se překryly, proto mají jednu ikonku a společný štítek
        int n = body.size(); float[] xs = new float[n], ys = new float[n]; String[] jm = new String[n];
        for (int i = 0; i < n; i++) {
            Bod b = body.get(i);
            xs[i] = Math.max(kraj, Math.min(w - kraj, vodorovne(b.x, b.y))); ys[i] = Math.max(kraj, Math.min(h - kraj, svisle(b.x, b.y))); jm[i] = "" + (i + 1);
            for (int k = 0; k < i; k++) if (jm[k] != null && Math.hypot(xs[k] - xs[i], ys[k] - ys[i]) < 9 * d) { jm[k] += "+" + jm[i]; jm[i] = null; break; }
        }
        p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); g.drawCircle(w / 2, h / 2, 6 * d, p);
        cesta.rewind(); cesta.moveTo(w / 2, h / 2 - 12 * d); cesta.lineTo(w / 2 + 5 * d, h / 2 - 4 * d); cesta.lineTo(w / 2 - 5 * d, h / 2 - 4 * d); cesta.close(); g.drawPath(cesta, p);
        p.setColor(0xFF2F7DF6); g.drawCircle(w / 2, h / 2, 4.5f * d, p);
        p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(9 * d); p.setTextAlign(Paint.Align.CENTER);
        for (int i = n - 1; i >= 0; i--) {
            if (jm[i] == null) continue;
            float o = (i == 0 ? 12 : 10) * d; Bitmap b = body.get(i).obr;
            p.setColor(i == 0 ? 0xFF97F0D0 : 0xFF0E1D26); g.drawCircle(xs[i], ys[i], o + 1.5f * d, p);
            p.setColor(0xFFFFFFFF); g.drawCircle(xs[i], ys[i], o, p);
            if (b != null) { r.set(xs[i] - o, ys[i] - o, xs[i] + o, ys[i] + o); g.drawBitmap(b, null, r, p); }
            float s = Math.max(6 * d, p.measureText(jm[i]) / 2 + 3 * d), x = Math.min(w - s - d, xs[i] + 8 * d), y = Math.min(h - 7 * d, ys[i] + 8 * d);
            r.set(x - s, y - 6 * d, x + s, y + 6 * d);
            p.setColor(i == 0 ? 0xFF97F0D0 : 0xFFF2F7F5); g.drawRoundRect(r, 6 * d, 6 * d, p);
            p.setColor(0xFF052E2A); g.drawText(jm[i], x, y + 3.2f * d, p);
        }
        g.restore();
    }
}
