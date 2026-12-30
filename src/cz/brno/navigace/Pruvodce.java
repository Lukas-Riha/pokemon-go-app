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
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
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
    private boolean posloucham, vPopredi, sviti, zmena;   // svítí displej; oznámení ještě neukazuje poslední stav
    private final BroadcastReceiver displej = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { senzory(); obnov(true); naOkenko(); }
    };
    private Okenko okenko;
    private Ulice ulice;
    private final Map<String, Bitmap> obrazky = new HashMap<>();

    static SharedPreferences pamet(Context c) { return c.getSharedPreferences("navigace", MODE_PRIVATE); }
    static boolean maTrasu(Context c) {
        if (pamet(c).getBoolean("ukonceno", false)) return false;   // ukončená z oznámení, mapa o tom ještě neví
        try { return bezi(new JSONObject(pamet(c).getString("trasa", "{}"))); } catch (JSONException e) { return false; }
    }

    /** Trasa běží, dokud ji někdo neukončí: i když je všechno hotové, jde přidat další bod. */
    private static boolean bezi(JSONObject t) { JSONArray a = t.optJSONArray("stanice"); return t.optBoolean("bezi") || a != null && a.length() > 0; }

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
        if (!bezi(trasa)) { konec(); return START_NOT_STICKY; }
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
        else { nacti(); naposled = ""; casOznameni = 0; if (!bezi(trasa)) { konec(); return; } poslouchej(); naOkenko(); }
        if (vPopredi) getSystemService(NotificationManager.class).notify(CISLO, oznameni());
    }

    private void nacti() {
        try { trasa = new JSONObject(pamet(this).getString("trasa", "{}")); } catch (JSONException e) { trasa = new JSONObject(); }
        synchronized (Pruvodce.class) {      // co jsi odškrtl v okénku a mapa o tom ještě neví, se nesmí vrátit
            String h = pamet(this).getString("hotove", "[]"); JSONArray a = trasa.optJSONArray("stanice");
            for (int i = a == null ? -1 : a.length() - 1; i >= 0; i--) if (h.contains("\"" + a.optJSONObject(i).optString("id") + "\"")) { a.remove(i); try { trasa.put("hotovo", trasa.optInt("hotovo") + 1); } catch (JSONException e) { /* číslo jde uložit vždycky */ } }
        }
    }

    /** Schovaná mapa poslala novou podobu trasy: jiné pořadí nebo čáru od místa, kde jsi teď. */
    void novaTrasa() {
        if (Mapa.vidno || !posloucham) return;
        nacti(); naposled = "";
        if (!bezi(trasa)) { konec(); return; }
        obnov(true); naOkenko();
    }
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
        okenko = null; ulice = null; tady = nakresleno = zeptano = null; kam = new Smer();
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
        if (Okenko.chce(this)) okenko = new Okenko(this, sipka(0), () -> startService(new Intent(this, Pruvodce.class).setAction(HOTOVO)), () -> startService(new Intent(this, Pruvodce.class).setAction(VYPNOUT)), this::pridat, this::zavri);
        obnov(true);
    }

    /** Plus v okénku: otevře mapu rovnou s oknem Nový bod; po přidání se zase schová. */
    private void pridat() {
        pamet(this).edit().putBoolean("pridat", true).apply();
        startActivity(new Intent(this, Mapa.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    /** Se zhasnutým displejem stačí poloha po deseti vteřinách (kvůli zavibrování) a kompas není potřeba vůbec: šetří to baterii. */
    private void senzory() {
        sviti = getSystemService(PowerManager.class).isInteractive();
        long po = sviti ? 2000 : 10000; float kus = sviti ? 0 : 3;   // při svícení chodí i vestoje, ať je poznat, že stojíš, a směr se nezpožďuje
        LocationManager lm = getSystemService(LocationManager.class);
        try {
            if (tady == null) tady = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER))   // bez vyžádané přesnosti by poloha chodila jen občas
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, new LocationRequest.Builder(po).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setMinUpdateDistanceMeters(kus).build(), getMainExecutor(), this);
            else lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, po, kus, this);
        } catch (SecurityException e) { konec(); return; }
        kompas();
    }

    private long casKompasu;
    private void kompas() {
        casKompasu = SystemClock.elapsedRealtime();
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
        boolean jinam = kam.poloha(l);
        if (sviti && !kam.kompasZije() && SystemClock.elapsedRealtime() - casKompasu > 10000) kompas();   // telefon ho přestal posílat: přihlásit znovu
        zapisStopu(l);
        JSONObject s = dalsi();
        if (s != null && !Mapa.vidno && metru(l.getLatitude(), l.getLongitude(), s.optDouble("la"), s.optDouble("lo")) <= s.optDouble("dosah", 20) && !ohlaseno.equals(s.optString("id"))) {
            ohlaseno = s.optString("id");
            if (trasa.optBoolean("vibrace", true)) getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[]{0, 140, 90, 140}, -1));
        }
        if (sviti && s != null) zeptejSeMapy(l, s);
        if (jinam || nakresleno == null || nakresleno.distanceTo(l) >= 3) { nakresleno = l; zmena = true; naOkenko(); }   // když stojíš, není co překreslovat
        if (zmena) obnov(false);
    }

    private Location nakresleno, zeptano;    // kde jsi byl při posledním překreslení a při posledním dotazu na mapu
    private long casDotazu;
    /** Cestu po ulicích umí jen mapa. Když je něco dalšího blíž než zastávka, ke které se jde, nebo jsi sešel z čáry, dostane polohu a trasu případně srovná. */
    private void zeptejSeMapy(Location l, JSONObject prvni) {
        if (Mapa.ja == null || l.getAccuracy() > 30 || SystemClock.elapsedRealtime() - casDotazu < 20000 || zeptano != null && zeptano.distanceTo(l) < 8) return;
        JSONArray a = trasa.optJSONArray("stanice"); double blizko = Math.min(150, metru(l.getLatitude(), l.getLongitude(), prvni.optDouble("la"), prvni.optDouble("lo")) - 15);
        boolean ptat = cesta(l.getLatitude(), l.getLongitude(), prvni)[1] > 35;
        for (int i = 1; !ptat && i < a.length(); i++) ptat = metru(l.getLatitude(), l.getLongitude(), a.optJSONObject(i).optDouble("la"), a.optJSONObject(i).optDouble("lo")) < blizko;
        if (!ptat) return;
        casDotazu = SystemClock.elapsedRealtime(); zeptano = l;
        Mapa.ja.poloha(l);
    }

    private Location stopa;
    private static File souborStopy(Context c) { return new File(c.getFilesDir(), "stopa.txt"); }
    /** Stopa pro mapu, ať po návratu sedí ušlé kilometry. Jen se připisuje na konec souboru. */
    private void zapisStopu(Location l) {
        if (l.getAccuracy() > 40 || stopa != null && stopa.distanceTo(l) < 10) return;
        stopa = l;
        synchronized (Pruvodce.class) {
            try (FileOutputStream o = new FileOutputStream(souborStopy(this), true)) { o.write(("[" + l.getLatitude() + "," + l.getLongitude() + "," + l.getAccuracy() + "," + System.currentTimeMillis() + "],").getBytes("UTF-8")); }
            catch (IOException e) { /* plný telefon: chybět budou jen kilometry */ }
        }
    }
    /** Předá stopu mapě a smaže ji. */
    static synchronized String vezmiStopu(Context c) {
        File f = souborStopy(c); byte[] b = new byte[(int) f.length()];
        try (DataInputStream i = new DataInputStream(new FileInputStream(f))) { i.readFully(b); } catch (IOException e) { return "[]"; }
        f.delete();
        return "[" + new String(b, 0, Math.max(0, b.length - 1)) + "]";
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    @Override public void onSensorChanged(SensorEvent e) {
        if (kam.telefon(e.values)) { zmena = true; naOkenko(); }   // dokud se směr nezmění, není co překreslovat
        if (zmena) obnov(false);
    }
    @Override public void onAccuracyChanged(Sensor s, int p) { }

    private JSONObject dalsi() { JSONArray a = trasa.optJSONArray("stanice"); return a == null ? null : a.optJSONObject(0); }

    private void hotovo() {
        JSONArray a = trasa.optJSONArray("stanice");
        if (a == null || a.length() == 0) return;
        synchronized (Pruvodce.class) {
            try {
                JSONArray h = new JSONArray(pamet(this).getString("hotove", "[]"));
                h.put(a.getJSONObject(0).get("id"));
                a.remove(0);
                trasa.put("hotovo", trasa.optInt("hotovo") + 1);
                pamet(this).edit().putString("hotove", h.toString()).putString("trasa", trasa.toString()).apply();
            } catch (JSONException e) { /* poškozený záznam: mapa si po návratu pošle nový */ }
        }
        naposled = ""; casDotazu = 0; zeptano = null;   // odsud může být nejblíž něco jiného
    }

    static double metru(double a1, double o1, double a2, double o2) {
        double x = (o2 - o1) * 111320 * Math.cos(Math.toRadians((a1 + a2) / 2)), y = (a2 - a1) * 111320;
        return Math.hypot(x, y);
    }

    /** {metry po cestě, jak daleko jsi od čáry} */
    static double[] cesta(double la, double lo, JSONObject s) {
        double cla = s.optDouble("la"), clo = s.optDouble("lo"), kx = 111320 * Math.cos(Math.toRadians(la)), ky = 111320;
        double delka = Math.hypot((clo - lo) * kx, (cla - la) * ky), vedle = 0;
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
            vedle = nej;
            double m = nej, ax = px, ay = py;
            for (int i = usek + 1; i < n; i++) { m += Math.hypot(x[i] - ax, y[i] - ay); ax = x[i]; ay = y[i]; }
            delka = m + Math.hypot((clo - lo) * kx - ax, (cla - la) * ky - ay);
        }
        return new double[]{delka, vedle};
    }

    static String delka(double m) {
        return m >= 1000 ? String.format(new java.util.Locale("cs"), "%.1f km", m / 1000) : (m < 100 ? Math.round(m / 5) * 5 : Math.round(m / 10) * 10) + " m";
    }

    private String nadpis, metry; private int smer = -1; private float uhel, mirim = Float.NaN; private boolean vDosahu;

    /** Obrázek zastávky, který aplikaci předala mapa. */
    static File soubor(Context c, String klic) { return new File(c.getFilesDir(), "obr" + Integer.toHexString(klic.hashCode()) + ".png"); }

    private void naOkenko() {
        JSONObject s = dalsi();
        if (okenko == null || Mapa.vidno || !getSystemService(PowerManager.class).isInteractive()) return;
        Okenko.Udaje u = new Okenko.Udaje();
        if (s == null) {                     // všechno hotové, trasa ale běží dál a čeká na další bod
            int h = trasa.optInt("hotovo");
            u.ceka = true; u.metry = h > 0 ? "Hotovo" : "Bez bodu"; u.kratce = h > 0 ? "přidej další" : "přidej první"; u.uhel = Float.NaN; u.body = new ArrayList<>();
            u.postup = "hotovo " + h + "  ·  klepni pro mapu"; shluk = false;
            okenko.nastav(u); return;
        }
        spocti(s);
        u.obr = obrazek(s); u.kratce = s.optString("kratce", s.optString("nazev")); u.metry = tady == null ? "GPS…" : metry; u.uhel = uhel; u.blizko = vDosahu;
        u.postup = trasa.optInt("hotovo") + " z " + trasa.optInt("celkem") + "  ·  klepni pro mapu";
        okoli(u);
        okenko.nastav(u);
    }

    private static final int OKRUH = 100, V_RADE = 4, NEJBLIZSICH = 6, MIMO = 3;   // první čtyři v pořadí jsou vidět vždy; do šesté se blízká bere jako obyčejná
    private boolean shluk;                   // je kolem víc zastávek

    /** Co ukázat ve výřezu: tu, ke které se jde, a tři další v pořadí; k tomu, co je do 100 m. Blízké, na které přijde řada až mnohem později, jsou červeně. */
    private void okoli(Okenko.Udaje u) {
        JSONArray a = trasa.optJSONArray("stanice"); int n = a.length();
        List<Integer> blizke = new ArrayList<>();
        for (int i = 0; tady != null && i < n; i++) {
            JSONObject s = a.optJSONObject(i);   // odejít musíš o kus dál než přijít, ať okénko na hraně okruhu neposkakuje
            if (metru(tady.getLatitude(), tady.getLongitude(), s.optDouble("la"), s.optDouble("lo")) <= OKRUH + (shluk ? 20 : 0)) blizke.add(i);
        }
        shluk = blizke.size() > 1;
        List<Integer> mimo = new ArrayList<>();
        for (int i : blizke) if (i >= NEJBLIZSICH) mimo.add(i);
        mimo.sort((p, q) -> Double.compare(odeMe(a, p), odeMe(a, q)));
        List<Integer> vidim = new ArrayList<>(); for (int i = 0; i < Math.min(V_RADE, n); i++) vidim.add(i);
        for (int i : blizke) if (i >= V_RADE && i < NEJBLIZSICH) vidim.add(i);
        String kdy = pamet(this).getString("vyrez", "sam");
        u.rozbal = kdy.equals("porad") || shluk && kdy.equals("sam"); u.vimKde = tady != null; u.smer = mirim; u.dosah = (float) a.optJSONObject(0).optDouble("dosah", 20);
        u.body = new ArrayList<>(); u.cary = new ArrayList<>(); u.potom = n > 1 ? bod(a, 0, 1) : null;
        if (tady != null) {
            if (ulice == null) ulice = new Ulice(this);
            u.ulice = ulice.kolem(tady.getLatitude(), tady.getLongitude());
            double[] s = ulice.stred(); u.uliceX = vychod(s[1]); u.uliceY = sever(s[0]);
        }
        int konec = 0;
        for (int i : vidim) { u.body.add(bod(a, konec, i)); konec = i; }
        for (int i : mimo.subList(0, Math.min(MIMO, mimo.size()))) { Vyrez.Bod b = bod(a, i, i); b.mimo = true; b.kus = "blízko"; u.body.add(b); }
        for (int i = 0; tady != null && i <= konec; i++) {
            JSONArray c = a.optJSONObject(i).optJSONArray("cara"); if (c == null || c.length() < 2) continue;
            float[] f = new float[c.length() * 2];
            for (int k = 0; k < c.length(); k++) { JSONArray q = c.optJSONArray(k); f[2 * k] = vychod(q.optDouble(1)); f[2 * k + 1] = sever(q.optDouble(0)); }
            u.cary.add(f);
        }
    }
    private double odeMe(JSONArray a, int i) { return metru(tady.getLatitude(), tady.getLongitude(), a.optJSONObject(i).optDouble("la"), a.optJSONObject(i).optDouble("lo")); }
    private float vychod(double lo) { return (float) ((lo - tady.getLongitude()) * 111320 * Math.cos(Math.toRadians(tady.getLatitude()))); }
    private float sever(double la) { return (float) ((la - tady.getLatitude()) * 111320); }

    /** Zastávka i a kolik je to k ní po cestě od zastávky „od“. */
    private Vyrez.Bod bod(JSONArray a, int od, int i) {
        JSONObject s = a.optJSONObject(i); Vyrez.Bod b = new Vyrez.Bod(); int m = 0;
        for (int k = od + 1; k <= i; k++) { int x = a.optJSONObject(k).optInt("m", -1); if (x < 0) { m = -1; break; } m += x; }
        b.cislo = i + 1; b.obr = obrazek(s); b.kratce = s.optString("kratce", s.optString("nazev")); b.kus = m < 0 ? "" : m < 5 ? "na místě" : "+" + delka(Math.max(m, 10));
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
        double primo = metru(tady.getLatitude(), tady.getLongitude(), s.optDouble("la"), s.optDouble("lo"));
        vDosahu = primo <= s.optDouble("dosah", 20);
        // telefon v ruce: podle toho, kam míří; v kapse nebo v autě: podle toho, kam se pohybuješ
        boolean vRuce = sviti && tady.getSpeed() < 3;
        mirim = tady.hasBearing() && tady.getSpeed() > 0.8f && !vRuce ? tady.getBearing() : kam.ted();
        // šipka míří rovnou na zastávku, kudy k ní ukazuje čára v mapce; pár metrů od ní by se jen točila podle chyby GPS
        if (!Float.isNaN(mirim) && primo > 8) { uhel = (float) (((Math.toDegrees(Math.atan2(vychod(s.optDouble("lo")), sever(s.optDouble("la")))) - mirim) % 360 + 360) % 360); smer = Math.round(uhel / 45) % 8; }
        metry = vDosahu ? "V dosahu" : delka(cesta(tady.getLatitude(), tady.getLongitude(), s)[0]);
        nadpis = metry + (smer < 0 ? "" : "  " + "↑↗→↘↓↙←↖".charAt(smer));
    }

    private void obnov(boolean hned) {
        JSONObject s = dalsi();
        long ted = SystemClock.elapsedRealtime();
        // když je vidět okénko nebo je displej zhasnutý, na oznámení se nikdo nedívá a každé překreslení stojí baterku
        long pauza = hned ? 900 : !sviti ? 30000 : okenkoVidet() ? 8000 : 2500;
        if (Mapa.vidno || ted - casOznameni < pauza) return;
        zmena = false;
        if (s != null) spocti(s);
        String nove = s == null ? "čeká" : nadpis + s.optString("id");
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
        if (Mapa.vidno) return b.setContentTitle("Mapa je otevřená").setContentText("Když ji schováš, uvidíš tu další zastávku.").build();
        if (s == null) return b.setContentTitle("Všechno hotovo").setContentText("Přidej další bod, nebo trasu ukonči.").addAction(new Notification.Action.Builder(null, "Ukončit", akce(VYPNOUT)).build()).build();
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
