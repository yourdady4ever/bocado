package app.bocado;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import java.text.NumberFormat;
import java.util.Locale;

final class Widgets {
    private static final Locale MX = new Locale("es", "MX");

    private Widgets() {}

    static PendingIntent open(Context c, String go, int rc) {
        Intent i = new Intent(c, MainActivity.class).setAction("app.bocado.OPEN." + go)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("go", go);
        return PendingIntent.getActivity(c, rc, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent water(Context c, int rc) {
        Intent i = new Intent(c, Rx.Action.class).setAction("app.bocado.WATER");
        return PendingIntent.getBroadcast(c, rc, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static String liters(int ml) {
        NumberFormat f = NumberFormat.getInstance(MX);
        f.setMaximumFractionDigits(2);
        return f.format(ml / 1000.0);
    }

    static RemoteViews dayViews(Context c) {
        Store.Day d = Store.day(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.w_day);
        v.setOnClickPendingIntent(R.id.root, open(c, "diario", 10));
        v.setOnClickPendingIntent(R.id.add, open(c, "agregar", 11));
        v.setOnClickPendingIntent(R.id.water, water(c, 12));
        if (!d.ready) {
            v.setTextViewText(R.id.kcal, "Bocado");
            v.setTextViewText(R.id.label, "Abre la app para crear tu plan");
            v.setTextViewText(R.id.next, "");
            v.setProgressBar(R.id.bar, 100, 0, false);
            v.setViewVisibility(R.id.add, View.GONE);
            v.setViewVisibility(R.id.water, View.GONE);
            return v;
        }
        int left = d.goal - d.eaten;
        v.setViewVisibility(R.id.add, View.VISIBLE);
        v.setViewVisibility(R.id.water, View.VISIBLE);
        v.setTextViewText(R.id.kcal, NumberFormat.getIntegerInstance(MX).format(Math.abs(left)));
        v.setTextViewText(R.id.label, left < 0 ? "kcal de más hoy" : "kcal restantes de " + NumberFormat.getIntegerInstance(MX).format(d.goal));
        v.setProgressBar(R.id.bar, 100, Math.min(100, Math.round(d.eaten * 100f / d.goal)), false);
        v.setTextViewText(R.id.next, Store.nextLabel(d));
        return v;
    }

    static RemoteViews waterViews(Context c) {
        Store.Day d = Store.day(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.w_water);
        v.setOnClickPendingIntent(R.id.root, open(c, "diario", 20));
        v.setOnClickPendingIntent(R.id.water, water(c, 21));
        if (!d.ready) {
            v.setTextViewText(R.id.liters, "0 L");
            v.setTextViewText(R.id.glasses, "Abre la app primero");
            v.setProgressBar(R.id.bar, 100, 0, false);
            v.setViewVisibility(R.id.water, View.GONE);
            return v;
        }
        v.setViewVisibility(R.id.water, View.VISIBLE);
        v.setTextViewText(R.id.liters, liters(d.water * 250) + " L");
        v.setTextViewText(R.id.glasses, d.water + " de " + d.glasses + " vasos");
        v.setProgressBar(R.id.bar, 100, Math.min(100, Math.round(d.water * 100f / d.glasses)), false);
        return v;
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        if (m.getAppWidgetIds(new ComponentName(c, DayWidget.class)).length > 0)
            m.updateAppWidget(new ComponentName(c, DayWidget.class), dayViews(c));
        if (m.getAppWidgetIds(new ComponentName(c, WaterWidget.class)).length > 0)
            m.updateAppWidget(new ComponentName(c, WaterWidget.class), waterViews(c));
    }
}
