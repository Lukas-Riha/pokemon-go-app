package cz.brno.navigace;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Malé okénko přes ostatní aplikace: kam se jde, jak daleko a co přijde potom. Šířku má stálou, rozbaluje se jen dolů: samo o mapku a seznam, když je kolem víc zastávek, klepnutím i o Hotovo a plus; dalším klepnutím otevře mapu, přetažením dolů na křížek se navigace zavře. */
class Okenko {
    private static final int PODKLAD = 0xF2172B36, HRANA = 0xFF4E8B7C, SVETLA = 0xFF97F0D0, CERVENA = 0xFFD63A45;
    private final Context c;
    private final WindowManager wm;
    private final WindowManager.LayoutParams p;
    private static final int SIRKA = 156, RADKU = 5;
    private final LinearLayout koren;
    private final ImageView ikona, sipka;
    private final TextView dalka, nazev, cislo, postup;
    private final LinearLayout tlacitka;     // Hotovo a plus
    private final TextView hotovo, plus;
    private final Vyrez vyrez;
    private final FrameLayout mapka;         // výřez a na něm tlačítka + a −
    private final Radek pak;                 // zavřené okénko: jedna další zastávka
    private final Radek[] dalsi = new Radek[RADKU];
    private final GradientDrawable ram;
    private final Runnable sbal = () -> zvetsi(false);
    private boolean velke, pridano;
    private int domaX, domaY;                // kam okénko patří; rozbalené se u kraje displeje posune a pak se sem vrátí
    private Udaje udaje;
    private Boolean sviti;
    private final FrameLayout krizek;        // cíl pro zavření, vidět je jen při přetahování
    private final TextView kolecko;
    private boolean krizekPridan, nadKrizkem;

    /** Co se má ukázat. uhel: kam jít vzhledem k telefonu, NaN = nevím */
    static class Udaje {
        Bitmap obr; String kratce, metry, postup; float uhel; boolean blizko;
        boolean ceka;                        // žádná další zastávka, trasa ale běží: nabídne se přidání bodu
        Vyrez.Bod potom;                     // null = tahle je poslední
        boolean rozbal, vimKde;              // má se mapka ukázat sama; je známá poloha
        List<Vyrez.Bod> body; List<float[]> cary; float smer, dosah, uliceX, uliceY; float[] ulice;   // první z bodů je ta, ke které se jde
    }

    /** Řádek „číslo, ikonka, jméno, o kolik dál“. */
    private class Radek {
        final LinearLayout v = new LinearLayout(c); final TextView cislo = text(SVETLA, true), jm = text(0xFFDCE9E9, false), kus = text(0xFF9DB6B6, false); final ImageView obr = new ImageView(c);
        Radek() {
            v.setGravity(Gravity.CENTER_VERTICAL); jm.setEllipsize(TextUtils.TruncateAt.END); cislo.setText("pak");
            for (TextView x : new TextView[]{cislo, jm, kus}) x.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            v.addView(cislo); v.addView(obr, rozmer(16, 16, 4)); LinearLayout.LayoutParams l = rozmer(0, 0, 4); l.width = 0; l.height = LinearLayout.LayoutParams.WRAP_CONTENT; l.weight = 1; v.addView(jm, l);
            LinearLayout.LayoutParams k = rozmer(0, 0, 4); k.width = k.height = LinearLayout.LayoutParams.WRAP_CONTENT; v.addView(kus, k);
            LinearLayout.LayoutParams o = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT); o.topMargin = dp(4); koren.addView(v, o);
        }
        void ukaz(Vyrez.Bod b) {
            v.setVisibility(b == null ? View.GONE : View.VISIBLE);
            if (b == null) return;
            obrazek(obr, b.obr); napis(jm, b.kratce); napis(kus, b.kus);
            if (this != pak) napis(cislo, b.cislo + "");
            if (cislo.getCurrentTextColor() != (b.mimo ? 0xFFFF8A8D : SVETLA)) { cislo.setTextColor(b.mimo ? 0xFFFF8A8D : SVETLA); kus.setTextColor(b.mimo ? 0xFFFF8A8D : 0xFF9DB6B6); }
        }
    }

    static boolean chce(Context c) { return Pruvodce.pamet(c).getBoolean("okenko", true) && Settings.canDrawOverlays(c); }

    @SuppressLint("ClickableViewAccessibility")
    Okenko(Context c, Bitmap obrSipky, Runnable poHotovo, Runnable poKonci, Runnable poPlus, Runnable poZavreni) {
        this.c = c;
        wm = c.getSystemService(WindowManager.class);
        koren = new LinearLayout(c); koren.setOrientation(LinearLayout.VERTICAL);
        ram = new GradientDrawable(); ram.setColor(PODKLAD); ram.setCornerRadius(dp(18)); koren.setBackground(ram); koren.setPadding(dp(7), dp(6), dp(7), dp(7));
        LinearLayout radek = new LinearLayout(c); radek.setGravity(Gravity.CENTER_VERTICAL);
        ikona = new ImageView(c); sipka = new ImageView(c); sipka.setImageBitmap(obrSipky);
        cislo = text(0xFF052E2A, true); cislo.setText("1"); cislo.setGravity(Gravity.CENTER); cislo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9);
        GradientDrawable kolo = new GradientDrawable(); kolo.setShape(GradientDrawable.OVAL); kolo.setColor(SVETLA); cislo.setBackground(kolo);
        FrameLayout sCislem = new FrameLayout(c); sCislem.addView(ikona); sCislem.addView(cislo, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.BOTTOM | Gravity.RIGHT));
        LinearLayout texty = new LinearLayout(c); texty.setOrientation(LinearLayout.VERTICAL);
        dalka = text(0xFFFFFFFF, true); dalka.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        nazev = text(0xFFC3D6D6, false); nazev.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11); nazev.setEllipsize(TextUtils.TruncateAt.END);
        texty.addView(dalka); texty.addView(nazev);
        LinearLayout.LayoutParams tl = rozmer(0, 0, 6); tl.width = 0; tl.height = LinearLayout.LayoutParams.WRAP_CONTENT; tl.weight = 1;
        radek.addView(sCislem, rozmer(30, 30, 0)); radek.addView(texty, tl); radek.addView(sipka, rozmer(26, 26, 4));
        koren.addView(radek);
        pak = new Radek();
        vyrez = new Vyrez(c);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(124)); vl.topMargin = dp(6);
        mapka = new FrameLayout(c); mapka.addView(vyrez); koren.addView(mapka, vl);
        tlacitko("+", 0, true); tlacitko("−", 32, false);
        for (int i = 0; i < RADKU; i++) dalsi[i] = new Radek();
        postup = text(0xFF9DB6B6, false); postup.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); pl.topMargin = dp(6); koren.addView(postup, pl);
        hotovo = text(0xFF052E2A, true); hotovo.setGravity(Gravity.CENTER); hotovo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        GradientDrawable z = new GradientDrawable(); z.setColor(SVETLA); z.setCornerRadius(dp(14)); hotovo.setBackground(z);
        hotovo.setOnClickListener(v -> { boolean konci = udaje.ceka; zvetsi(false); (konci ? poKonci : poHotovo).run(); });
        plus = text(0xFFFFFFFF, true); plus.setGravity(Gravity.CENTER); plus.setContentDescription("Přidat bod");
        GradientDrawable pz = new GradientDrawable(); pz.setColor(0xFF294754); pz.setStroke(dp(1), HRANA); pz.setCornerRadius(dp(14)); plus.setBackground(pz);
        plus.setOnClickListener(v -> { zvetsi(false); poPlus.run(); });
        tlacitka = new LinearLayout(c); LinearLayout.LayoutParams sh = rozmer(0, 46, 0); sh.width = 0; sh.weight = 1; tlacitka.addView(hotovo, sh); tlacitka.addView(plus, rozmer(44, 46, 6));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT); hl.topMargin = dp(6); koren.addView(tlacitka, hl);
        p = new WindowManager.LayoutParams(dp(SIRKA), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT; p.setTitle("NavigaceOkenko");
        domaX = p.x = Pruvodce.pamet(c).getInt("okenkoX", dp(10)); domaY = p.y = Pruvodce.pamet(c).getInt("okenkoY", dp(120));
        krizek = new FrameLayout(c); kolecko = text(0xFFFFFFFF, true); kolecko.setText("✕"); kolecko.setGravity(Gravity.CENTER); kolecko.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 26);
        krizek.addView(kolecko, new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER));
        koren.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0; int px, py; boolean tah;
            @Override public boolean onTouch(View v, MotionEvent e) {
                float dx = e.getRawX() - x0, dy = e.getRawY() - y0;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: x0 = e.getRawX(); y0 = e.getRawY(); px = p.x; py = p.y; tah = false; break;
                    case MotionEvent.ACTION_MOVE:
                        if (!tah && Math.hypot(dx, dy) > ViewConfiguration.get(c).getScaledTouchSlop()) { tah = true; ukazKrizek(); }
                        if (tah) { domaX = px + (int) dx; domaY = py + (int) dy; srovnej(); domaX = p.x; domaY = p.y; mirim(e.getRawX(), e.getRawY()); }
                        break;
                    case MotionEvent.ACTION_UP:
                        boolean zavrit = nadKrizkem;
                        schovejKrizek();
                        if (zavrit) koren.post(poZavreni);
                        else if (tah) Pruvodce.pamet(c).edit().putInt("okenkoX", domaX).putInt("okenkoY", domaY).apply();
                        else if (e.getEventTime() - e.getDownTime() >= 400) break;
                        else if (!velke) zvetsi(true);
                        else c.startActivity(new Intent(c, Mapa.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                        break;
                    case MotionEvent.ACTION_CANCEL: schovejKrizek(); break;
                    default: break;
                }
                return true;
            }
        });
        koren.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) koren.post(this::srovnej); });
    }

    /** Vidět je malé kolečko, klepnout jde i kousek vedle. */
    private void tlacitko(String znak, float odKraje, boolean ano) {
        FrameLayout f = new FrameLayout(c); TextView t = text(0xFFFFFFFF, true); t.setText(znak); t.setGravity(Gravity.CENTER); t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        GradientDrawable k = new GradientDrawable(); k.setShape(GradientDrawable.OVAL); k.setColor(0xD9294754); k.setStroke(dp(1), HRANA); t.setBackground(k);
        f.addView(t, new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(dp(32), dp(34), Gravity.TOP | Gravity.RIGHT); l.rightMargin = dp(odKraje); mapka.addView(f, l);
        f.setContentDescription(ano ? "Přiblížit" : "Oddálit");
        f.setOnClickListener(v -> { vyrez.pribliz(ano); if (velke) { koren.removeCallbacks(sbal); koren.postDelayed(sbal, 8000); } });
    }

    private void ukazKrizek() {
        if (krizekPridan) return;
        WindowManager.LayoutParams k = new WindowManager.LayoutParams(dp(100), dp(100), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        k.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; k.y = dp(36); k.setTitle("NavigaceKrizek");
        nadKrizkem = true; nad(false);
        wm.addView(krizek, k); krizekPridan = true;
    }
    private void schovejKrizek() {
        nadKrizkem = false;
        if (krizekPridan) wm.removeView(krizek);
        krizekPridan = false;
    }
    /** Rozhoduje prst, ne okénko: to je širší než křížek a zavřelo by se i při pouhém odložení dolů. */
    private void mirim(float x, float y) {
        if (!krizekPridan || krizek.getWidth() == 0) return;
        int[] kde = new int[2]; krizek.getLocationOnScreen(kde);
        nad(Math.hypot(x - kde[0] - krizek.getWidth() / 2f, y - kde[1] - krizek.getHeight() / 2f) < dp(62));
    }
    private void nad(boolean ano) {
        if (ano == nadKrizkem) return;
        nadKrizkem = ano;
        GradientDrawable k = new GradientDrawable(); k.setShape(GradientDrawable.OVAL); k.setColor(ano ? CERVENA : PODKLAD); k.setStroke(dp(2), ano ? 0xFFFFFFFF : HRANA);
        kolecko.setBackground(k); kolecko.setScaleX(ano ? 1.35f : 1); kolecko.setScaleY(ano ? 1.35f : 1);
        koren.setAlpha(ano ? .55f : 1);
        if (ano) koren.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private TextView text(int barva, boolean tucne) {
        TextView t = new TextView(c); t.setTextColor(barva); t.setSingleLine(true); t.setIncludeFontPadding(false);
        if (tucne) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private int dp(float x) { return Math.round(x * c.getResources().getDisplayMetrics().density); }

    /** Celé okénko zůstane na displeji, i když se rozbalí nebo otočíš telefon. */
    private void srovnej() {
        if (!pridano) return;
        DisplayMetrics d = c.getResources().getDisplayMetrics();
        p.x = Math.max(0, Math.min(domaX, d.widthPixels - koren.getWidth()));
        p.y = Math.max(0, Math.min(domaY, d.heightPixels - koren.getHeight()));
        wm.updateViewLayout(koren, p);
    }

    private LinearLayout.LayoutParams rozmer(float sirka, float vyska, float vlevo) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(dp(sirka), dp(vyska)); l.leftMargin = dp(vlevo); return l;
    }

    private void zvetsi(boolean ano) {
        koren.removeCallbacks(sbal);
        if (ano) koren.postDelayed(sbal, 8000);      // zapomenuté rozbalené okénko by překáželo ve hře
        if (velke == ano) return;
        velke = ano; ukaz();
    }

    private static void napis(TextView t, String s) { if (!TextUtils.equals(t.getText(), s)) t.setText(s); }
    private static void obrazek(ImageView v, Bitmap b) { if (b == null) v.setVisibility(View.GONE); else { v.setVisibility(View.VISIBLE); if (v.getTag() != b) { v.setTag(b); v.setImageBitmap(b); } } }   // stejný obrázek by se jen zbytečně překreslil

    private void ukaz() {
        boolean otevrene = velke || udaje.rozbal; int n = udaje.body.size();
        obrazek(ikona, udaje.obr); napis(nazev, udaje.kratce); napis(dalka, udaje.metry);
        cislo.setVisibility(otevrene && n > 1 ? View.VISIBLE : View.GONE);
        pak.ukaz(otevrene ? null : udaje.potom);
        mapka.setVisibility(otevrene && udaje.vimKde ? View.VISIBLE : View.GONE);
        if (otevrene && udaje.vimKde) vyrez.nastav(udaje.body, udaje.cary, udaje.smer, udaje.dosah, udaje.ulice, udaje.uliceX, udaje.uliceY);
        List<Vyrez.Bod> radky = new ArrayList<>(udaje.body.subList(Math.min(1, n), n));
        for (int i = radky.size() - 1; i >= 3 && radky.size() > RADKU; i--) if (!radky.get(i).mimo) radky.remove(i);   // co se nevejde, je aspoň v mapce; červené mají přednost
        for (int i = 0; i < RADKU; i++) dalsi[i].ukaz(otevrene && i < radky.size() ? radky.get(i) : null);
        napis(postup, udaje.postup); postup.setVisibility(velke ? View.VISIBLE : View.GONE);
        tlacitka.setVisibility(velke || udaje.ceka ? View.VISIBLE : View.GONE);
        boolean samo = udaje.ceka && !velke;   // malé okénko bez zastávky: plus přes celou šířku, ukončit jde až po zvětšení
        napis(hotovo, udaje.ceka ? "Ukončit" : "✓ Hotovo"); hotovo.setVisibility(samo ? View.GONE : View.VISIBLE);
        if (!TextUtils.equals(plus.getText(), samo ? "+ Přidat bod" : "+")) {
            plus.setText(samo ? "+ Přidat bod" : "+"); plus.setTextSize(TypedValue.COMPLEX_UNIT_DIP, samo ? 15 : 24);
            LinearLayout.LayoutParams l = rozmer(samo ? 0 : 44, 46, samo ? 0 : 6); l.weight = samo ? 1 : 0; plus.setLayoutParams(l);
        }
        sipka.setVisibility(Float.isNaN(udaje.uhel) ? View.INVISIBLE : View.VISIBLE);
        if (!Float.isNaN(udaje.uhel)) sipka.setRotation(udaje.uhel);
        if (sviti != null && sviti == udaje.blizko) return;
        sviti = udaje.blizko;                // v dosahu se jen rozsvítí
        ram.setStroke(dp(sviti ? 2 : 1), sviti ? SVETLA : HRANA); dalka.setTextColor(sviti ? SVETLA : 0xFFFFFFFF);
    }

    void nastav(Udaje u) {
        udaje = u; ukaz();
        if (!pridano) { wm.addView(koren, p); pridano = true; }
    }

    boolean videt() { return pridano && koren.isAttachedToWindow(); }

    void schovej() {
        koren.removeCallbacks(sbal);
        schovejKrizek();
        if (pridano) wm.removeView(koren);
        pridano = false;
    }
}
