package cz.brno.navigace;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Icon;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Když je mapa schovaná, drží v oznámení další zastávku, směr a vzdálenost. */
public class Pruvodce extends Service implements LocationListener, SensorEventListener {
    static final String HOTOVO = "hotovo", VYPNOUT = "vypnout";
    static Pruvodce ja;
    private static final int CISLO = 1;
    private JSONObject trasa = new JSONObject();
    private Location tady;
    private Smer kam = new Smer();
    private String ohlaseno = "", naposled = "";
    private long casOznameni;
    private boolean posloucham, vPopredi, otoceno;
    private final BroadcastReceiver displej = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { senzory(); obnov(true); naOkenko(); }
    };
    private Okenko okenko;
    private Ulice ulice;
    private final Map<String, Bitmap> obrazky = new HashMap<>();

    static SharedPreferences pamet(Context c) { return c.getSharedPreferences("navigace", MODE_PRIVATE); }
    static boolean maTrasu(Context c) {
        if (pamet(c).getBoolean("ukonceno", false)) return false;   // ukončená z oznámení, mapa o tom ještě neví
        try { return new JSONObject(pamet(c).getString("trasa", "{}")).getJSONArray("stanice").length() > 0; } catch (JSONException e) { return false; }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    /** Spouští se, dokud je mapa otevřená: ze schované aplikace by Android službu s polohou nemusel povolit. */
    static void spust(Context c) {
        if (ja != null || !maTrasu(c)) return;
        try { c.startService(new Intent(c, Pruvodce.class)); } catch (IllegalStateException e) { /* zkusí se znovu při dalším návratu nebo změně trasy */ }
    }

    @Override public void onCreate() {
        super.onCreate();
        ja = this;
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("trasa", "Průběh trasy", NotificationManager.IMPORTANCE_LOW));
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        String co = i == null ? null : i.getAction();
        nacti();
        if (HOTOVO.equals(co)) hotovo();
        if (VYPNOUT.equals(co)) { pamet(this).edit().putBoolean("ukonceno", true).remove("trasa").apply(); trasa = new JSONObject(); }   // mapa si to po otevření převezme
        if (dalsi() == null) { konec(); return START_NOT_STICKY; }
        if (i == null) obnovPoUkonceni();
        else if (vPopredi) getSystemService(NotificationManager.class).notify(CISLO, oznameni());
        else if (!doPopredi()) { konec(); return START_NOT_STICKY; }
        if (!Mapa.vidno) { poslouchej(); naOkenko(); }
        return ja == null ? START_NOT_STICKY : START_STICKY;
    }

    private boolean doPopredi() {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(CISLO, oznameni(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION); else startForeground(CISLO, oznameni());
            return vPopredi = true;
        } catch (SecurityException | IllegalStateException e) { return false; }
    }

    private int pokusu;
    /**
     * Telefon aplikaci ukončil (paměť, restart služeb Googlu) a tuhle službu zase spustil. Nejdřív se ukáže okénko, z něj jde mapa hned otevřít;
     * sledování polohy Android dovolí, až když je okénko opravdu vidět, proto se zkouší s odstupem.
     */
    private void obnovPoUkonceni() {
        if (vPopredi || ja == null) return;
        if (doPopredi()) { prestan(); if (!Mapa.vidno) { poslouchej(); naOkenko(); } return; }
        if (++pokusu < 6) new Handler(getMainLooper()).postDelayed(this::obnovPoUkonceni, 1500);
    }

    /** Mapa se schovala nebo zase otevřela. */
    void mapaVidet(boolean ano) {
        if (ano) { prestan(); if (!vPopredi) doPopredi(); }
        else { nacti(); naposled = ""; casOznameni = 0; if (dalsi() == null) { konec(); return; } poslouchej(); naOkenko(); }
        if (vPopredi) getSystemService(NotificationManager.class).notify(CISLO, oznameni());
    }

    private void nacti() { try { trasa = new JSONObject(pamet(this).getString("trasa", "{}")); } catch (JSONException e) { trasa = new JSONObject(); } }
    /** Je okénko opravdu na displeji? */
    boolean okenkoVidet() { return okenko != null && okenko.videt(); }

    void konec() { prestan(); if (vPopredi) stopForeground(STOP_FOREGROUND_REMOVE); vPopredi = false; ja = null; stopSelf(); }

    /** Okénko přetažené na křížek: zavře se všechno i s mapou. Trasa zůstane rozdělaná a po otevření pokračuje. */
    private void zavri() {
        pamet(this).edit().putLong("zavreno", System.currentTimeMillis()).apply();
        konec();
        for (ActivityManager.AppTask t : getSystemService(ActivityManager.class).getAppTasks()) t.finishAndRemoveTask();
    }

    /** Při otevřené mapě si polohu hlídá mapa sama, tady by jen brala baterii. */
    private void prestan() {
        if (okenko != null) okenko.schovej();
        okenko = null; ulice = null; tady = null; kam = new Smer();
        if (!posloucham) return;
        posloucham = false;
        unregisterReceiver(displej);
        getSystemService(LocationManager.class).removeUpdates(this);
        getSystemService(SensorManager.class).unregisterListener(this);
    }

    private void poslouchej() {
        if (posloucham) return;
        posloucham = true;
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON); f.addAction(Intent.ACTION_SCREEN_OFF); registerReceiver(displej, f);
        senzory();
        if (!posloucham) return;
        if (Okenko.chce(this)) okenko = new Okenko(this, sipka(0), () -> startService(new Intent(this, Pruvodce.class).setAction(HOTOVO)), this::zavri);
        obnov(true);
    }

    /** Se zhasnutým displejem stačí poloha po pěti vteřinách (kvůli zavibrování) a kompas není potřeba vůbec: šetří to baterii. */
    private void senzory() {
        boolean sviti = getSystemService(PowerManager.class).isInteractive();
        long po = sviti ? 2000 : 5000;
        LocationManager lm = getSystemService(LocationManager.class);
        try {
            if (tady == null) tady = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER))   // bez vyžádané přesnosti by poloha chodila jen občas
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, new LocationRequest.Builder(po).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setMinUpdateDistanceMeters(3).build(), getMainExecutor(), this);
            else lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, po, 3, this);
        } catch (SecurityException e) { konec(); return; }
        SensorManager sm = getSystemService(SensorManager.class);
        Sensor s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        sm.unregisterListener(this);
        if (sviti && s != null) sm.registerListener(this, s, Okenko.chce(this) ? 200000 : 500000);
    }

    @Override public void onDestroy() {
        prestan();
        if (ja == this) ja = null;
        super.onDestroy();
    }

    @Override public void onLocationChanged(Location l) {
        if (!posloucham) return;
        tady = l;
        kam.poloha(l);
        try {                                // stopa pro mapu, ať po návratu sedí ušlé kilometry
            if (l.getAccuracy() <= 40) {
                JSONArray a = new JSONArray(pamet(this).getString("stopa", "[]"));
                JSONArray p = a.length() > 0 ? a.getJSONArray(a.length() - 1) : null;
                if (a.length() < 5000 && (p == null || metru(p.getDouble(0), p.getDouble(1), l.getLatitude(), l.getLongitude()) >= 10)) {
                    a.put(new JSONArray().put(l.getLatitude()).put(l.getLongitude()).put((double) l.getAccuracy()).put(System.currentTimeMillis()));
                    pamet(this).edit().putString("stopa", a.toString()).apply();
                }
            }
        } catch (JSONException e) { pamet(this).edit().remove("stopa").apply(); }
        JSONObject s = dalsi();
        if (s != null && !Mapa.vidno && metru(l.getLatitude(), l.getLongitude(), s.optDouble("la"), s.optDouble("lo")) <= s.optDouble("dosah", 20) && !ohlaseno.equals(s.optString("id"))) {
            ohlaseno = s.optString("id");
            if (trasa.optBoolean("vibrace", true)) getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[]{0, 140, 90, 140}, -1));
        }
        obnov(true);
        naOkenko();
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    @Override public void onSensorChanged(SensorEvent e) {
        if (kam.telefon(e.values)) { otoceno = true; naOkenko(); }   // dokud se směr nezmění, není co překreslovat
        if (otoceno && SystemClock.elapsedRealtime() - casOznameni >= 2500) { otoceno = false; obnov(false); }
    }
    @Override public void onAccuracyChanged(Sensor s, int p) { }

    private JSONObject dalsi() { JSONArray a = trasa.optJSONArray("stanice"); return a == null ? null : a.optJSONObject(0); }

    private void hotovo() {
        JSONArray a = trasa.optJSONArray("stanice");
        if (a == null || a.length() == 0) return;
        try {
            JSONArray h = new JSONArray(pamet(this).getString("hotove", "[]"));
            h.put(a.getJSONObject(0).get("id"));
            a.remove(0);
            trasa.put("hotovo", trasa.optInt("hotovo") + 1);
            pamet(this).edit().putString("hotove", h.toString()).putString("trasa", trasa.toString()).apply();
        } catch (JSONException e) { /* poškozený záznam: mapa si po návratu pošle nový */ }
        naposled = "";
    }

    static double metru(double a1, double o1, double a2, double o2) {
        double x = (o2 - o1) * 111320 * Math.cos(Math.toRadians((a1 + a2) / 2)), y = (a2 - a1) * 111320;
        return Math.hypot(x, y);
    }

    /** {metry po cestě, azimut kam teď jít} */
    static double[] cesta(double la, double lo, JSONObject s) {
        double cla = s.optDouble("la"), clo = s.optDouble("lo"), kx = 111320 * Math.cos(Math.toRadians(la)), ky = 111320;
        double tx = (clo - lo) * kx, ty = (cla - la) * ky, delka = Math.hypot(tx, ty);
        JSONArray c = s.optJSONArray("cara");
        int n = c == null ? 0 : c.length();
        if (n > 1) {
            double[] x = new double[n], y = new double[n];
            for (int i = 0; i < n; i++) { JSONArray p = c.optJSONArray(i); x[i] = (p.optDouble(1) - lo) * kx; y[i] = (p.optDouble(0) - la) * ky; }
            double nej = 1e9, px = 0, py = 0; int usek = 0;
            for (int i = 0; i < n - 1; i++) {
                double dx = x[i + 1] - x[i], dy = y[i + 1] - y[i], l = dx * dx + dy * dy, t = l > 0 ? Math.max(0, Math.min(1, -(x[i] * dx + y[i] * dy) / l)) : 0;
                double qx = x[i] + dx * t, qy = y[i] + dy * t, d = Math.hypot(qx, qy);
                if (d < nej) { nej = d; usek = i; px = qx; py = qy; }
            }
            double m = nej, pred = 25, ax = px, ay = py; boolean mam = false;
            for (int i = usek + 1; i < n; i++) {
                double l = Math.hypot(x[i] - ax, y[i] - ay);
                if (!mam) { if (l >= pred) { tx = ax + (x[i] - ax) * pred / l; ty = ay + (y[i] - ay) * pred / l; mam = true; } else { pred -= l; tx = x[i]; ty = y[i]; } }
                m += l; ax = x[i]; ay = y[i];
            }
            delka = m + Math.hypot((clo - lo) * kx - ax, (cla - la) * ky - ay);
        }
        return new double[]{delka, Math.toDegrees(Math.atan2(tx, ty))};
    }

    static String delka(double m) {
        return m >= 1000 ? String.format(new java.util.Locale("cs"), "%.1f km", m / 1000) : (m < 100 ? Math.round(m / 5) * 5 : Math.round(m / 10) * 10) + " m";
    }

    private String nadpis, metry; private int smer = -1; private float uhel, mirim = Float.NaN; private boolean vDosahu;

    /** Obrázek zastávky, který aplikaci předala mapa. */
    static File soubor(Context c, String klic) { return new File(c.getFilesDir(), "obr" + Integer.toHexString(klic.hashCode()) + ".png"); }

    private void naOkenko() {
        JSONObject s = dalsi();
        if (okenko == null || s == null || Mapa.vidno || !getSystemService(PowerManager.class).isInteractive()) return;
        spocti(s);
        Okenko.Udaje u = new Okenko.Udaje();
        u.obr = obrazek(s); u.kratce = s.optString("kratce", s.optString("nazev")); u.metry = tady == null ? "GPS…" : metry; u.uhel = uhel; u.blizko = vDosahu;
        u.postup = trasa.optInt("hotovo") + " z " + trasa.optInt("celkem") + "  ·  klepni pro mapu";
        okoli(u);
        okenko.nastav(u);
    }

    private static final int OKRUH = 100, NEJVIC = 6;
    private boolean shluk;                   // je kolem víc zastávek

    /** Co ukázat ve výřezu: zastávky do 100 m v pořadí trasy (vždy i ta, ke které se jde), a když jich kolem víc není, aspoň tři nejbližší v pořadí. */
    private void okoli(Okenko.Udaje u) {
        JSONArray a = trasa.optJSONArray("stanice"); int n = a.length();
        List<Integer> blizke = new ArrayList<>();
        for (int i = 0; tady != null && i < n; i++) {
            JSONObject s = a.optJSONObject(i);   // odejít musíš o kus dál než přijít, ať okénko na hraně okruhu neposkakuje
            if (metru(tady.getLatitude(), tady.getLongitude(), s.optDouble("la"), s.optDouble("lo")) <= OKRUH + (shluk ? 20 : 0)) blizke.add(i);
        }
        shluk = blizke.size() > 1;
        if (!shluk) { blizke.clear(); for (int i = 0; i < Math.min(3, n); i++) blizke.add(i); }
        else if (blizke.get(0) != 0) blizke.add(0, 0);
        String kdy = pamet(this).getString("vyrez", "sam");
        u.rozbal = kdy.equals("porad") || shluk && kdy.equals("sam"); u.vimKde = tady != null; u.smer = mirim; u.dosah = (float) a.optJSONObject(0).optDouble("dosah", 20);
        u.body = new ArrayList<>(); u.cary = new ArrayList<>(); u.potom = n > 1 ? bod(a, 0, 1) : null;
        if (tady != null) {
            if (ulice == null) ulice = new Ulice(this);
            u.ulice = ulice.kolem(tady.getLatitude(), tady.getLongitude());
            double[] s = ulice.stred(); u.uliceX = vychod(s[1]); u.uliceY = sever(s[0]);
        }
        int konec = 0;
        for (int k = 0; k < Math.min(NEJVIC, blizke.size()); k++) { u.body.add(bod(a, konec, blizke.get(k))); konec = blizke.get(k); }
        for (int i = 0; tady != null && i <= Math.min(konec, 12); i++) {
            JSONArray c = a.optJSONObject(i).optJSONArray("cara"); if (c == null || c.length() < 2) continue;
            float[] f = new float[c.length() * 2];
            for (int k = 0; k < c.length(); k++) { JSONArray q = c.optJSONArray(k); f[2 * k] = vychod(q.optDouble(1)); f[2 * k + 1] = sever(q.optDouble(0)); }
            u.cary.add(f);
        }
    }
    private float vychod(double lo) { return (float) ((lo - tady.getLongitude()) * 111320 * Math.cos(Math.toRadians(tady.getLatitude()))); }
    private float sever(double la) { return (float) ((la - tady.getLatitude()) * 111320); }

    /** Zastávka i a kolik je to k ní po cestě od zastávky „od“. */
    private Vyrez.Bod bod(JSONArray a, int od, int i) {
        JSONObject s = a.optJSONObject(i); Vyrez.Bod b = new Vyrez.Bod(); int m = 0;
        for (int k = od + 1; k <= i; k++) { int x = a.optJSONObject(k).optInt("m", -1); if (x < 0) { m = -1; break; } m += x; }
        b.obr = obrazek(s); b.kratce = s.optString("kratce", s.optString("nazev")); b.kus = m < 0 ? "" : m < 5 ? "na místě" : "+" + delka(Math.max(m, 10));
        if (tady != null) { b.x = vychod(s.optDouble("lo")); b.y = sever(s.optDouble("la")); }
        return b;
    }

    private Bitmap obrazek(JSONObject s) {
        String k = s.optString("obr"); Bitmap b = obrazky.get(k);
        if (b == null) { File f = soubor(this, k); if (f.exists()) b = BitmapFactory.decodeFile(f.getPath()); if (b != null) obrazky.put(k, b); }
        return b;
    }

    private void spocti(JSONObject s) {
        smer = -1; uhel = mirim = Float.NaN; vDosahu = false;
        if (tady == null) { nadpis = metry = "Hledám polohu…"; return; }
        double[] c = cesta(tady.getLatitude(), tady.getLongitude(), s);
        vDosahu = metru(tady.getLatitude(), tady.getLongitude(), s.optDouble("la"), s.optDouble("lo")) <= s.optDouble("dosah", 20);
        // telefon v ruce: podle toho, kam míří; v kapse nebo v autě: podle toho, kam se pohybuješ
        boolean vRuce = getSystemService(PowerManager.class).isInteractive() && tady.getSpeed() < 3;
        mirim = tady.hasBearing() && tady.getSpeed() > 0.8f && !vRuce ? tady.getBearing() : kam.ted();
        if (!Float.isNaN(mirim)) { uhel = (float) (((c[1] - mirim) % 360 + 360) % 360); smer = Math.round(uhel / 45) % 8; }
        metry = vDosahu ? "V dosahu" : delka(c[0]);
        nadpis = metry + (smer < 0 ? "" : "  " + "↑↗→↘↓↙←↖".charAt(smer));
    }

    private void obnov(boolean hned) {
        JSONObject s = dalsi();
        long ted = SystemClock.elapsedRealtime();
        if (s == null || Mapa.vidno || ted - casOznameni < (hned ? 900 : 2500)) return;
        spocti(s);
        String nove = nadpis + s.optString("id");
        if (nove.equals(naposled)) return;
        naposled = nove; casOznameni = ted;
        getSystemService(NotificationManager.class).notify(CISLO, oznameni());
    }

    private PendingIntent akce(String co) {
        return PendingIntent.getService(this, co.hashCode(), new Intent(this, Pruvodce.class).setAction(co), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification oznameni() {
        JSONObject s = dalsi();
        Notification.Builder b = new Notification.Builder(this, "trasa").setSmallIcon(R.drawable.sipka).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(Notification.CATEGORY_NAVIGATION).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Mapa.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE));
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (s == null) return b.setContentTitle("Trasa je celá!").build();
        if (Mapa.vidno) return b.setContentTitle("Mapa je otevřená").setContentText("Když ji schováš, uvidíš tu další zastávku.").build();
        spocti(s);
        int h = trasa.optInt("hotovo"), c = trasa.optInt("celkem");
        JSONObject pak = trasa.optJSONArray("stanice").optJSONObject(1);
        b.setContentTitle(nadpis).setContentText(s.optString("nazev") + (pak == null ? "" : "  ·  pak " + pak.optString("nazev"))).setSubText(h + " / " + c).setProgress(c, h, false);
        if (smer >= 0) b.setLargeIcon(Icon.createWithBitmap(sipka(smer * 45)));
        b.addAction(new Notification.Action.Builder(null, "Hotovo", akce(HOTOVO)).build()).addAction(new Notification.Action.Builder(null, "Ukončit", akce(VYPNOUT)).build());
        if (Build.VERSION.SDK_INT >= 36) {   // novější Androidy ukážou vzdálenost přímo nahoře v liště
            Bundle x = new Bundle(); x.putBoolean("android.requestPromotedOngoing", true); b.addExtras(x);
            try { Notification.Builder.class.getMethod("setShortCriticalText", String.class).invoke(b, nadpis); } catch (ReflectiveOperationException e) { /* neumí */ }
        }
        return b.build();
    }

    private static Bitmap sipka(float uhel) {
        Bitmap b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b); Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xff14532d); g.drawCircle(72, 72, 72, p);
        g.rotate(uhel, 72, 72);
        Path c = new Path(); c.moveTo(72, 22); c.lineTo(108, 112); c.lineTo(72, 92); c.lineTo(36, 112); c.close();
        p.setColor(0xff4ade80); g.drawPath(c, p);
        return b;
    }
}
