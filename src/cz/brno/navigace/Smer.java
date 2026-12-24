package cz.brno.navigace;

import android.hardware.SensorManager;
import android.location.Location;

/** Kam člověk míří. Kompas ve městě lže i o desítky stupňů, proto se každých 12 m chůze srovná podle skutečného pohybu (stejně jako na mapě). */
class Smer {
    static volatile float oprava = 5;        // 5° = o tolik se v Brně liší magnetický sever; mapa sem posílá, co už naměřila
    private float kompas = Float.NaN, chuze = Float.NaN;
    private Location od;
    private double x, y, minula = Double.NaN;
    private int n;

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
        android.util.Log.i("SMER", String.format("%.6f %.6f v=%.2f %b acc=%.0f brg=%.0f t=%d n=%d kompas=%.0f oprava=%.0f %s", l.getLatitude(), l.getLongitude(), l.getSpeed(), l.hasSpeed(), l.getAccuracy(), l.getBearing(), l.getElapsedRealtimeNanos() / 1000000, n, kompas, oprava, l.getProvider()));
        if (l.getAccuracy() > 25 || l.hasSpeed() && l.getSpeed() < .3f) { od = null; return; }
        if (od == null || l.getElapsedRealtimeNanos() - od.getElapsedRealtimeNanos() > 25_000_000_000L) { zacni(l); return; }
        float d = od.distanceTo(l);
        if (d < 12) return;
        double s = Math.max(.5, (l.getElapsedRealtimeNanos() - od.getElapsedRealtimeNanos()) / 1e9);
        if (d / s <= 4) {                    // rychlejší je skok GPS nebo jízda
            chuze = (od.bearingTo(l) + 360) % 360;
            if (n > 0 && Math.hypot(x, y) / n >= .8) {   // když se telefon cestou točil, nic se z toho nepozná
                double nova = chuze - Math.toDegrees(Math.atan2(y, x)), shoda = Double.isNaN(minula) ? 0 : rozdil(minula, nova);
                // dva úseky po sobě tvrdí totéž: platí jejich průměr; jeden odlišný (třeba skok GPS) posune směr jen napůl
                oprava = (float) ((Double.isNaN(minula) ? nova : Math.abs(shoda) < 40 ? nova + shoda / 2 : oprava + rozdil(nova, oprava) / 2) % 360);
                minula = nova;
                android.util.Log.i("SMER", "SROVNANI chuze=" + chuze + " nova=" + nova + " shoda=" + shoda + " oprava=" + oprava + " R=" + Math.hypot(x, y) / n);
            }
        }
        zacni(l);
    }

    private static double rozdil(double a, double b) { return ((a - b + 540) % 360 + 360) % 360 - 180; }
    private void zacni(Location l) { od = l; x = y = 0; n = 0; }
}
