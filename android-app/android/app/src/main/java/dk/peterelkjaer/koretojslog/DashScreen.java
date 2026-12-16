package dk.peterelkjaer.koretojslog;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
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
 * Ride Mode i Android Auto. Fuld skærm (fra 2.6.0): rundt speedometer med 40 segmenter i en ring og farten i midten;
 * til højre lamper med servicebjælken ved siden af og felter med kilometertal, tur og rækkevidde.
 * Splitskærm og smalle skærme: design F "Adventure-TFT" med vandret fartskala. Intet ur; Android Auto viser sit eget.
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
        final String un = d.units, kmh = speedUnit(d);
        evaluateSounds(d);
        float u = Math.min(ah / 480f, aw / 800f);           // én enhed = 1 px i designets 800×480
        float pad = 16 * u, L = a.left + pad, RT = a.right - pad, T = a.top + 12 * u, B = a.bottom - 12 * u;
        p.setStyle(Paint.Style.FILL);
        if (DashLayout.ring(aw, ah, DashLayout.split(width, v.left, v.right, widest))) { renderRing(c, d, L, T, RT, B, u); return; }

        // ---- Øverst: lamper og servicebjælken ved siden af (fra 2.6.0; før lå bjælken i bunden) ----
        float rowH = 46 * u;
        drawTop(c, d, L, T, RT, rowH, u);

        // ---- Hovedområdet ----
        float mt = T + rowH + 12 * u, mb = B, mh = mb - mt;
        // Højre kolonne er bredere fra 2.3.1, så tallene kan blive store; hastigheden får lidt mindre plads
        float colW = aw * 0.46f;
        float colL = RT - colW;

        // Højre kolonne: kilometertal, tur, rækkevidde
        float gap = 10 * u, unitH = (mh - 2 * gap) / 3.25f;
        RectF b1 = new RectF(colL, mt, RT, mt + unitH), b2 = new RectF(colL, b1.bottom + gap, RT, b1.bottom + gap + unitH),
            b3 = new RectF(colL, b2.bottom + gap, RT, mb);
        drawBoxes(c, d, b1, b2, b3, u);

        // Venstre: hastighed, km/t og fartskala
        // Fra 2.3.2: større mellemrum til højre kolonne, så "km/t" aldrig rører feltkanten
        float lL = L, lR = colL - 32 * u, lw = lR - lL;
        int spd = speed(d);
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

    /** Farten i den valgte enhed; -1 = ingen frisk GPS-position. */
    private int speed(CarData.Dash d) {
        boolean fresh = System.currentTimeMillis() - lastFix < 5000 && speedKmh >= 0;
        return fresh ? Math.round(speedKmh < 3 ? 0 : (float) L10n.dist(d.units, speedKmh)) : -1;
    }

    private static String speedUnit(CarData.Dash d) { return L10n.miles(d.units) ? "mph" : L10n.t(d.lang, "kmh"); }

    /** Rundt speedometer (fra 2.6.0), tegnet efter skitse 1: ring til venstre i fuld højde, resten i højre kolonne. */
    private void renderRing(Canvas c, CarData.Dash d, float L, float T, float RT, float B, float u) {
        // Ringen er tegnet i et felt på 360 × 312 med centrum 180 fra venstre og 180 fra toppen
        float colMin = (RT - L) * 0.41f, gap = 20 * u;
        float k = Math.min((B - T) / 312f, (RT - L - gap - colMin) / 360f);
        float cx = L + 180 * k, cy = T + ((B - T) - 312 * k) / 2 + 180 * k;
        boolean mi = L10n.miles(d.units);
        int spd = speed(d), n = 40, max = mi ? 120 : 200, step = mi ? 10 : 20;
        int lit = spd > 0 ? Math.min(n, Math.round(spd / (float) max * n)) : 0;
        Path seg = new Path();
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(135 + i * 6.75 + 0.8), b = Math.toRadians(135 + (i + 1) * 6.75 - 0.8);
            float r1 = 124 * k, r2 = 148 * k;
            seg.reset();
            seg.moveTo(cx + r1 * (float) Math.cos(a), cy + r1 * (float) Math.sin(a));
            seg.lineTo(cx + r2 * (float) Math.cos(a), cy + r2 * (float) Math.sin(a));
            seg.lineTo(cx + r2 * (float) Math.cos(b), cy + r2 * (float) Math.sin(b));
            seg.lineTo(cx + r1 * (float) Math.cos(b), cy + r1 * (float) Math.sin(b));
            seg.close();
            p.setColor(i < lit ? ORANGE : SEG_OFF); c.drawPath(seg, p);
        }
        p.setTypeface(semi); p.setTextSize(18 * k); p.setColor(DIM); p.setTextAlign(Paint.Align.CENTER);
        for (int x = 0; x <= max; x += step) {
            double a = Math.toRadians(135 + 270.0 * x / max);
            c.drawText(String.valueOf(x), cx + 165 * k * (float) Math.cos(a), cy + 165 * k * (float) Math.sin(a) + 6.3f * k, p);
        }
        // Farten i midten. Størrelsen passer til tre cifre inden for ringen, så den er den samme ved alle hastigheder
        String sp = spd >= 0 ? String.valueOf(spd) : "–";
        p.setTypeface(bold); p.setTextSize(118 * k);
        float w3 = numWidth("000"), maxW = 206 * k;
        if (w3 > maxW) p.setTextSize(118 * k * maxW / w3);
        p.setColor(TEXT);
        drawNum(c, sp, cx - numWidth(sp) / 2, cy + 28 * k);
        p.setTypeface(semi); p.setTextSize(26 * k); p.setColor(ORANGE); p.setTextAlign(Paint.Align.CENTER);
        c.drawText(speedUnit(d), cx, cy + 64 * k, p);

        // ---- Højre kolonne ----
        float colL = L + 360 * k + gap, g = 10 * u, rowH = 54 * u;
        drawTop(c, d, colL, T, RT, rowH, u);
        float mt = T + rowH + g, mb = B, h = (mb - mt - 2 * g) / 3.45f;
        RectF b1 = new RectF(colL, mt, RT, mt + h), b2 = new RectF(colL, b1.bottom + g, RT, b1.bottom + g + h),
            b3 = new RectF(colL, b2.bottom + g, RT, mb);
        drawBoxes(c, d, b1, b2, b3, u);
    }

    /** Lamperne og servicebjælken på én række. En lampe lyser kun, når noget kræver opmærksomhed (gul/rød); ellers er den slukket. */
    private void drawTop(Canvas c, CarData.Dash d, float x, float y, float right, float h, float u) {
        float w = 50 * u, g = 10 * u;
        RectF lamp = new RectF(x, y, x + w, y + h);
        if (d.hasService && d.service >= 1) drawLamp(c, lamp, R.drawable.ic_service, lampColor(d.service), BG, u);
        else drawLamp(c, lamp, R.drawable.ic_service, LAMP_OFF, ICON_OFF, u);
        lamp.offset(w + g, 0);
        if (d.fuel >= 1) drawLamp(c, lamp, R.drawable.ic_fuel, lampColor(d.fuel), BG, u);
        else drawLamp(c, lamp, R.drawable.ic_fuel, LAMP_OFF, ICON_OFF, u);
        drawService(c, new RectF(lamp.right + g, y, right, y + h), d, u);
    }

    /** Servicebjælken. Ingen skruenøgle, for servicelampen sidder lige ved siden af. Lang tekst deles på to linjer. */
    private void drawService(Canvas c, RectF svc, CarData.Dash d, float u) {
        boolean on = d.hasService && d.service >= 1;   // slukket (grå) når alt er OK
        p.setColor(on ? lampBg(d.service) : PANEL); c.drawRoundRect(svc, 10 * u, 10 * u, p);
        String st = d.serviceText();
        float room = svc.width() - 24 * u;
        p.setColor(on ? lampColor(d.service) : DIM); p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(bold); fit(st, 24 * u, room);
        if (p.getTextSize() < 19 * u) {
            // Del ved det mellemrum, der giver de mest lige lange linjer
            int cut = -1; float best = Float.MAX_VALUE;
            for (int i = st.indexOf(' '); i > 0; i = st.indexOf(' ', i + 1)) {
                float m = Math.max(p.measureText(st.substring(0, i)), p.measureText(st.substring(i + 1)));
                if (m < best) { best = m; cut = i; }
            }
            if (cut > 0) {
                String a = st.substring(0, cut), b = st.substring(cut + 1);
                fit(p.measureText(a) > p.measureText(b) ? a : b, Math.min(22 * u, svc.height() * 0.4f), room);
                float ts = p.getTextSize();
                c.drawText(a, svc.centerX(), svc.centerY() - ts * 0.2f, p);
                c.drawText(b, svc.centerX(), svc.centerY() + ts * 0.9f, p);
                return;
            }
        }
        c.drawText(st, svc.centerX(), svc.centerY() + p.getTextSize() * 0.36f, p);
    }

    /**
     * Kilometertal, tur og rækkevidde. Fra 2.6.0 har de tre tal altid samme størrelse: den største, der passer i alle tre felter.
     * Etiketten står over tallet, så tallet kan fylde hele feltets bredde.
     */
    private void drawBoxes(Canvas c, CarData.Dash d, RectF b1, RectF b2, RectF b3, float u) {
        final String lg = d.lang, un = d.units, du = L10n.distUnit(un);
        // Er rækkevidden ukendt, vises kun "–" uden enhed og uden bjælke, så det ikke ligner en tom tank (2.3.2)
        boolean known = d.range >= 0;
        String[] lab = { L10n.t(lg, "odo"), L10n.t(lg, "trip"), L10n.t(lg, "range") };
        String[] val = { d.odo >= 0 ? L10n.fmt(lg, Math.floor(L10n.dist(un, d.odo)), 0) : "–",
            d.tripKm >= 0 ? L10n.fmt(lg, L10n.dist(un, d.tripKm), 1) : "–",
            known ? L10n.fmt(lg, Math.round(L10n.dist(un, d.range) / 5.0) * 5, 0) : "–" };
        String[] unit = { " " + du, " " + du, known ? " " + du : "" };
        RectF[] box = { b1, b2, b3 };
        float segH = known ? 16 * u : 0, segGap = known ? 13 * u : 0, inner = b1.width() - 36 * u;
        float valS = Math.min((b1.height() - 12 * u) * 0.66f, (b3.height() - segH - segGap - 12 * u) * 0.62f);
        for (int i = 0; i < 3; i++) valS = fitValue(valS, val[i], unit[i], inner);
        float labS = Math.max(15 * u, Math.min(24 * u, valS * 0.36f));
        int fc = d.fuel >= 1 ? lampColor(d.fuel) : TEXT;
        for (int i = 0; i < 3; i++) {
            RectF b = box[i];
            p.setColor(PANEL); c.drawRoundRect(b, 10 * u, 10 * u, p);
            p.setColor(i == 2 && d.fuel >= 1 ? fc : ORANGE); c.drawRect(b.left, b.top + 2 * u, b.left + 4 * u, b.bottom - 2 * u, p);
            float x = b.left + 16 * u, extra = i == 2 ? segGap + segH : 0;
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(semi); p.setLetterSpacing(0.08f); fit(lab[i], labS, inner);
            float ls = p.getTextSize(), top = b.top + (b.height() - (ls + 6 * u + valS * 0.75f + extra)) / 2;
            p.setColor(DIM); c.drawText(lab[i], x, top + ls * 0.8f, p); p.setLetterSpacing(0);
            float vy = top + ls + 6 * u + valS * 0.75f;
            p.setTypeface(bold); p.setTextSize(valS); p.setColor(i == 2 ? fc : TEXT); drawNum(c, val[i], x, vy);
            float vw = numWidth(val[i]);
            p.setTypeface(semi); p.setTextSize(valS * 0.42f); p.setColor(DIM); c.drawText(unit[i], x + vw, vy, p);
            if (i == 2 && known) drawFuelBar(c, d, x, b.right - 20 * u, vy + segGap, segH, u);
        }
    }

    /** Bredden af tal og enhed tilsammen (enheden er 42 % af tallets størrelse). */
    private float valueWidth(float size, String v, String unit) {
        p.setTypeface(bold); p.setTextSize(size); float w = numWidth(v);
        p.setTypeface(semi); p.setTextSize(size * 0.42f);
        return w + tw(unit);
    }

    /** Den største størrelse op til size, hvor tal og enhed kan være i bredden (med 3 % luft, hvis der skrumpes). */
    private float fitValue(float size, String v, String unit, float width) {
        float w = valueWidth(size, v, unit);
        return w > width ? Math.max(1, size * width / w * 0.97f) : size;
    }

    private void drawFuelBar(Canvas c, CarData.Dash d, float x, float r, float sy, float barH, float u) {
        // E [10 segmenter] F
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
