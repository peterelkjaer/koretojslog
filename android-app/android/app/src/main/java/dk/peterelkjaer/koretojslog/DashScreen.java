package dk.peterelkjaer.koretojslog;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.Locale;

/**
 * Ride Mode i Android Auto, design F "Adventure-TFT": statuslinje med lamper (intet ur fra 2.3.2; Android Auto viser sit eget), stor hastighed
 * med fartskala, felter med kilometertal, tur og rækkevidde og en servicebjælke i bunden.
 * Tegnes direkte på skærmen (navigationsapp-skabelon), så hastigheden opdateres live.
 */
public class DashScreen extends Screen implements SurfaceCallback, DefaultLifecycleObserver {
    // Farver fra design F
    static final int BG = Color.rgb(16, 20, 26), PANEL = Color.rgb(24, 30, 38), LINE = Color.rgb(37, 44, 54),
        SEG_OFF = Color.rgb(42, 49, 59), DIM = Color.rgb(167, 176, 188), TEXT = Color.rgb(241, 244, 248),
        ORANGE = Color.rgb(255, 122, 26), GREEN = Color.rgb(61, 220, 132), YELLOW = Color.rgb(245, 197, 24), RED = Color.rgb(255, 107, 95),
        GREEN_BG = Color.rgb(20, 48, 31), YELLOW_BG = Color.rgb(51, 41, 13), RED_BG = Color.rgb(58, 20, 20), LAMP_OFF = Color.rgb(27, 33, 42), ICON_OFF = Color.rgb(77, 87, 100);

    private Surface surface;
    private int width, height;
    private Rect visible;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() { @Override public void run() { draw(); handler.postDelayed(this, 1000); } };
    private FusedLocationProviderClient fused;
    private LocationCallback callback;
    private float speedKmh = -1;
    private long lastFix = 0;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface bold, semi;
    private final Rect tb = new Rect();

    public DashScreen(@NonNull CarContext carContext) {
        super(carContext);
        Typeface b = null, s = null;
        try { b = ResourcesCompat.getFont(carContext, R.font.chakra_petch_bold); s = ResourcesCompat.getFont(carContext, R.font.chakra_petch_semibold); } catch (Exception ignored) { }
        bold = b != null ? b : Typeface.DEFAULT_BOLD; semi = s != null ? s : Typeface.DEFAULT;
        getLifecycle().addObserver(this);
        carContext.getCarService(AppManager.class).setSurfaceCallback(this);
    }

    @NonNull @Override
    public Template onGetTemplate() {
        ActionStrip strip = new ActionStrip.Builder()
            .addAction(new Action.Builder().setTitle("Motorphile").setOnClickListener(this::draw).build())
            .build();
        return new NavigationTemplate.Builder().setActionStrip(strip).build();
    }

    @Override public void onCreate(@NonNull LifecycleOwner owner) { CarData.carScreen = true; startLocation(); handler.post(ticker); }
    @Override public void onDestroy(@NonNull LifecycleOwner owner) { CarData.carScreen = false; handler.removeCallbacks(ticker); stopLocation(); }

    private void startLocation() {
        fused = LocationServices.getFusedLocationProviderClient(getCarContext());
        LocationRequest req = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000).setMinUpdateIntervalMillis(500).build();
        callback = new LocationCallback() {
            @Override public void onLocationResult(@NonNull LocationResult r) {
                Location l = r.getLastLocation(); if (l == null) return;
                speedKmh = l.hasSpeed() ? l.getSpeed() * 3.6f : -1; lastFix = System.currentTimeMillis();
                if (lastLoc != null && (!l.hasAccuracy() || l.getAccuracy() < 30)) { float m = lastLoc.distanceTo(l); if (m < 200) sessionMeters += m; }
                lastLoc = l;
            }
        };
        try { fused.requestLocationUpdates(req, callback, Looper.getMainLooper()); } catch (SecurityException ignored) { }
    }

    private void stopLocation() { if (fused != null && callback != null) fused.removeLocationUpdates(callback); }

    // ---- SurfaceCallback ----
    @Override public void onSurfaceAvailable(@NonNull SurfaceContainer c) { surface = c.getSurface(); width = c.getWidth(); height = c.getHeight(); draw(); }
    @Override public void onSurfaceDestroyed(@NonNull SurfaceContainer c) { surface = null; }
    @Override public void onVisibleAreaChanged(@NonNull Rect r) { visible = new Rect(r); draw(); }
    @Override public void onStableAreaChanged(@NonNull Rect r) { }

    private int widest = 0;   // pr. forbindelse, så en anden skærm ikke forstyrrer
    private String lastArea = "";
    /** Skriver fladens mål i loggen, når de ændrer sig, så et forkert layout kan fejlsøges. */
    private void logArea(Rect v, int top) {
        String s = width + "×" + height + " synlig " + v.left + "," + v.top + "–" + v.right + "," + v.bottom + " top " + top;
        if (s.equals(lastArea)) return;
        lastArea = s; TripStore.logEvent(getCarContext(), "Android Auto-flade: " + s);
    }

    private void draw() {
        Surface s = surface;
        if (s == null || !s.isValid()) return;
        Canvas c;
        try { c = s.lockCanvas(null); } catch (Exception e) { return; }
        try { render(c); } finally { s.unlockCanvasAndPost(c); }
    }

    static String fmt(double v, int dec) {
        String f = String.format(Locale.ROOT, "%,." + dec + "f", v);
        return f.replace(',', 'X').replace('.', ',').replace('X', '.');
    }

    // ---- lyde: brugeren vælger selv lyden til hver lampe (gul/rød) i Indstillinger ----
    private Location lastLoc;
    private double sessionMeters = 0, alarmAt = -1;
    private int prevService = 0, prevFuel = 0;

    private void evaluateSounds(CarData.Dash d) {
        // Service: gul = én gang, rød = én gang og igen for hver 20 km
        if (d.service == 1 && prevService == 0) Sounds.play(getCarContext(), d.sndSvcY);
        if (d.service == 2) {
            if (prevService != 2 || (alarmAt >= 0 && sessionMeters - alarmAt >= 20_000)) {
                alarmAt = sessionMeters; Sounds.play(getCarContext(), d.sndSvcR);
            }
        } else alarmAt = -1;
        prevService = d.service;
        // Brændstof: én lyd, når lampen skifter til gul eller rød
        int f = Math.max(0, d.fuel);
        if (f > prevFuel) Sounds.play(getCarContext(), f == 2 ? d.sndFuelR : d.sndFuelY);
        prevFuel = f;
    }

    private static int lampColor(int level) { return level == 2 ? RED : level == 1 ? YELLOW : GREEN; }
    private static int lampBg(int level) { return level == 2 ? RED_BG : level == 1 ? YELLOW_BG : GREEN_BG; }

    private void render(Canvas c) {
        c.drawColor(BG);
        Rect v = visible != null && !visible.isEmpty() ? visible : new Rect(0, 0, width, height);
        // Den synlige flade starter under Android Autos knap ("Motorphile") øverst til højre, selvom knappen kun
        // dækker hjørnet og skjules efter lidt tid. Fra 2.3.1 bruges hele højden i fuld skærm.
        // Fra 2.5.0: i splitskærm er fladens top gemt bag kortets kant, så der rykkes ned (se DashLayout)
        widest = Math.max(widest, v.width());
        int top = DashLayout.top(width, height, v.left, v.top, v.right, v.bottom, widest);
        logArea(v, top);
        Rect a = new Rect(v.left, top, v.right, v.bottom);
        int aw = a.width(), ah = a.height();
        if (aw <= 0 || ah <= 0) return;
        CarData.Dash d = CarData.compute(getCarContext());
        final String lg = d.lang, un = d.units, kmh = L10n.miles(un) ? "mph" : L10n.t(lg, "kmh"), du = L10n.distUnit(un);
        evaluateSounds(d);
        float u = Math.min(ah / 480f, aw / 800f);           // én enhed = 1 px i designets 800×480
        float pad = 16 * u, L = a.left + pad, RT = a.right - pad, T = a.top + 12 * u, B = a.bottom - 12 * u;
        p.setStyle(Paint.Style.FILL);

        // ---- Statuslinje: lamper og ur til venstre ----
        float barH = 38 * u, lampW = 46 * u;
        RectF lamp = new RectF(L, T, L + lampW, T + barH);
        // Lampen lyser kun, når service kræver opmærksomhed (gul/rød); ellers er den slukket
        if (d.hasService && d.service >= 1) drawLamp(c, lamp, R.drawable.ic_service, lampColor(d.service), BG, u);
        else drawLamp(c, lamp, R.drawable.ic_service, LAMP_OFF, ICON_OFF, u);
        lamp.offset(lampW + 10 * u, 0);
        if (d.fuel >= 1) drawLamp(c, lamp, R.drawable.ic_fuel, lampColor(d.fuel), BG, u);
        else drawLamp(c, lamp, R.drawable.ic_fuel, LAMP_OFF, ICON_OFF, u);
        // Intet ur fra 2.3.2: Android Auto viser altid klokken selv
        float lineY = T + barH + 8 * u;
        p.setColor(LINE); p.setStrokeWidth(Math.max(1, u)); c.drawLine(L, lineY, RT, lineY, p);

        // ---- Servicebjælke i bunden ----
        float svcH = 50 * u;
        RectF svc = new RectF(L, B - svcH, RT, B);
        boolean svcOn = d.hasService && d.service >= 1;   // slukket (grå) når alt er OK
        int sc = svcOn ? lampColor(d.service) : DIM;
        p.setColor(svcOn ? lampBg(d.service) : PANEL); c.drawRoundRect(svc, 10 * u, 10 * u, p);
        String st = d.serviceText();
        p.setTypeface(bold); fit(st, 24 * u, svc.width() - 80 * u);
        float tw = p.measureText(st), isz = 26 * u, gx = svc.centerX() - (tw + isz + 12 * u) / 2;
        icon(c, R.drawable.ic_service, gx, svc.centerY() - isz / 2, isz, sc);
        p.setColor(sc); p.setTextAlign(Paint.Align.LEFT);
        c.drawText(st, gx + isz + 12 * u, svc.centerY() + p.getTextSize() * 0.36f, p);

        // ---- Hovedområdet ----
        float mt = lineY + 12 * u, mb = svc.top - 12 * u, mh = mb - mt;
        // Højre kolonne er bredere fra 2.3.1, så tallene kan blive store; hastigheden får lidt mindre plads
        float colW = aw * 0.46f;
        float colL = RT - colW;

        // Højre kolonne: kilometertal, tur, rækkevidde
        float gap = 10 * u, unitH = (mh - 2 * gap) / 3.25f;
        RectF b1 = new RectF(colL, mt, RT, mt + unitH), b2 = new RectF(colL, b1.bottom + gap, RT, b1.bottom + gap + unitH),
            b3 = new RectF(colL, b2.bottom + gap, RT, mb);
        valueBox(c, b1, L10n.t(lg, "odo"), d.odo >= 0 ? L10n.fmt(lg, Math.floor(L10n.dist(un, d.odo)), 0) : "–", du, ORANGE, TEXT, u);
        valueBox(c, b2, L10n.t(lg, "trip"), d.tripKm >= 0 ? L10n.fmt(lg, L10n.dist(un, d.tripKm), 1) : "–", du, ORANGE, TEXT, u);
        int fc = d.fuel >= 1 ? lampColor(d.fuel) : TEXT;
        drawRangeBox(c, b3, d, d.fuel >= 1 ? fc : ORANGE, fc, u);

        // Venstre: hastighed, km/t og fartskala
        // Fra 2.3.2: større mellemrum til højre kolonne, så "km/t" aldrig rører feltkanten
        float lL = L, lR = colL - 32 * u, lw = lR - lL;
        boolean fresh = System.currentTimeMillis() - lastFix < 5000 && speedKmh >= 0;
        int spd = fresh ? Math.round(speedKmh < 3 ? 0 : (float) L10n.dist(un, speedKmh)) : -1;
        String sp = spd >= 0 ? String.valueOf(spd) : "–";
        float scaleH = 20 * u, labelsH = 22 * u, below = 14 * u + scaleH + 8 * u + labelsH;
        p.setTypeface(bold);
        // Tallet fylder hele venstre side (højden), og skrumper kun, hvis bredden ikke slår til
        float S = (mh - below) / 0.76f;
        float unitW;
        { p.setTypeface(semi); p.setTextSize(28 * u); unitW = tw(kmh) + 12 * u; }
        // Vigtigt: skriftstørrelsen sættes EFTER målingen af "km/t" (før 2.3.0 blev tallet tegnet i km/t-størrelse)
        p.setTypeface(bold); p.setTextSize(S);
        // Fra 2.5.0: der er altid plads til tre cifre i fast bredde, så tallet hverken flytter sig eller skifter størrelse,
        // heller ikke over 200 km/t. Enheden har fast størrelse, så kun tallets del af bredden skaleres.
        float numW = numWidth("000");
        if (numW + unitW > lw) { S *= (lw - unitW) / numW; p.setTextSize(S); numW = numWidth("000"); }
        float blockH = S * 0.72f + below;
        if (blockH > mh) blockH = mh;
        float base = mt + (mh - blockH) / 2 + S * 0.72f;
        // Blokken centreres, men højre kant må aldrig gå forbi lR
        float gx2 = Math.min(lL + (lw - numW - unitW) / 2, lR - numW - unitW);
        p.setColor(TEXT);
        drawNum(c, sp, gx2 + numW - numWidth(sp), base);
        p.setTypeface(semi); p.setTextSize(28 * u); p.setColor(ORANGE); p.setTextAlign(Paint.Align.LEFT);
        c.drawText(kmh, gx2 + numW + 12 * u, base - 6 * u, p);
        // Fartskala 0–200 i 40 segmenter
        float sy = base + 14 * u; int n = 40; float sg = 3 * u, segW = (lw - sg * (n - 1)) / n;
        float smax = L10n.miles(un) ? 120f : 200f;  // fartskala 0–200 km/t eller 0–120 mph
        int lit = spd > 0 ? Math.min(n, Math.round(spd / smax * n)) : 0;
        for (int i = 0; i < n; i++) {
            p.setColor(i < lit ? ORANGE : LINE);
            float x = lL + i * (segW + sg);
            c.drawRect(x, sy, x + segW, sy + scaleH, p);
        }
        p.setTypeface(semi); p.setTextSize(16 * u); p.setColor(DIM);
        String[] lbl = L10n.miles(un) ? new String[] {"0", "30", "60", "90", "120"} : new String[] {"0", "50", "100", "150", "200"};
        for (int i = 0; i < 5; i++) {
            p.setTextAlign(i == 0 ? Paint.Align.LEFT : i == 4 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            c.drawText(lbl[i], lL + lw * i / 4f, sy + scaleH + 8 * u + 16 * u, p);
        }
    }

    private void valueBox(Canvas c, RectF b, String label, String value, String unit, int stripe, int valColor, float u) {
        p.setColor(PANEL); c.drawRoundRect(b, 10 * u, 10 * u, p);
        p.setColor(stripe); c.drawRect(b.left, b.top + 2 * u, b.left + 4 * u, b.bottom - 2 * u, p);
        float x = b.left + 16 * u, inner = b.width() - 36 * u;
        // Fra 2.3.1: tallet fylder feltet (ingen fast loftgrænse) og etiketten er større, så begge kan læses under kørsel
        float valS = (b.height() - 12 * u) * 0.66f;
        p.setTypeface(bold); p.setTextSize(valS);
        // Fra 2.3.2: tal og enhed måles samlet (det tegnede blæk, ikke kun bredden), og der er luft til kanten
        float vw = numWidth(value); p.setTypeface(semi); p.setTextSize(valS * 0.42f); float uw = tw(" " + unit);
        if (vw + uw > inner) { float k = inner / (vw + uw) * 0.97f; valS *= k; p.setTypeface(bold); p.setTextSize(valS); vw = numWidth(value); }
        float labS = Math.max(15 * u, Math.min(24 * u, valS * 0.36f));
        p.setTypeface(semi); p.setLetterSpacing(0.08f); fit(label, labS, inner); labS = p.getTextSize();
        float total = labS + 6 * u + valS * 0.75f, top = b.top + (b.height() - total) / 2;
        p.setColor(DIM); p.setTextAlign(Paint.Align.LEFT);
        c.drawText(label, x, top + labS * 0.8f, p); p.setLetterSpacing(0);
        float vy = top + labS + 6 * u + valS * 0.75f;
        p.setTypeface(bold); p.setTextSize(valS); p.setColor(valColor); drawNum(c, value, x, vy);
        p.setTypeface(semi); p.setTextSize(valS * 0.42f); p.setColor(DIM); c.drawText(" " + unit, x + vw, vy, p);
    }

    private void drawRangeBox(Canvas c, RectF b, CarData.Dash d, int stripe, int valColor, float u) {
        p.setColor(PANEL); c.drawRoundRect(b, 10 * u, 10 * u, p);
        p.setColor(stripe); c.drawRect(b.left, b.top + 2 * u, b.left + 4 * u, b.bottom - 2 * u, p);
        float x = b.left + 16 * u, r = b.right - 20 * u, inner = r - x;
        // Label øverst, tallet under og E–F-bjælken nederst (samme opbygning som de andre felter).
        // Fra 2.3.2: er rækkevidden ukendt, vises kun "–" uden enhed og uden bjælke, så det ikke ligner en tom tank.
        boolean known = d.range >= 0;
        float barH = known ? 16 * u : 0, gapV = known ? 10 * u : 0;
        String v = known ? L10n.fmt(d.lang, Math.round(L10n.dist(d.units, d.range) / 5.0) * 5, 0) : "–";
        String unit = known ? " " + L10n.distUnit(d.units) : "";
        float valS = (b.height() - barH - gapV - 12 * u) * 0.62f;
        p.setTypeface(bold); p.setTextSize(valS);
        float vw = numWidth(v); p.setTypeface(semi); p.setTextSize(valS * 0.42f); float uw = unit.isEmpty() ? 0 : tw(unit);
        if (vw + uw > inner) { float k = inner / (vw + uw) * 0.97f; valS *= k; p.setTypeface(bold); p.setTextSize(valS); vw = numWidth(v); }
        float labS = Math.max(15 * u, Math.min(24 * u, valS * 0.36f));
        String rl = L10n.t(d.lang, "range");
        p.setTypeface(semi); p.setLetterSpacing(0.08f); fit(rl, labS, inner); labS = p.getTextSize();
        float total = labS + 6 * u + valS * 0.75f + gapV + barH, top = b.top + (b.height() - total) / 2;
        p.setColor(DIM); p.setTextAlign(Paint.Align.LEFT);
        c.drawText(rl, x, top + labS * 0.8f, p); p.setLetterSpacing(0);
        float vy = top + labS + 6 * u + valS * 0.75f;
        p.setTypeface(bold); p.setTextSize(valS); p.setColor(valColor); drawNum(c, v, x, vy);
        if (!known) return;
        p.setTypeface(semi); p.setTextSize(valS * 0.42f); p.setColor(DIM); c.drawText(unit, x + vw, vy, p);
        // E [10 segmenter] F
        float sy = vy + gapV;
        p.setTypeface(semi); p.setTextSize(18 * u); p.setColor(DIM); p.setTextAlign(Paint.Align.LEFT);
        c.drawText("E", x, sy + barH * 0.85f, p);
        float ew = p.measureText("E") + 6 * u; p.setTextAlign(Paint.Align.RIGHT); c.drawText("F", r, sy + barH * 0.85f, p);
        float fw = p.measureText("F") + 6 * u;
        int n = 10; float sg = 3 * u, sx = x + ew, sw = (r - fw - sx - sg * (n - 1)) / n;
        int lit = 0;
        if (d.range >= 0) {
            double full = d.fullRange > 0 ? d.fullRange : Math.max(d.range, 1);
            lit = (int) Math.ceil(Math.min(1, d.range / full) * n);
            if (d.range > 0) lit = Math.max(1, lit);
        }
        int on = d.fuel >= 1 ? lampColor(d.fuel) : TEXT;
        for (int i = 0; i < n; i++) { p.setColor(i < lit ? on : SEG_OFF); float xx = sx + i * (sw + sg); c.drawRect(xx, sy, xx + sw, sy + barH, p); }
    }

    private void drawLamp(Canvas c, RectF r, int icon, int bg, int fg, float u) {
        p.setColor(bg); c.drawRoundRect(r, 7 * u, 7 * u, p);
        float isz = 26 * u;
        icon(c, icon, r.centerX() - isz / 2, r.centerY() - isz / 2, isz, fg);
    }

    private void icon(Canvas c, int res, float x, float y, float size, int col) {
        Drawable ic = ContextCompat.getDrawable(getCarContext(), res);
        if (ic == null) return;
        ic = ic.mutate(); ic.setTint(col); ic.setBounds((int) x, (int) y, (int) (x + size), (int) (y + size)); ic.draw(c);
    }

    /** Bredden af teksten i den aktuelle skrift: det største af bredden og det tegnede blæk. */
    private float tw(String s) {
        if (s.isEmpty()) return 0;
        p.getTextBounds(s, 0, s.length(), tb);
        return Math.max(p.measureText(s), tb.right);
    }

    // Chakra Petch har ikke cifre i fast bredde, så hvert ciffer tegnes midt i sin egen lige brede plads (fra 2.5.0).
    // 0 er det bredeste ciffer; pladsen er en anelse smallere end 0 med luft, så tallene ikke står for spredt.
    private float digitW() { return p.measureText("0") * 0.95f; }
    private static boolean digit(char ch) { return ch >= '0' && ch <= '9'; }

    /** Bredden af et tal med cifre i fast bredde. Punktum, komma og streg har deres egen bredde. */
    private float numWidth(String s) {
        float w = 0;
        for (int i = 0; i < s.length(); i++) w += digit(s.charAt(i)) ? digitW() : p.measureText(s.substring(i, i + 1));
        return w;
    }

    private void drawNum(Canvas c, String s, float x, float y) {
        p.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            float m = p.measureText(ch), w = digit(s.charAt(i)) ? digitW() : m;
            c.drawText(ch, x + (w - m) / 2, y, p); x += w;
        }
    }

    private void fit(String s, float size, float maxW) {
        p.setTextSize(size);
        float w = p.measureText(s);
        if (w > maxW) p.setTextSize(size * maxW / w);
    }
}
