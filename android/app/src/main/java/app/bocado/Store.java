package app.bocado;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Estado que la app web comparte con los widgets y los avisos. */
final class Store {
    static final String[] MEALS = {"b", "l", "d", "s"};

    static final class Slot {
        String id, name;
        int t, i, of;
    }

    static final class Day {
        boolean ready;
        int goal, eaten, water, glasses, waterGoal;
        boolean weighed;
        JSONObject meals = new JSONObject(), rem;
    }

    private Store() {}

    static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("bocado", Context.MODE_PRIVATE);
    }

    static String ymd(Calendar c) {
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    static String today() {
        return ymd(Calendar.getInstance());
    }

    static int nowMin() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    static void setSnap(Context c, String json) {
        sp(c).edit().putString("snap", json).apply();
    }

    private static JSONObject obj(String s) {
        try {
            return new JSONObject(s == null ? "{}" : s);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    static synchronized void addWater(Context c) {
        JSONObject p = obj(sp(c).getString("pend", null));
        String t = today();
        try {
            p.put(t, p.optInt(t) + 1);
        } catch (Exception e) {
            return;
        }
        sp(c).edit().putString("pend", p.toString()).commit();
    }

    /** Vasos sumados fuera de la app; la app web los guarda en el día y aquí se borran. */
    static synchronized String takeWater(Context c) {
        String p = sp(c).getString("pend", "{}");
        sp(c).edit().remove("pend").commit();
        return p;
    }

    static Day day(Context c) {
        Day d = new Day();
        JSONObject s = obj(sp(c).getString("snap", null));
        d.goal = s.optInt("k");
        if (d.goal <= 0) return d;
        d.ready = true;
        d.waterGoal = Math.max(250, s.optInt("wg", 2000));
        d.glasses = (int) Math.ceil(d.waterGoal / 250.0);
        d.rem = s.optJSONObject("rem");
        String t = today();
        if (t.equals(s.optString("d"))) {
            d.eaten = s.optInt("e");
            d.water = s.optInt("w");
            d.weighed = s.optInt("p") == 1;
            JSONObject m = s.optJSONObject("m");
            if (m != null) d.meals = m;
        }
        d.water = Math.min(20, d.water + obj(sp(c).getString("pend", null)).optInt(t));
        return d;
    }

    static int hm(String s) {
        try {
            String[] p = s.split(":");
            return Math.min(1439, Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]));
        } catch (Exception e) {
            return 0;
        }
    }

    static String hmS(int t) {
        return String.format(Locale.US, "%d:%02d", t / 60, t % 60);
    }

    private static String name(String id) {
        switch (id) {
            case "b": return "Desayuno";
            case "l": return "Comida";
            case "d": return "Cena";
            case "s": return "Colación";
            case "w": return "Agua";
            default: return "Pesarme";
        }
    }

    private static Slot slot(String id, int t) {
        Slot s = new Slot();
        s.id = id;
        s.name = name(id);
        s.t = t;
        return s;
    }

    /** Recordatorios de un día; dow: 0 es domingo. Misma regla que remSlots() en index.html. */
    static List<Slot> slots(JSONObject R, int dow) {
        List<Slot> o = new ArrayList<>();
        if (R == null) return o;
        for (String k : MEALS) {
            JSONObject m = R.optJSONObject(k);
            if (m != null && m.optInt("on") == 1) o.add(slot(k, hm(m.optString("t"))));
        }
        JSONObject w = R.optJSONObject("w");
        if (w != null && w.optInt("on") == 1) {
            int a = hm(w.optString("from")), b = Math.max(a, hm(w.optString("to")));
            int step = (int) (Math.max(1, w.optDouble("every", 2)) * 60), n = (b - a) / step + 1;
            for (int i = 0; i < n; i++) {
                Slot s = slot("w", a + i * step);
                s.i = i;
                s.of = n;
                o.add(s);
            }
        }
        JSONObject p = R.optJSONObject("p");
        if (p != null && p.optInt("on") == 1) {
            JSONArray ds = p.optJSONArray("days");
            boolean hit = ds == null && p.optInt("day") == dow;
            for (int i = 0; ds != null && i < ds.length(); i++) hit |= ds.optInt(i, -1) == dow;
            if (hit) o.add(slot("p", hm(p.optString("t"))));
        }
        Collections.sort(o, (x, y) -> x.t - y.t);
        return o;
    }

    static boolean done(Slot s, Day d) {
        if (s.id.equals("w")) return d.water >= Math.ceil(d.glasses * (s.i + 1) / (double) s.of);
        if (s.id.equals("p")) return d.weighed;
        return d.meals.optInt(s.id) == 1;
    }

    static int dow(Calendar c) {
        return c.get(Calendar.DAY_OF_WEEK) - 1;
    }

    /** Texto del siguiente recordatorio de hoy que sigue pendiente. */
    static String nextLabel(Day d) {
        if (d.rem == null) return "";
        int now = nowMin();
        Slot late = null;
        for (Slot s : slots(d.rem, dow(Calendar.getInstance()))) {
            if (done(s, d)) continue;
            if (s.t > now) return (s.id.equals("p") ? "Pesarte" : s.name) + " a las " + hmS(s.t);
            if (!s.id.equals("w")) late = s;
        }
        if (late != null) return "Pendiente: " + (late.id.equals("p") ? "pesarte" : late.name.toLowerCase(new Locale("es")));
        return "Sin pendientes por hoy";
    }
}
