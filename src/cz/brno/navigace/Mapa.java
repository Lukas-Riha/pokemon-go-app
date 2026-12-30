package cz.brno.navigace;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Okno s mapou. Mapa sama je stránka navigace; aplikace k ní přidává oznámení na pozadí. */
public class Mapa extends Activity {
    static final String WEB = "lukas-riha.github.io";
    static final String CESTA = "/pokemon-go-app/";
    static final String ADRESA = "https://" + WEB + CESTA + "navigace/#dnes";
    static volatile boolean vidno;
    static Mapa ja;                         // i schovaná mapa umí spočítat cestu po ulicích
    private WebView web;
    private String adresa = ADRESA;         // rozdělaná trasa, kdyby se mapa musela načíst znovu
    private boolean nenacteno;             // stránka nešla stáhnout, zkouší se znovu
    private volatile boolean nase;          // most do aplikace smí používat jen naše stránka

    @Override protected void onCreate(Bundle stav) {
        super.onCreate(stav); ja = this;
        if (stav != null) adresa = stav.getString("adresa", ADRESA);
        else if (Pruvodce.pamet(this).contains("zavreno") || Pruvodce.maTrasu(this)) adresa = Pruvodce.pamet(this).getString("adresa", ADRESA);   // po zavření křížkem nebo telefonem se vrátí ke stejné trase
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.HARDWARE.contains("ranchu")) WebView.setWebContentsDebuggingEnabled(true);   // jen v emulátoru, kvůli zkoušce
        novaMapa();
        List<String> chci = new ArrayList<>();
        if (!smiPolohu()) { chci.add(Manifest.permission.ACCESS_FINE_LOCATION); chci.add(Manifest.permission.ACCESS_COARSE_LOCATION); }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) chci.add(Manifest.permission.POST_NOTIFICATIONS);
        if (chci.isEmpty()) spust(); else requestPermissions(chci.toArray(new String[0]), 1);
    }

    private void novaMapa() {
        web = new WebView(this);
        web.setBackgroundColor(0xff12161c);
        WebSettings n = web.getSettings();
        n.setJavaScriptEnabled(true);
        n.setDomStorageEnabled(true);
        n.setGeolocationEnabled(true);
        n.setAllowFileAccess(false);
        n.setAllowContentAccess(false);
        n.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                Uri u = r.getUrl();
                String h = String.valueOf(u.getHost());
                if (jeNase(u) || h.equals("login.microsoftonline.com") || h.equals("login.live.com")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (RuntimeException e) { /* není v čem otevřít */ }
                return true;
            }
            @Override public void onReceivedError(WebView v, android.webkit.WebResourceRequest r, android.webkit.WebResourceError e) {
                if (!r.isForMainFrame() || !jeNase(r.getUrl())) return;
                nenacteno = true; v.postDelayed(Mapa.this::znovu, 4000);
            }
            /** Když telefonu dojde paměť (třeba při startu hry), smí ukončit vykreslování mapy. Bez tohohle by se zavřela celá aplikace. */
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                if (v != web) return true;
                String u = v.getUrl(); if (u != null && jeNase(Uri.parse(u))) adresa = u;
                nase = false; web = null;
                ((ViewGroup) v.getParent()).removeView(v); v.destroy();
                novaMapa(); nenacteno = true;
                if (vidno) web.postDelayed(Mapa.this::znovu, 700); else web.onPause();
                return true;
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap b) { nase = jeNase(Uri.parse(url)); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String puvod, GeolocationPermissions.Callback c) {
                c.invoke(puvod, WEB.equals(Uri.parse(puvod).getHost()) && smiPolohu(), false);
            }
        });
        web.addJavascriptInterface(new Most(), "NavigaceApp");
        setContentView(web);
    }

    @Override public void onRequestPermissionsResult(int kod, String[] co, int[] jak) { if (web.getUrl() == null) spust(); }

    private void spust() {
        web.loadUrl(adresa);
        SharedPreferences p = Pruvodce.pamet(this);
        if (Settings.canDrawOverlays(this) || p.getBoolean("ptal", false)) return;
        p.edit().putBoolean("ptal", true).apply();
        new AlertDialog.Builder(this).setTitle("Okénko přes ostatní aplikace?")
            .setMessage("Když mapu schováš, zůstane na displeji malé okénko s další zastávkou, směrem a vzdáleností. V dalším kroku u Navigace zapni povolení.")
            .setPositiveButton("Povolit", (d, i) -> povolOkenko()).setNegativeButton("Teď ne", (d, i) -> p.edit().putBoolean("okenko", false).apply()).show();
    }

    /** Poloha pro schovanou stránku, která si ji sama v tu chvíli nezjišťuje. Zpátky pošle trasu, jen když se na ní něco mění. */
    void poloha(android.location.Location l) {
        if (nase && web != null) web.evaluateJavascript("window.__poloha&&__poloha(" + l.getLatitude() + "," + l.getLongitude() + "," + l.getAccuracy() + ")", null);
    }

    private void povolOkenko() { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }

    private static boolean jeNase(Uri u) {
        return "https".equals(u.getScheme()) && WEB.equals(u.getHost()) && u.getPath() != null && u.getPath().startsWith(CESTA);
    }

    private boolean smiPolohu() { return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED; }

    @Override protected void onStart() { super.onStart(); ukaz(); }
    @Override protected void onResume() { super.onResume(); ukaz(); }

    private void ukaz() {
        if (vidno) return;
        vidno = true;
        SharedPreferences p = Pruvodce.pamet(this);
        if (p.contains("zavreno")) p.edit().putLong("pauza", p.getLong("pauza", 0) + Math.max(0, System.currentTimeMillis() - p.getLong("zavreno", 0))).remove("zavreno").apply();
        web.onResume();
        znovu();
        if (Pruvodce.ja != null) Pruvodce.ja.mapaVidet(true); else pruvodce();
    }

    /** Bez signálu při spuštění: jakmile internet naskočí, mapa se načte sama. */
    private void znovu() { if (nenacteno && vidno && !isDestroyed()) { nenacteno = false; web.loadUrl(adresa); } }

    /** Průvodce běží jen se spuštěnou trasou. */
    private void pruvodce() {
        if (Pruvodce.pamet(this).contains("zavreno")) return;   // právě se zavírá, nesmí se zase rozběhnout
        if (Pruvodce.ja != null && !Pruvodce.maTrasu(this)) Pruvodce.ja.konec();
        else if (smiPolohu()) Pruvodce.spust(this);
    }

    /** Na půl obrazovky je mapa vidět, i když se zrovna klepe do hry vedle: schová se, až opravdu zmizí. */
    @Override protected void onPause() { if (!isInMultiWindowMode()) schovej(); super.onPause(); }
    @Override protected void onStop() { schovej(); super.onStop(); }

    private void schovej() {
        if (!vidno) return;
        vidno = false;
        Pruvodce.pamet(this).edit().putString("adresa", kdeJe()).apply();
        if (Pruvodce.ja != null) Pruvodce.ja.mapaVidet(false); else pruvodce();
        web.onPause();
        hlidac.removeCallbacksAndMessages(null);
        hlidac.postDelayed(() -> zkontrolujOkenko(3), 1200);
    }

    private final Handler hlidac = new Handler(Looper.getMainLooper());
    /** Po schování musí být okénko vidět. Když není, zkusí se znovu a důvod si aplikace zapamatuje do Nastavení. */
    private void zkontrolujOkenko(int zbyva) {
        SharedPreferences p = Pruvodce.pamet(this);
        if (vidno || p.contains("zavreno") || !p.getBoolean("okenko", true) || !getSystemService(PowerManager.class).isInteractive()) return;
        boolean trasa = Pruvodce.maTrasu(this), smi = Settings.canDrawOverlays(this);
        if (trasa && smi && Pruvodce.ja != null && Pruvodce.ja.okenkoVidet()) { p.edit().remove("okenkoProc").apply(); return; }
        String proc = !trasa ? "trasa nebyla spuštěná" : !smi ? "chybí povolení ukazovat se přes ostatní aplikace" : !smiPolohu() ? "chybí povolení k poloze" : Pruvodce.ja == null ? "telefon nepustil průvodce na pozadí" : "telefon okénko nevykreslil";
        p.edit().putString("okenkoProc", new SimpleDateFormat("d. M. H:mm", Locale.ROOT).format(new Date()) + ", " + proc).apply();
        if (!trasa || !smi || zbyva == 0) return;
        if (Pruvodce.ja != null) { Pruvodce.ja.mapaVidet(true); Pruvodce.ja.mapaVidet(false); } else pruvodce();
        hlidac.postDelayed(() -> zkontrolujOkenko(zbyva - 1), 2000);
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("adresa", kdeJe());
    }

    private String kdeJe() { String u = web.getUrl(); return u != null && jeNase(Uri.parse(u)) ? u : adresa; }

    @Override protected void onDestroy() { if (ja == this) ja = null; hlidac.removeCallbacksAndMessages(null); web.destroy(); super.onDestroy(); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else if (!isInMultiWindowMode()) moveTaskToBack(true); }   // na půl obrazovky by tím navigace zmizela

    /** Tohle vidí stránka jako window.NavigaceApp. */
    private class Most {
        private SharedPreferences pamet() { return Pruvodce.pamet(Mapa.this); }
        @JavascriptInterface public void trasa(String json) { if (!nase) return; pamet().edit().putString("trasa", json).apply(); runOnUiThread(() -> { pruvodce(); if (Pruvodce.ja != null) Pruvodce.ja.novaTrasa(); }); }
        /** Otevřelo mapu plus v okénku? */
        @JavascriptInterface public boolean pridat() {
            if (!nase || !pamet().getBoolean("pridat", false)) return false;
            pamet().edit().remove("pridat").apply(); return true;
        }
        @JavascriptInterface public void oprava(double o) { if (nase && Math.abs(o) < 3600) Smer.oprava = (float) (o % 360); }
        /** Má displej při otevřené mapě svítit pořád, nebo zhasnout jako jindy? */
        @JavascriptInterface public void displej(boolean sviti) {
            if (!nase) return;
            runOnUiThread(() -> { if (sviti) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); });
        }
        @JavascriptInterface public String hotove() {
            if (!nase) return "[]";
            synchronized (Pruvodce.class) {
                String s = pamet().getString("hotove", "[]");
                pamet().edit().remove("hotove").apply();
                return s;
            }
        }
        @JavascriptInterface public String stopa() { return nase ? Pruvodce.vezmiStopu(Mapa.this) : "[]"; }
        /** Ukončil někdo trasu tlačítkem v oznámení? */
        @JavascriptInterface public boolean ukonceno() {
            if (!nase || !pamet().getBoolean("ukonceno", false)) return false;
            pamet().edit().remove("ukonceno").apply(); return true;
        }
        /** Kolik milisekund byla navigace zavřená křížkem; do času trasy se nepočítají. */
        @JavascriptInterface public double pauza() {
            if (!nase) return 0;
            long m = pamet().getLong("pauza", 0);
            pamet().edit().remove("pauza").apply(); return m;
        }
        /** Kdy a proč se okénko po schování mapy neukázalo; prázdné = naposledy bylo v pořádku. */
        @JavascriptInterface public String okenkoProc() { return nase ? pamet().getString("okenkoProc", "") : ""; }
        @JavascriptInterface public boolean okenkoStav() { return Okenko.chce(Mapa.this); }
        /** Kdy a proč se aplikace naposledy zavřela, aniž by to někdo chtěl; prázdné = nic takového. */
        @JavascriptInterface public String vypnuti() {
            if (!nase || Build.VERSION.SDK_INT < 30) return "";
            for (ApplicationExitInfo i : getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(getPackageName(), 0, 12)) {
                if (!getPackageName().equals(i.getProcessName())) continue;
                int d = i.getReason();
                String proc = d == ApplicationExitInfo.REASON_LOW_MEMORY ? "telefonu došla paměť" : d == ApplicationExitInfo.REASON_CRASH || d == ApplicationExitInfo.REASON_CRASH_NATIVE ? "chyba v aplikaci"
                    : d == ApplicationExitInfo.REASON_ANR ? "aplikace přestala odpovídat" : d == ApplicationExitInfo.REASON_SIGNALED || d == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE ? "ukončil ji telefon"
                    : d == ApplicationExitInfo.REASON_DEPENDENCY_DIED ? "telefon restartoval službu, na které závisí" : null;
                if (proc != null) return new SimpleDateFormat("d. M. H:mm", Locale.ROOT).format(new Date(i.getTimestamp())) + ", " + proc;
            }
            return "";
        }
        @JavascriptInterface public void okenko(boolean ano) {
            if (!nase) return;
            pamet().edit().putBoolean("okenko", ano).apply();
            if (ano && !Settings.canDrawOverlays(Mapa.this)) runOnUiThread(Mapa.this::povolOkenko);
        }
        /** Kdy se v okénku rozbalí mapka se zastávkami kolem: sam (když je jich víc), porad, klepnuti. */
        @JavascriptInterface public void vyrez(String kdy) { if (nase) pamet().edit().putString("vyrez", kdy).apply(); }
        @JavascriptInterface public String vyrezStav() { return pamet().getString("vyrez", "sam"); }
        /** Číslo verze; stránka podle něj pozná, že vyšla novější. */
        @JavascriptInterface public int verze() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (android.content.pm.PackageManager.NameNotFoundException e) { return 0; }
        }
        /** Otisk uložené sítě ulic; stránka ji pošle, jen když je jiná. */
        @JavascriptInterface public String uliceStav() { return Ulice.soubor(Mapa.this).exists() ? pamet().getString("ulice", "") : ""; }
        @JavascriptInterface public void ulice(String otisk, String data) {
            if (!nase || data.length() > 5000000) return;
            File cil = Ulice.soubor(Mapa.this), novy = new File(cil.getPath() + ".nove");   // přerušený zápis nesmí nechat půlku
            try (FileOutputStream o = new FileOutputStream(novy)) { o.write(data.getBytes("UTF-8")); } catch (IOException e) { return; }
            if (novy.renameTo(cil)) pamet().edit().putString("ulice", otisk).apply();
        }
        /** Tlačítko v Nastavení: schová mapu a okénko zapne, i když bylo vypnuté. */
        @JavascriptInterface public void schovat() {
            if (!nase) return;
            pamet().edit().putBoolean("okenko", true).apply();
            runOnUiThread(() -> { if (Settings.canDrawOverlays(Mapa.this)) moveTaskToBack(true); else povolOkenko(); });
        }
        @JavascriptInterface public void obrazek(String klic, String data) {
            if (!nase || data.length() > 500000 || !data.startsWith("data:image/png;base64,")) return;
            try (FileOutputStream o = new FileOutputStream(Pruvodce.soubor(Mapa.this, klic))) { o.write(Base64.decode(data.substring(22), Base64.DEFAULT)); }
            catch (IOException | IllegalArgumentException e) { Pruvodce.soubor(Mapa.this, klic).delete(); }
        }
        @JavascriptInterface public String schranka() {
            if (!nase) return "";
            ClipData d = getSystemService(ClipboardManager.class).getPrimaryClip();
            return d == null || d.getItemCount() == 0 ? "" : String.valueOf(d.getItemAt(0).coerceToText(Mapa.this));
        }
    }
}
