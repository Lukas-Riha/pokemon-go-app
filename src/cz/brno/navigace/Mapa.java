package cz.brno.navigace;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Okno s mapou. Mapa sama je stránka navigace; aplikace k ní přidává oznámení na pozadí. */
public class Mapa extends Activity {
    static final String WEB = "lukas-riha.github.io";
    static final String CESTA = "/pokemon-go-app/";
    static final String ADRESA = "https://" + WEB + CESTA + "navigace/#dnes";
    static volatile boolean vidno;
    private WebView web;
    private boolean nenacteno;             // stránka nešla stáhnout, zkouší se znovu
    private volatile boolean nase;          // most do aplikace smí používat jen naše stránka

    @Override protected void onCreate(Bundle stav) {
        super.onCreate(stav);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.HARDWARE.contains("ranchu")) WebView.setWebContentsDebuggingEnabled(true);   // jen v emulátoru, kvůli zkoušce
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
            @Override public void onPageStarted(WebView v, String url, Bitmap b) { nase = jeNase(Uri.parse(url)); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String puvod, GeolocationPermissions.Callback c) {
                c.invoke(puvod, WEB.equals(Uri.parse(puvod).getHost()) && smiPolohu(), false);
            }
        });
        web.addJavascriptInterface(new Most(), "NavigaceApp");
        setContentView(web);

        List<String> chci = new ArrayList<>();
        if (!smiPolohu()) { chci.add(Manifest.permission.ACCESS_FINE_LOCATION); chci.add(Manifest.permission.ACCESS_COARSE_LOCATION); }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) chci.add(Manifest.permission.POST_NOTIFICATIONS);
        if (chci.isEmpty()) spust(); else requestPermissions(chci.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int kod, String[] co, int[] jak) { if (web.getUrl() == null) spust(); }

    private void spust() {
        web.loadUrl(ADRESA);
        SharedPreferences p = Pruvodce.pamet(this);
        if (Settings.canDrawOverlays(this) || p.getBoolean("ptal", false)) return;
        p.edit().putBoolean("ptal", true).apply();
        new AlertDialog.Builder(this).setTitle("Okénko přes ostatní aplikace?")
            .setMessage("Když mapu schováš, zůstane na displeji malé okénko s další zastávkou, směrem a vzdáleností. V dalším kroku u Navigace zapni povolení.")
            .setPositiveButton("Povolit", (d, i) -> povolOkenko()).setNegativeButton("Teď ne", (d, i) -> p.edit().putBoolean("okenko", false).apply()).show();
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
        web.onResume();
        znovu();
        if (Pruvodce.ja != null) Pruvodce.ja.mapaVidet(true); else pruvodce();
    }

    /** Bez signálu při spuštění: jakmile internet naskočí, mapa se načte sama. */
    private void znovu() { if (nenacteno && vidno && !isDestroyed()) { nenacteno = false; web.loadUrl(ADRESA); } }

    private void pruvodce() { if (vidno && smiPolohu()) Pruvodce.spust(this); }

    /** Na půl obrazovky je mapa vidět, i když se zrovna klepe do hry vedle: schová se, až opravdu zmizí. */
    @Override protected void onPause() { if (!isInMultiWindowMode()) schovej(); super.onPause(); }
    @Override protected void onStop() { schovej(); super.onStop(); }

    private void schovej() {
        if (!vidno) return;
        vidno = false;
        if (Pruvodce.ja != null) Pruvodce.ja.mapaVidet(false);
        web.onPause();
    }

    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else moveTaskToBack(true); }

    /** Tohle vidí stránka jako window.NavigaceApp. */
    private class Most {
        private SharedPreferences pamet() { return Pruvodce.pamet(Mapa.this); }
        @JavascriptInterface public void trasa(String json) { if (!nase) return; pamet().edit().putString("trasa", json).apply(); runOnUiThread(Mapa.this::pruvodce); }
        @JavascriptInterface public void oprava(double o) { if (nase && Math.abs(o) < 3600) Smer.oprava = (float) (o % 360); }
        @JavascriptInterface public String hotove() { return vyber("hotove"); }
        @JavascriptInterface public String stopa() { return vyber("stopa"); }
        @JavascriptInterface public boolean okenkoStav() { return Okenko.chce(Mapa.this); }
        @JavascriptInterface public void okenko(boolean ano) {
            if (!nase) return;
            pamet().edit().putBoolean("okenko", ano).apply();
            if (ano && !Settings.canDrawOverlays(Mapa.this)) runOnUiThread(Mapa.this::povolOkenko);
        }
        @JavascriptInterface public void obrazek(String klic, String data) {
            if (!nase || data.length() > 500000 || !data.startsWith("data:image/png;base64,")) return;
            try (FileOutputStream o = new FileOutputStream(Pruvodce.soubor(Mapa.this, klic))) { o.write(Base64.decode(data.substring(22), Base64.DEFAULT)); }
            catch (IOException | IllegalArgumentException e) { Pruvodce.soubor(Mapa.this, klic).delete(); }
        }
        private String vyber(String klic) {
            if (!nase) return "[]";
            String s = pamet().getString(klic, "[]");
            pamet().edit().remove(klic).apply();
            return s;
        }
        @JavascriptInterface public String schranka() {
            if (!nase) return "";
            ClipData d = getSystemService(ClipboardManager.class).getPrimaryClip();
            return d == null || d.getItemCount() == 0 ? "" : String.valueOf(d.getItemAt(0).coerceToText(Mapa.this));
        }
    }
}
