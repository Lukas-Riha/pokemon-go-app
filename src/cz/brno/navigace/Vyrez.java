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

/** Malá mapka v okénku: ty, kolem očíslované zastávky a čára cesty; přiblíží se tak, aby blízké byly co nejdál od sebe. Nahoře je to, co máš před sebou. */
class Vyrez extends View {
    /** Zastávka; x na východ a y na sever od tebe v metrech, kus = kolik je to od předchozí, cislo = kolikátá je na trase, mimo = je blízko, ale na řadu přijde až mnohem později. */
    static class Bod { float x, y; Bitmap obr; String kratce, kus; int cislo; boolean mimo; }
    static final int CERVENA = 0xFFE5484D;
    private static final float BLIZKO = 125, DALEKO = 300;   // podle vzdálenějších se mapka neoddaluje, zůstanou u kraje
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path cesta = new Path();
    private final RectF r = new RectF();
    private final float d;
    private List<Bod> body = new ArrayList<>();
    private List<float[]> cary = new ArrayList<>();
    private float smer, dosah, meritko, stredX, stredY, priblizeni = 1;
    private float[] ulice;                    // x1, y1, x2, y2 … v metrech
    private float uliceX, uliceY;            // kde od tebe leží jejich počátek
    private float[] videt = new float[1024]; // úsečky, které se do mapky opravdu trefí

    Vyrez(Context c) { super(c); d = c.getResources().getDisplayMetrics().density; }

    /** smer: kam míříš, NaN = nevím, pak je nahoře sever */
    void nastav(List<Bod> body, List<float[]> cary, float smer, float dosah, float[] ulice, float uliceX, float uliceY) {
        this.ulice = ulice; this.uliceX = uliceX; this.uliceY = uliceY; this.body = body; this.cary = cary; this.smer = Float.isNaN(smer) ? 0 : (float) Math.toRadians(smer); this.dosah = dosah;
        invalidate();
    }

    /** Tlačítka + a −; bez nich se mapka přibližuje sama. */
    void pribliz(boolean ano) { priblizeni = Math.max(.35f, Math.min(4, ano ? priblizeni * 1.4f : priblizeni / 1.4f)); if (Math.abs(priblizeni - 1) < .05f) priblizeni = 1; invalidate(); }

    private float vpravo(float x, float y) { return (float) (x * Math.cos(smer) - y * Math.sin(smer)); }
    private float vpred(float x, float y) { return (float) (x * Math.sin(smer) + y * Math.cos(smer)); }
    private float vodorovne(float x, float y) { return getWidth() / 2f + (vpravo(x, y) - stredX) * meritko; }
    private float svisle(float x, float y) { return getHeight() / 2f - (vpred(x, y) - stredY) * meritko; }

    /** Do mapky se vejdeš ty a blízké zastávky; měřítko se mění po skocích, ať neposkakuje každým krokem. */
    private void umisti(float w, float h, float kraj) {
        int blizkych = 0; for (Bod b : body) if (Math.hypot(b.x, b.y) <= BLIZKO) blizkych++;
        float mez = blizkych > 1 ? BLIZKO : DALEKO, x0 = 0, x1 = 0, y0 = 0, y1 = 0;
        for (Bod b : body) {
            if (Math.hypot(b.x, b.y) > mez) continue;
            float x = vpravo(b.x, b.y), y = vpred(b.x, b.y);
            x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
        }
        stredX = (x0 + x1) / 2; stredY = (y0 + y1) / 2;
        float vejde = Math.min((w - 2 * kraj) / Math.max(1, x1 - x0), (h - 2 * kraj) / Math.max(1, y1 - y0));
        meritko = 1.8f * d;
        while (meritko > vejde) meritko /= 1.2f;
        meritko *= priblizeni;
        if (priblizeni > 1) stredX = stredY = 0;     // přiblížené se drží u tebe
    }

    /** Síť sahá daleko za okraj mapky a kreslit ji celou stojí baterku. */
    private int vyberUlice(float okruh) {
        // střed mapky v souřadnicích ulic: otočení zpátky a posun o jejich počátek
        float sx = (float) (stredX * Math.cos(smer) + stredY * Math.sin(smer)) - uliceX, sy = (float) (stredY * Math.cos(smer) - stredX * Math.sin(smer)) - uliceY; int k = 0;
        for (int i = 0; i + 3 < ulice.length; i += 4) {
            float a = ulice[i] - sx, b = ulice[i + 1] - sy, c = ulice[i + 2] - sx, e = ulice[i + 3] - sy;
            if (Math.min(a, c) > okruh || Math.max(a, c) < -okruh || Math.min(b, e) > okruh || Math.max(b, e) < -okruh) continue;
            if (k + 4 > videt.length) videt = java.util.Arrays.copyOf(videt, k * 2);
            System.arraycopy(ulice, i, videt, k, 4); k += 4;
        }
        return k;
    }

    @Override protected void onDraw(Canvas g) {
        float w = getWidth(), h = getHeight(), kraj = 14 * d;
        umisti(w, h, kraj);
        float jaX = vodorovne(0, 0), jaY = svisle(0, 0);
        r.set(0, 0, w, h); cesta.rewind(); cesta.addRoundRect(r, 10 * d, 10 * d, Path.Direction.CW);
        g.save(); g.clipPath(cesta); g.drawColor(0xFF0E1D26);
        if (ulice != null) {
            g.save(); g.translate(w / 2 - stredX * meritko, h / 2 + stredY * meritko); g.scale(meritko, -meritko); g.rotate((float) Math.toDegrees(smer)); g.translate(uliceX, uliceY);
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(1.6f * d / meritko); p.setColor(0xFF34505E);
            int kolik = vyberUlice((float) Math.hypot(w, h) / 2 / meritko);   // zvlášť: výběr smí pole vyměnit za větší
            g.drawLines(videt, 0, kolik, p); g.restore();
        }
        p.setStyle(Paint.Style.FILL); p.setColor(0x1697F0D0); g.drawCircle(jaX, jaY, dosah * meritko, p);   // kam už dosáhneš
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d); p.setColor(0x6697F0D0); g.drawCircle(jaX, jaY, dosah * meritko, p);
        p.setStrokeWidth(3 * d); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        for (int i = cary.size() - 1; i >= 0; i--) {
            float[] c = cary.get(i); cesta.rewind();
            for (int k = 0; k < c.length; k += 2) { float x = vodorovne(c[k], c[k + 1]), y = svisle(c[k], c[k + 1]); if (k == 0) cesta.moveTo(x, y); else cesta.lineTo(x, y); }
            p.setColor(i == 0 ? 0xFF5AA9FF : 0xFF3F74AB); g.drawPath(cesta, p);
        }
        // zastávky na stejném místě by se překryly, proto mají jednu ikonku a společný štítek
        int n = body.size(); float[] xs = new float[n], ys = new float[n]; String[] jm = new String[n];
        for (int i = 0; i < n; i++) {
            Bod b = body.get(i);
            xs[i] = Math.max(kraj, Math.min(w - kraj, vodorovne(b.x, b.y))); ys[i] = Math.max(kraj, Math.min(h - kraj, svisle(b.x, b.y))); jm[i] = "" + b.cislo;
            for (int k = 0; k < i; k++) if (jm[k] != null && body.get(k).mimo == b.mimo && Math.hypot(xs[k] - xs[i], ys[k] - ys[i]) < 9 * d) { jm[k] += "+" + jm[i]; jm[i] = null; break; }
        }
        // zbylé překryvy, i se mnou, se jen kousek odsunou od sebe
        for (int kolo = 0; kolo < 8; kolo++) for (int i = 0; i < n; i++) {
            if (jm[i] == null) continue;
            for (int k = -1; k < i; k++) {
                if (k >= 0 && jm[k] == null) continue;
                float dx = xs[i] - (k < 0 ? jaX : xs[k]), dy = ys[i] - (k < 0 ? jaY : ys[k]), l = (float) Math.hypot(dx, dy), chce = (k < 0 ? 17 : 20) * d;
                if (l >= chce) continue;
                if (l < 1) { dx = 0; dy = -1; l = 1; }
                float o = (chce - l) / l * (k < 0 ? 1 : .5f);
                xs[i] = Math.max(kraj, Math.min(w - kraj, xs[i] + dx * o)); ys[i] = Math.max(kraj, Math.min(h - kraj, ys[i] + dy * o));
                if (k >= 0) { xs[k] = Math.max(kraj, Math.min(w - kraj, xs[k] - dx * o)); ys[k] = Math.max(kraj, Math.min(h - kraj, ys[k] - dy * o)); }
            }
        }
        p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); g.drawCircle(jaX, jaY, 6 * d, p);
        cesta.rewind(); cesta.moveTo(jaX, jaY - 12 * d); cesta.lineTo(jaX + 5 * d, jaY - 4 * d); cesta.lineTo(jaX - 5 * d, jaY - 4 * d); cesta.close(); g.drawPath(cesta, p);
        p.setColor(0xFF2F7DF6); g.drawCircle(jaX, jaY, 4.5f * d, p);
        p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(9 * d); p.setTextAlign(Paint.Align.CENTER);
        for (int i = n - 1; i >= 0; i--) {
            if (jm[i] == null) continue;
            float o = (i == 0 ? 12 : 10) * d; Bitmap b = body.get(i).obr; boolean mimo = body.get(i).mimo;
            p.setColor(i == 0 ? 0xFF97F0D0 : mimo ? CERVENA : 0xFF0E1D26); g.drawCircle(xs[i], ys[i], o + (mimo ? 2.5f : 1.5f) * d, p);
            p.setColor(0xFFFFFFFF); g.drawCircle(xs[i], ys[i], o, p);
            if (b != null) { r.set(xs[i] - o, ys[i] - o, xs[i] + o, ys[i] + o); g.drawBitmap(b, null, r, p); }
            float s = Math.max(6 * d, p.measureText(jm[i]) / 2 + 3 * d), x = Math.min(w - s - d, xs[i] + 8 * d), y = Math.min(h - 7 * d, ys[i] + 8 * d);
            r.set(x - s, y - 6 * d, x + s, y + 6 * d);
            p.setColor(i == 0 ? 0xFF97F0D0 : mimo ? CERVENA : 0xFFF2F7F5); g.drawRoundRect(r, 6 * d, 6 * d, p);
            p.setColor(mimo ? 0xFFFFFFFF : 0xFF052E2A); g.drawText(jm[i], x, y + 3.2f * d, p);
        }
        g.restore();
    }
}
