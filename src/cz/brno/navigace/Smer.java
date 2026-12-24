package cz.brno.navigace;

import android.hardware.SensorManager;
import android.location.Location;
import java.util.ArrayList;
import java.util.List;

/** Kam člověk míří. Kompas ve městě lže i o desítky stupňů, proto se průběžně rovná podle posledních 12 m chůze. Stejně to počítá mapa (srovnejKompas). */
class Smer {
    static volatile float oprava = 5;        // 5° = o tolik se v Brně liší magnetický sever; mapa sem posílá, co už naměřila
    private static class Krok { Location kde; double x, y; int n; }
    private final List<Krok> kroky = new ArrayList<>();
    private float kompas = Float.NaN, chuze = Float.NaN;
    private double x, y;                     // co kompas ukazoval od posledního kroku
    private int n;
    private boolean srovnano;

    float ted() { return Float.isNaN(kompas) ? chuze : (kompas + oprava + 720) % 360; }

    void telefon(float[] vektor) {
        float[] r = new float[9];
        SensorManager.getRotationMatrixFromVector(r, vektor);
        // horní hrana displeje; u telefonu drženého skoro svisle se přidá směr jeho zadní strany
        double w = Math.max(0, Math.min(1, (r[7] - .7) / .3)), a = Math.atan2(r[1] - w * r[2], r[4] - w * r[5]);
        kompas = (float) ((Math.toDegrees(a) + 360) % 360);
        x += Math.cos(a); y += Math.sin(a); n++;
    }

    void poloha(Location l) {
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
        chuze = (kroky.get(i).kde.bearingTo(l) + 360) % 360;
        if (vzorku == 0 || Math.hypot(sx, sy) / vzorku < .8) return;   // telefon se cestou točil
        double o = ((chuze - Math.toDegrees(Math.atan2(sy, sx)) - oprava + 540) % 360 + 360) % 360 - 180;
        oprava = (float) ((oprava + o * (srovnano ? Math.min(1, krok / 7) : 1)) % 360);
        srovnano = true;
    }

    private static double sekund(Location od, Location po) { return (po.getElapsedRealtimeNanos() - od.getElapsedRealtimeNanos()) / 1e9; }
}
