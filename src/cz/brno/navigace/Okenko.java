package cz.brno.navigace;

import android.animation.ValueAnimator;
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

/** Malé okénko přes ostatní aplikace: kam se jde, jak daleko a co přijde potom. Klepnutím se zvětší a nabídne Hotovo, dalším klepnutím otevře mapu, přetažením dolů na křížek se navigace zavře. */
class Okenko {
    private static final int PODKLAD = 0xF2172B36, HRANA = 0xFF4E8B7C, SVETLA = 0xFF97F0D0, CERVENA = 0xFFD63A45;
    private final Context c;
    private final WindowManager wm;
    private final WindowManager.LayoutParams p;
    private final LinearLayout koren, texty, radekPotom;
    private final ImageView ikona, sipka, ikonaPotom;
    private final TextView dalka, nazev, pak, potom, postup, hotovo;
    private final GradientDrawable ram;
    private final Runnable sbal = () -> zvetsi(false);
    private boolean velke, pridano, pretazeno;
    private int maleX, maleY;                // kam se po zmenšení vrátit, když se velké kvůli okraji posunulo
    private Udaje udaje;
    private float mira = 1;
    private ValueAnimator zmena;
    private final FrameLayout krizek;        // cíl pro zavření, vidět je jen při přetahování
    private final TextView kolecko;
    private boolean krizekPridan, nadKrizkem;

    /** Co se má ukázat. uhel: kam jít vzhledem k telefonu, NaN = nevím */
    static class Udaje { Bitmap obr, obrPotom; String nazev, kratce, metry, potom, potomKratce, postup; float uhel; boolean blizko; }

    static boolean chce(Context c) { return Pruvodce.pamet(c).getBoolean("okenko", true) && Settings.canDrawOverlays(c); }

    @SuppressLint("ClickableViewAccessibility")
    Okenko(Context c, Bitmap obrSipky, Runnable poHotovo, Runnable poZavreni) {
        this.c = c;
        wm = c.getSystemService(WindowManager.class);
        koren = new LinearLayout(c); koren.setOrientation(LinearLayout.VERTICAL);
        ram = new GradientDrawable(); ram.setColor(PODKLAD); ram.setCornerRadius(dp(18)); koren.setBackground(ram);
        LinearLayout radek = new LinearLayout(c); radek.setGravity(Gravity.CENTER_VERTICAL);
        ikona = new ImageView(c); sipka = new ImageView(c); sipka.setImageBitmap(obrSipky);
        texty = new LinearLayout(c); texty.setOrientation(LinearLayout.VERTICAL);
        dalka = text(0xFFFFFFFF, true); nazev = text(0xFFC3D6D6, false); nazev.setEllipsize(TextUtils.TruncateAt.END);
        texty.addView(dalka); texty.addView(nazev);
        radek.addView(ikona); radek.addView(texty); radek.addView(sipka);
        radekPotom = new LinearLayout(c); radekPotom.setGravity(Gravity.CENTER_VERTICAL);
        pak = text(0xFF9DB6B6, false); pak.setText("pak"); ikonaPotom = new ImageView(c); potom = text(0xFFDCE9E9, false); potom.setEllipsize(TextUtils.TruncateAt.END);
        radekPotom.addView(pak); radekPotom.addView(ikonaPotom); radekPotom.addView(potom);
        postup = text(0xFF9DB6B6, false);
        hotovo = text(0xFF052E2A, true); hotovo.setText("✓  Hotovo"); hotovo.setGravity(Gravity.CENTER); hotovo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        GradientDrawable z = new GradientDrawable(); z.setColor(SVETLA); z.setCornerRadius(dp(14)); hotovo.setBackground(z);
        hotovo.setOnClickListener(v -> { zvetsi(false); poHotovo.run(); });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)); hl.topMargin = dp(8);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);   // šířku určuje nejdelší řádek, žádný se neořízne
        koren.addView(radek, rl); koren.addView(radekPotom); koren.addView(postup); koren.addView(hotovo, hl);
        p = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT; p.setTitle("NavigaceOkenko");
        p.x = Pruvodce.pamet(c).getInt("okenkoX", dp(10)); p.y = Pruvodce.pamet(c).getInt("okenkoY", dp(120));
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
                        if (tah) { pretazeno = true; p.x = px + (int) dx; p.y = py + (int) dy; srovnej(); mirim(e.getRawX(), e.getRawY()); }
                        break;
                    case MotionEvent.ACTION_UP:
                        boolean zavrit = nadKrizkem;
                        schovejKrizek();
                        if (zavrit) koren.post(poZavreni);
                        else if (tah) Pruvodce.pamet(c).edit().putInt("okenkoX", p.x).putInt("okenkoY", p.y).apply();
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
        rozmery();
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

    /** Celé okénko zůstane na displeji, i když se zvětší nebo otočíš telefon. */
    private void srovnej() {
        if (!pridano) return;
        DisplayMetrics d = c.getResources().getDisplayMetrics();
        p.x = Math.max(0, Math.min(p.x, d.widthPixels - koren.getWidth()));
        p.y = Math.max(0, Math.min(p.y, d.heightPixels - koren.getHeight()));
        wm.updateViewLayout(koren, p);
    }

    private void rozmery() {
        umisti(ikona, 30 * mira, 0); umisti(sipka, 26 * mira, 8); umisti(ikonaPotom, 16 * mira, 4);
        LinearLayout.LayoutParams t = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); t.leftMargin = dp(6); texty.setLayoutParams(t); texty.setMinimumWidth(dp(62 * mira)); potom.setPadding(dp(4), 0, 0, 0);
        dalka.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16 * mira); nazev.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11 * mira);
        for (TextView x : new TextView[]{pak, potom, postup}) x.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11 * mira);
        LinearLayout.LayoutParams r = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); r.topMargin = dp(4 * mira); radekPotom.setLayoutParams(r);
        LinearLayout.LayoutParams o = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); o.topMargin = dp(5); postup.setLayoutParams(o);
        int k = dp(6 * mira); koren.setPadding(k, k, k + dp(2), k);
    }
    private void umisti(ImageView v, float strana, float vlevo) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(dp(strana), dp(strana)); l.leftMargin = dp(vlevo); v.setLayoutParams(l);
    }

    private void zvetsi(boolean ano) {
        koren.removeCallbacks(sbal);
        if (ano) koren.postDelayed(sbal, 8000);      // zapomenuté velké okénko by překáželo ve hře
        if (velke == ano) return;
        if (ano) { maleX = p.x; maleY = p.y; pretazeno = false; } else if (!pretazeno) { p.x = maleX; p.y = maleY; }
        velke = ano; ukaz();
        if (zmena != null) zmena.cancel();
        zmena = ValueAnimator.ofFloat(mira, ano ? 1.3f : 1f).setDuration(200);
        zmena.addUpdateListener(a -> { mira = (float) a.getAnimatedValue(); rozmery(); });
        zmena.start();
        srovnej();
    }

    private static void napis(TextView t, String s) { if (!TextUtils.equals(t.getText(), s)) t.setText(s); }
    private static void obrazek(ImageView v, Bitmap b) { if (b == null) v.setVisibility(View.GONE); else { v.setVisibility(View.VISIBLE); v.setImageBitmap(b); } }

    private void ukaz() {
        obrazek(ikona, udaje.obr); obrazek(ikonaPotom, udaje.obrPotom);
        nazev.setMaxWidth(dp(velke ? 170 : 100)); potom.setMaxWidth(dp(velke ? 210 : 125));   // dlouhé vlastní jméno okénko neroztáhne
        napis(nazev, velke ? udaje.nazev : udaje.kratce); napis(dalka, udaje.metry);
        radekPotom.setVisibility(udaje.potom == null ? View.GONE : View.VISIBLE);
        if (udaje.potom != null) napis(potom, velke ? udaje.potom : udaje.potomKratce);
        napis(postup, udaje.postup); postup.setVisibility(velke ? View.VISIBLE : View.GONE);
        hotovo.setVisibility(velke ? View.VISIBLE : View.GONE);
        sipka.setVisibility(Float.isNaN(udaje.uhel) ? View.INVISIBLE : View.VISIBLE);
        if (!Float.isNaN(udaje.uhel)) sipka.setRotation(udaje.uhel);
        ram.setStroke(dp(udaje.blizko ? 2 : 1), udaje.blizko ? SVETLA : HRANA); dalka.setTextColor(udaje.blizko ? SVETLA : 0xFFFFFFFF);   // v dosahu se jen rozsvítí
    }

    void nastav(Udaje u) {
        udaje = u; ukaz();
        if (!pridano) { wm.addView(koren, p); pridano = true; }
    }

    boolean videt() { return pridano && koren.isAttachedToWindow(); }

    void schovej() {
        koren.removeCallbacks(sbal);
        schovejKrizek();
        if (zmena != null) zmena.cancel();
        if (pridano) wm.removeView(koren);
        pridano = false;
    }
}
