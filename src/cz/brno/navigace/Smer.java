package cz.brno.navigace;

import android.hardware.SensorManager;
import android.location.Location;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;

/** Kam člověk míří. Kompas ve městě lže i o desítky stupňů, proto se průběžně rovná podle posledních 12 m chůze. Ruka i kompas se za chůze kývou, proto se směr vyhlazuje a mění se až při opravdové změně. Stejně to počítá mapa (srovnejKompas, uklidni). */
class Smer {
    static volatile float oprava = 5;        // 5° = o tolik se v Brně liší magnetický sever; mapa sem posílá, co už naměřila
    private static class Krok { Location kde; double x, y; int n; }
    private final List<Krok> kroky = new ArrayList<>();
    private float kompas = Float.NaN, chuze = Float.NaN;
    private double x, y;                     // co kompas ukazoval od posledního kroku
    private int n;
    private boolean srovnano;
    private float smer = Float.NaN, hladky = Float.NaN;   // co se ukazuje; vyhlazený kompas
    private long casHladky, casChuze;
    private boolean podleChuze;              // jdeš rovně: platí, kudy jdeš, dokud se telefon neotočí jinam

    float ted() { return smer; }

    private static float rozdil(double a, double b) { return (float) (((a - b + 540) % 360 + 360) % 360 - 180); }

    /** Vrací, jestli se ukazovaný směr změnil. */
    private boolean uklidni() {
        long ted = SystemClock.elapsedRealtime();
        if (!Float.isNaN(kompas)) {
            float k = kompas + oprava;
            hladky = Float.isNaN(hladky) ? k : hladky + rozdil(k, hladky) * (float) (1 - Math.exp(-(ted - casHladky) / 500.0));
            casHladky = ted;
        }
        podleChuze = !Float.isNaN(chuze) && (Float.isNaN(kompas) || ted - casChuze < 6000 && Math.abs(rozdil(hladky, chuze)) < (podleChuze ? 45 : 25));
        float cil = podleChuze ? chuze : hladky;
        if (Float.isNaN(cil) || !Float.isNaN(smer) && Math.abs(rozdil(cil, smer)) < 7) return false;
        smer = (cil % 360 + 360) % 360;
        return true;
    }

    boolean telefon(float[] vektor) {
        float[] r = new float[9];
        SensorManager.getRotationMatrixFromVector(r, vektor);
        // horní hrana displeje; u telefonu drženého skoro svisle se přidá směr jeho zadní strany
        double w = Math.max(0, Math.min(1, (r[7] - .7) / .3)), a = Math.atan2(r[1] - w * r[2], r[4] - w * r[5]);
        kompas = (float) ((Math.toDegrees(a) + 360) % 360);
        x += Math.cos(a); y += Math.sin(a); n++;
        return uklidni();
    }

    void poloha(Location l) { srovnej(l); uklidni(); }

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
        // moc krátké, zahnuté (roh, otočka) nebo moc rychlé (skok GPS, jízda): z toho se směr nepozná
        if (d < 12 || d < draha * .8 || d / Math.max(.5, sekund(kroky.get(i).kde, l)) > 4) return;
        float smerem = (kroky.get(i).kde.bearingTo(l) + 360) % 360;
        chuze = podleChuze && Math.abs(rozdil(smerem, chuze)) < 30 ? chuze + rozdil(smerem, chuze) / 2 : smerem;
        casChuze = SystemClock.elapsedRealtime();
        if (vzorku == 0 || Math.hypot(sx, sy) / vzorku < .8) return;   // telefon se cestou točil
        double o = rozdil(smerem - Math.toDegrees(Math.atan2(sy, sx)), oprava);
        oprava = (float) ((oprava + o * (srovnano ? Math.min(1, krok / (Math.abs(o) > 30 ? 7 : 20)) : 1)) % 360);
        srovnano = true;
    }

    private static double sekund(Location od, Location po) { return (po.getElapsedRealtimeNanos() - od.getElapsedRealtimeNanos()) / 1e9; }
}
