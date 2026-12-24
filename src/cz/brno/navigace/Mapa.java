package cz.brno.navigace;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.util.ArrayList;
import java.util.List;

/** Okno s mapou. Mapa sama je stránka navigace; aplikace k ní přidává oznámení na pozadí. */
public class Mapa extends Activity {
    static final String WEB = "lukas-riha.github.io";
    static final String CESTA = "/pokemon-go-app/";
    static final String ADRESA = "https://" + WEB + CESTA + "navigace-3d/#dnes";
    static volatile boolean vidno;
    private WebView web;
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
        if (chci.isEmpty()) web.loadUrl(ADRESA); else requestPermissions(chci.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int kod, String[] co, int[] jak) { if (web.getUrl() == null) web.loadUrl(ADRESA); }

    private static boolean jeNase(Uri u) {
        return "https".equals(u.getScheme()) && WEB.equals(u.getHost()) && u.getPath() != null && u.getPath().startsWith(CESTA);
    }

    private boolean smiPolohu() { return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED; }

    @Override protected void onResume() {
        super.onResume();
        vidno = true;
        web.onResume();
        if (Pruvodce.bezi) startService(new Intent(this, Pruvodce.class).setAction(Pruvodce.KONEC));
    }

    /** Službu s polohou smí Android spustit jen dokud je okno ještě vidět, proto už tady. */
    @Override protected void onPause() {
        vidno = false;
        if (!isFinishing() && smiPolohu() && Pruvodce.maTrasu(this)) { Pruvodce.bezi = true; startForegroundService(new Intent(this, Pruvodce.class)); }
        web.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else moveTaskToBack(true); }

    /** Tohle vidí stránka jako window.NavigaceApp. */
    private class Most {
        private SharedPreferences pamet() { return Pruvodce.pamet(Mapa.this); }
        @JavascriptInterface public void trasa(String json) { if (nase) pamet().edit().putString("trasa", json).apply(); }
        @JavascriptInterface public String hotove() { return vyber("hotove"); }
        @JavascriptInterface public String stopa() { return vyber("stopa"); }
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
