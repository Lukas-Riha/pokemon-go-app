package cz.brno.navigace;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Síť ulic a cest, kterou předala mapa. Leží v telefonu, takže mapka v okénku nic nestahuje a jede i bez internetu. */
class Ulice {
    private static final int OKRUH = 550, POSUN = 80;   // metrů: co se bere kolem a po jaké chůzi se vybírá znovu
    private int[] uzly, hrany;                 // zeměpisná šířka a délka v miliontinách nad 49° a 16°; dvojice čísel uzlů
    private final File soubor;
    private long znam;                                  // kdy vznikl soubor, který už je načtený
    private double la0, lo0;
    private float[] cary;

    static File soubor(Context c) { return new File(c.getFilesDir(), "ulice.txt"); }

    Ulice(Context c) { soubor = soubor(c); }

    private void nacti(File f) {
        try (InputStream i = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream((int) f.length()); byte[] b = new byte[65536]; int n;
            while ((n = i.read(b)) > 0) o.write(b, 0, n);
            String[] p = o.toString("UTF-8").split("\\|");
            int[] u = cisla(p[0]), h = cisla(p[1]);
            for (int x : h) if (x < 0 || 2 * x + 1 >= u.length) return;
            synchronized (this) { hrany = h; uzly = u; cary = null; }
        } catch (IOException | RuntimeException e) { /* poškozený soubor: mapka bude jen bez ulic */ }
    }
    private static int[] cisla(String s) {
        String[] k = s.split(","); int[] r = new int[k.length];
        for (int i = 0; i < k.length; i++) r[i] = Integer.parseInt(k[i]);
        return r;
    }

    /** Úsečky kolem místa jako x1, y1, x2, y2 v metrech od bodu, který vrací stred(); null = ještě nic není. */
    synchronized float[] kolem(double la, double lo) {
        long kdy = soubor.lastModified();                // mapa ho může poslat až za běhu; čte se na pozadí, je to skoro megabajt
        if (kdy != znam) { znam = kdy; new Thread(() -> nacti(soubor)).start(); }
        int[] u = uzly, h = hrany;
        if (u == null) return null;
        if (cary != null && Pruvodce.metru(la, lo, la0, lo0) < POSUN) return cary;
        la0 = la; lo0 = lo;
        double kx = 111320 * Math.cos(Math.toRadians(la)) / 1e6, ky = 111320 / 1e6, sx = (lo - 16) * 1e6, sy = (la - 49) * 1e6;
        float[] r = new float[4096]; int n = 0;
        for (int i = 0; i + 1 < h.length; i += 2) {
            float x1 = (float) ((u[2 * h[i] + 1] - sx) * kx), y1 = (float) ((u[2 * h[i]] - sy) * ky);
            if (Math.abs(x1) > OKRUH || Math.abs(y1) > OKRUH) continue;
            if (n + 4 > r.length) r = java.util.Arrays.copyOf(r, n * 2);
            r[n++] = x1; r[n++] = y1; r[n++] = (float) ((u[2 * h[i + 1] + 1] - sx) * kx); r[n++] = (float) ((u[2 * h[i + 1]] - sy) * ky);
        }
        return cary = java.util.Arrays.copyOf(r, n);
    }
    double[] stred() { return new double[]{la0, lo0}; }
}
