package dk.peterelkjaer.koretojslog;

import android.content.Context;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Sprog i den native del (Android Auto-skærmen og turnotifikationen).
 * Web-appen sender det valgte sprog med i øjebliksbilledet ("lang"); ellers bruges telefonens sprog.
 * Understøttet: da, en, de, es. Andre sprog falder tilbage til engelsk.
 */
public final class L10n {
    private L10n() { }

    private static final Map<String, String[]> T = new HashMap<>();
    // nøgle -> { da, en, de, es }
    static {
        T.put("odo", new String[] { "KILOMETERTAL", "ODOMETER", "KILOMETERSTAND", "CUENTAKILÓMETROS" });
        T.put("trip", new String[] { "TUR", "TRIP", "FAHRT", "VIAJE" });
        T.put("range", new String[] { "ANSLÅET RÆKKEVIDDE", "ESTIMATED RANGE", "GESCHÄTZTE REICHWEITE", "AUTONOMÍA ESTIMADA" });
        T.put("kmh", new String[] { "km/t", "km/h", "km/h", "km/h" });
        T.put("mph", new String[] { "mph", "mph", "mph", "mph" });
        T.put("noService", new String[] { "Ingen service planlagt", "No service planned", "Kein Service geplant", "Sin servicio previsto" });
        T.put("overKm", new String[] { "Service overskredet med %s km", "Service overdue by %s km", "Service %s km überfällig", "Servicio vencido hace %s km" });
        T.put("overDays", new String[] { "Service overskredet med %s dage", "Service overdue by %s days", "Service %s Tage überfällig", "Servicio vencido hace %s días" });
        T.put("over", new String[] { "Service overskredet", "Service overdue", "Service überfällig", "Servicio vencido" });
        T.put("today", new String[] { "Service i dag", "Service today", "Service heute", "Servicio hoy" });
        T.put("inKm", new String[] { "Service om %s km", "Service in %s km", "Service in %s km", "Servicio en %s km" });
        T.put("inDay", new String[] { "Service om %s dag", "Service in %s day", "Service in %s Tag", "Servicio en %s día" });
        T.put("inDays", new String[] { "Service om %s dage", "Service in %s days", "Service in %s Tagen", "Servicio en %s días" });
        T.put("service", new String[] { "Service", "Service", "Service", "Servicio" });
        T.put("logging", new String[] { "Logger tur", "Logging trip", "Fahrt wird aufgezeichnet", "Registrando viaje" });
        T.put("stopping", new String[] { "Afslutter tur …", "Finishing trip …", "Fahrt wird beendet …", "Terminando viaje …" });
        T.put("channel", new String[] { "Turlogning", "Trip logging", "Fahrtenaufzeichnung", "Registro de viajes" });
        T.put("channelDesc", new String[] { "Vises, mens en tur bliver logget", "Shown while a trip is being logged", "Wird angezeigt, während eine Fahrt aufgezeichnet wird", "Se muestra mientras se registra un viaje" });
    }

    /** Enheder: "metric", "uk" eller "us" (miles og mph ved uk/us). Valgt i appen og sendt med øjebliksbilledet. */
    static String units(Context c) {
        try { return new JSONObject(TripStore.prefs(c).getString("carData", "{}")).optString("units", "metric"); }
        catch (Exception e) { return "metric"; }
    }
    static final double MI = 1.609344;
    static boolean miles(String units) { return "uk".equals(units) || "us".equals(units); }
    /** km -> den valgte afstandsenhed */
    static double dist(String units, double km) { return miles(units) ? km / MI : km; }
    static String distUnit(String units) { return miles(units) ? "mi" : "km"; }

    /** Sproget: det, appen har valgt (gemt i øjebliksbilledet), ellers telefonens. */
    static String lang(Context c) {
        try {
            String l = new JSONObject(TripStore.prefs(c).getString("carData", "{}")).optString("lang", "");
            if (!l.isEmpty()) return norm(l);
        } catch (Exception ignored) { }
        return norm(Locale.getDefault().getLanguage());
    }

    static String norm(String l) {
        l = l == null ? "" : l.toLowerCase(Locale.ROOT);
        if (l.startsWith("da")) return "da";
        if (l.startsWith("de")) return "de";
        if (l.startsWith("es")) return "es";
        if (l.startsWith("en")) return "en";
        return "en";
    }

    private static int idx(String lang) { switch (lang) { case "da": return 0; case "de": return 2; case "es": return 3; default: return 1; } }

    static String t(String lang, String key) { String[] a = T.get(key); return a == null ? key : a[idx(lang)]; }

    static String t(String lang, String key, String arg) { return String.format(Locale.ROOT, t(lang, key), arg); }

    static String t(Context c, String key) { return t(lang(c), key); }

    /** Heltal med tusindtalsseparator efter sproget (1.234 / 1,234). */
    static String fmtInt(String lang, double v) {
        String f = String.format(Locale.ROOT, "%,d", Math.round(Math.max(0, v)));
        return "en".equals(lang) ? f : f.replace(',', '.');
    }

    /** Tal med decimaler efter sproget. */
    static String fmt(String lang, double v, int dec) {
        String f = String.format(Locale.ROOT, "%,." + dec + "f", v);
        if ("en".equals(lang)) return f;
        return f.replace(',', 'X').replace('.', ',').replace('X', '.');
    }
}
