package cz.brno.navigace;

import android.hardware.SensorManager;
import android.location.Location;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;

/**
 * Kam člověk míří. Za chůze platí, kudy jde (okamžitý směr z GPS a posledních 12 m), a k tomu se přičte, o kolik od té doby telefon otočil:
 * kompas ve městě lže i o desítky stupňů, ale otočení pozná dobře. Vestoje platí kompas srovnaný podle poslední chůze. Když telefon přestane
 * kompas posílat, nepoužije se vůbec. Ověřeno v brno-trasa/smer/simulace.mjs (varianta „spojený“).
 */
class Smer {
    static volatile float oprava = 5;        // 5° = o tolik se v Brně liší magnetický sever; mapa sem posílá, co už naměřila
    private static final int PRAH = 10;      // o kolik se musí směr změnit, aby se okénko překreslilo
    private static class Krok { Location kde; double x, y; int n; }
    private final List<Krok> kroky = new ArrayList<>();
    private float kompas = Float.NaN, chuze = Float.NaN, priChuzi = Float.NaN;   // priChuzi: co kompas ukazoval, když se směr chůze měřil
    private double x, y, gx, gy;             // co kompas ukazoval od posledního kroku a od posledního hlášení polohy
    private int n, gn;
    private boolean srovnano;
    private float smer = Float.NaN, hladky = Float.NaN;   // co se ukazuje; vyhlazený kompas
    private long casHladky, casChuze, casKompasu, casGps;
    private boolean podleChuze;

    float ted() { return smer; }
    /** Posílá telefon kompas? */
    boolean kompasZije() { return casKompasu > 0 && SystemClock.elapsedRealtime() - casKompasu < 2000; }

    private static float rozdil(double a, double b) { return (float) (((a - b + 540) % 360 + 360) % 360 - 180); }

    /** Vrací, jestli se ukazovaný směr změnil. */
    private boolean uklidni() {
        long ted = SystemClock.elapsedRealtime();
        boolean zije = kompasZije();
        if (!zije) hladky = Float.NaN;
        else { hladky = Float.isNaN(hladky) ? kompas : hladky + rozdil(kompas, hladky) * (float) (1 - Math.exp(-(ted - casHladky) / 500.0)); casHladky = ted; }
        float otoceni = zije && !Float.isNaN(priChuzi) ? Math.abs(rozdil(hladky, priChuzi)) : 0;
        podleChuze = !Float.isNaN(chuze) && (!zije || ted - casChuze < 6000 && otoceni < (podleChuze ? 45 : 25));
        float cil = podleChuze ? chuze : zije ? hladky + oprava : Float.NaN;
        if (Float.isNaN(cil) || !Float.isNaN(smer) && Math.abs(rozdil(cil, smer)) < PRAH) return false;
        smer = (cil % 360 + 360) % 360;
        return true;
    }

    boolean telefon(float[] vektor) {
        float[] r = new float[9];
        SensorManager.getRotationMatrixFromVector(r, vektor);
        // horní hrana displeje; u telefonu drženého skoro svisle se přidá směr jeho zadní strany
        double w = Math.max(0, Math.min(1, (r[7] - .7) / .3)), a = Math.atan2(r[1] - w * r[2], r[4] - w * r[5]);
        kompas = (float) ((Math.toDegrees(a) + 360) % 360); casKompasu = SystemClock.elapsedRealtime();
        double c = Math.cos(a), s = Math.sin(a);
        x += c; y += s; n++; gx += c; gy += s; gn++;
        return uklidni();
    }

    boolean poloha(Location l) {
        // přesně nula znamená, že telefon směr jen nevyplnil
        if (l.hasBearing() && l.getBearing() != 0 && l.hasBearingAccuracy() && l.getBearingAccuracyDegrees() <= 35 && l.getSpeed() > .5f && l.getSpeed() < 4) { prijmi(l.getBearing(), gx, gy, gn); casGps = SystemClock.elapsedRealtime(); }
        gx = gy = gn = 0;
        srovnej(l);
        return uklidni();
    }

    /** Změřený směr chůze a co při ní ukazoval kompas. */
    private void prijmi(float smerem, double sx, double sy, int vzorku) {
        long ted = SystemClock.elapsedRealtime();
        chuze = !Float.isNaN(chuze) && ted - casChuze < 6000 && Math.abs(rozdil(smerem, chuze)) < 40 ? (chuze + rozdil(smerem, chuze) / 2 + 360) % 360 : smerem;
        casChuze = ted;
        if (vzorku == 0 || Math.hypot(sx, sy) / vzorku < .8) { priChuzi = Float.NaN; return; }   // telefon se cestou točil
        priChuzi = (float) ((Math.toDegrees(Math.atan2(sy, sx)) + 360) % 360);
        float o = rozdil(chuze - priChuzi, oprava);
        oprava = (oprava + o * (srovnano && Math.abs(o) < 30 ? .25f : 1)) % 360;
        srovnano = true;
    }

    private void srovnej(Location l) {
        boolean stoji = l.hasSpeed() && l.getSpeed() < .3f;
        float krok = kroky.isEmpty() ? 0 : kroky.get(kroky.size() - 1).kde.distanceTo(l);
        if (!kroky.isEmpty() && krok < 2 && !stoji) return;   // skoro na místě: počkat na delší krok
        Krok k = new Krok(); k.kde = l; k.x = x; k.y = y; k.n = n;
        x = y = 0; n = 0;                    // co kompas ukazoval vestoje, se nepočítá
        if (l.getAccuracy() > 25) { kroky.clear(); return; }
        if (stoji) return;
        kroky.add(k);
        while (sekund(kroky.get(0).kde, l) > 40) kroky.remove(0);
        int i = kroky.size() - 1, vzorku = 0;
        double d = 0, draha = 0, sx = 0, sy = 0;
        while (i > 0 && d < 12) {
            Krok u = kroky.get(i);
            sx += u.x; sy += u.y; vzorku += u.n; draha += u.kde.distanceTo(kroky.get(--i).kde); d = kroky.get(i).kde.distanceTo(l);
        }
        // moc krátké, zahnuté (roh, otočka) nebo moc rychlé (skok GPS, jízda): z toho se směr nepozná; a okamžitý směr z GPS je čerstvější
        if (d < 12 || d < draha * .8 || d / Math.max(.5, sekund(kroky.get(i).kde, l)) > 4 || casGps > 0 && SystemClock.elapsedRealtime() - casGps < 5000) return;
        prijmi((kroky.get(i).kde.bearingTo(l) + 360) % 360, sx, sy, vzorku);
    }

    private static double sekund(Location od, Location po) { return (po.getElapsedRealtimeNanos() - od.getElapsedRealtimeNanos()) / 1e9; }
}
