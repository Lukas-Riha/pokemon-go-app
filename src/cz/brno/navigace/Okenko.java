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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Malé okénko přes ostatní aplikace: co je další, kterým směrem a jak daleko. V dosahu se zvětší a nabídne Hotovo. */
class Okenko {
    private static final int PODKLAD = 0xF2172B36, HRANA = 0xFF4E8B7C, SVETLA = 0xFF97F0D0;
    private final Context c;
    private final WindowManager wm;
    private final WindowManager.LayoutParams p;
    private final LinearLayout koren, texty;
    private final ImageView ikona, sipka;
    private final TextView dalka, nazev, hotovo;
    private boolean velke, pridano;
    private float mira = 1;
    private ValueAnimator zmena;

    static boolean chce(Context c) { return Pruvodce.pamet(c).getBoolean("okenko", true) && Settings.canDrawOverlays(c); }

    @SuppressLint("ClickableViewAccessibility")
    Okenko(Context c, Bitmap obrSipky, Runnable poHotovo) {
        this.c = c;
        wm = c.getSystemService(WindowManager.class);
        koren = new LinearLayout(c); koren.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(); g.setColor(PODKLAD); g.setCornerRadius(dp(22)); g.setStroke(dp(1), HRANA); koren.setBackground(g);
        LinearLayout radek = new LinearLayout(c); radek.setGravity(Gravity.CENTER_VERTICAL);
        ikona = new ImageView(c); sipka = new ImageView(c); sipka.setImageBitmap(obrSipky);
        texty = new LinearLayout(c); texty.setOrientation(LinearLayout.VERTICAL);
        dalka = text(0xFFFFFFFF, true); nazev = text(0xFFC3D6D6, false); nazev.setMaxWidth(dp(150)); nazev.setEllipsize(TextUtils.TruncateAt.END);
        texty.addView(dalka); texty.addView(nazev);
        radek.addView(ikona); radek.addView(texty); radek.addView(sipka);
        hotovo = text(0xFF052E2A, true); hotovo.setText("✓  Hotovo"); hotovo.setGravity(Gravity.CENTER); hotovo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        GradientDrawable z = new GradientDrawable(); z.setColor(SVETLA); z.setCornerRadius(dp(14)); hotovo.setBackground(z);
        hotovo.setOnClickListener(v -> poHotovo.run());
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)); hl.topMargin = dp(8);
        koren.addView(radek); koren.addView(hotovo, hl);
        p = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT; p.setTitle("NavigaceOkenko");
        p.x = Pruvodce.pamet(c).getInt("okenkoX", dp(10)); p.y = Pruvodce.pamet(c).getInt("okenkoY", dp(120));
        koren.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0; int px, py; boolean tah;
            @Override public boolean onTouch(View v, MotionEvent e) {
                float dx = e.getRawX() - x0, dy = e.getRawY() - y0;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: x0 = e.getRawX(); y0 = e.getRawY(); px = p.x; py = p.y; tah = false; break;
                    case MotionEvent.ACTION_MOVE:
                        if (!tah && Math.hypot(dx, dy) > ViewConfiguration.get(c).getScaledTouchSlop()) tah = true;
                        if (tah) { p.x = px + (int) dx; p.y = py + (int) dy; srovnej(); }
                        break;
                    case MotionEvent.ACTION_UP:
                        if (tah) Pruvodce.pamet(c).edit().putInt("okenkoX", p.x).putInt("okenkoY", p.y).apply();
                        else if (e.getEventTime() - e.getDownTime() < 400) c.startActivity(new Intent(c, Mapa.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                        break;
                    default: break;
                }
                return true;
            }
        });
        koren.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) koren.post(this::srovnej); });
        rozmery();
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
        LinearLayout.LayoutParams i = new LinearLayout.LayoutParams(dp(42 * mira), dp(42 * mira)); ikona.setLayoutParams(i);
        LinearLayout.LayoutParams s = new LinearLayout.LayoutParams(dp(34 * mira), dp(34 * mira)); s.leftMargin = dp(10); sipka.setLayoutParams(s);
        LinearLayout.LayoutParams t = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); t.leftMargin = dp(6); texty.setLayoutParams(t);
        dalka.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18 * mira); nazev.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12 * mira);
        int o = dp(7 * mira); koren.setPadding(o, o, o + dp(3), o);
    }

    private void zvetsi(boolean ano) {
        if (velke == ano && pridano) return;
        velke = ano; hotovo.setVisibility(ano ? View.VISIBLE : View.GONE);
        if (zmena != null) zmena.cancel();
        zmena = ValueAnimator.ofFloat(mira, ano ? 1.35f : 1f).setDuration(260);
        zmena.addUpdateListener(a -> { mira = (float) a.getAnimatedValue(); rozmery(); });
        zmena.start();
    }

    /** uhel: kam jít vzhledem k telefonu, NaN = nevím */
    void nastav(Bitmap obr, String jmeno, String metry, float uhel, boolean blizko) {
        if (obr == null) ikona.setVisibility(View.GONE); else { ikona.setVisibility(View.VISIBLE); ikona.setImageBitmap(obr); }
        if (!TextUtils.equals(nazev.getText(), jmeno)) nazev.setText(jmeno);
        if (!TextUtils.equals(dalka.getText(), metry)) dalka.setText(metry);
        sipka.setVisibility(Float.isNaN(uhel) ? View.INVISIBLE : View.VISIBLE);
        if (!Float.isNaN(uhel)) sipka.setRotation(uhel);
        zvetsi(blizko);
        if (!pridano) { wm.addView(koren, p); pridano = true; }
    }

    void schovej() { if (zmena != null) zmena.cancel(); if (pridano) wm.removeView(koren); pridano = false; }
}
