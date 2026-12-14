package app.bocado;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Avisos: una sola alarma para el siguiente recordatorio; al sonar programa la que sigue. */
public final class Rx {
    static final String CH = "rem";

    private Rx() {}

    static int nid(String id) {
        return 1 + "blds wp".indexOf(id);
    }

    static boolean enabled(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CH, "Recordatorios", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Comidas, agua y peso");
        nm.createNotificationChannel(ch);
    }

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        Store.Day d = Store.day(c);
        Calendar cal = Calendar.getInstance();
        long now = cal.getTimeInMillis();
        // Poco después de medianoche, para que los widgets empiecen el día en cero.
        Calendar mid = (Calendar) cal.clone();
        mid.add(Calendar.DAY_OF_MONTH, 1);
        mid.set(Calendar.HOUR_OF_DAY, 0);
        mid.set(Calendar.MINUTE, 0);
        mid.set(Calendar.SECOND, 20);
        long at = mid.getTimeInMillis();
        int t = -1;
        String day = null;
        if (d.ready && d.rem != null && d.rem.optInt("notif") == 1 && enabled(c)) {
            Calendar x = (Calendar) cal.clone();
            search:
            for (int k = 0; k < 8; k++, x.add(Calendar.DAY_OF_MONTH, 1)) {
                for (Store.Slot s : Store.slots(d.rem, Store.dow(x))) {
                    Calendar y = (Calendar) x.clone();
                    y.set(Calendar.HOUR_OF_DAY, s.t / 60);
                    y.set(Calendar.MINUTE, s.t % 60);
                    y.set(Calendar.SECOND, 0);
                    y.set(Calendar.MILLISECOND, 0);
                    if (y.getTimeInMillis() <= now) continue;
                    if (y.getTimeInMillis() < at) {
                        at = y.getTimeInMillis();
                        t = s.t;
                        day = Store.ymd(x);
                    }
                    break search;
                }
            }
        }
        Intent i = new Intent(c, Alarm.class).putExtra("t", t).putExtra("d", day);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static void show(Context c, Store.Slot s) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !enabled(c)) return;
        channel(c);
        String title, body, go = "diario";
        if (s.id.equals("w")) {
            title = "Hora de tomar agua";
            body = "Toca “+1 vaso” para sumarlo sin abrir la app.";
        } else if (s.id.equals("p")) {
            title = "Hoy toca pesarte";
            body = "Pésate en ayunas y registra tu peso.";
            go = "progreso";
        } else {
            title = "Hora de tu " + s.name.toLowerCase(new Locale("es"));
            body = "Registra lo que comas para seguir tu plan.";
        }
        Notification.Builder b = new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(c.getColor(R.color.green))
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(Widgets.open(c, go, 30 + nid(s.id)));
        if (s.id.equals("w")) {
            Intent a = new Intent(c, Action.class).setAction("app.bocado.WATER").putExtra("nid", nid("w"));
            PendingIntent pa = PendingIntent.getBroadcast(c, 40, a, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, "+1 vaso", pa).build());
        }
        nm.notify(nid(s.id), b.build());
    }

    /** Aviso de confirmación al activar los recordatorios. */
    static void hello(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !enabled(c)) return;
        channel(c);
        nm.notify(9, new Notification.Builder(c, CH).setSmallIcon(R.drawable.ic_stat).setColor(c.getColor(R.color.green))
                .setContentTitle("Avisos activados").setContentText("Bocado te recordará tus comidas y tu agua.")
                .setAutoCancel(true).setContentIntent(Widgets.open(c, "diario", 39)).build());
    }

    public static class Alarm extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent in) {
            int t = in.getIntExtra("t", -1), late = Store.nowMin() - t;
            if (t >= 0 && Store.today().equals(in.getStringExtra("d")) && late >= 0 && late <= 30) {
                Store.Day d = Store.day(c);
                List<Store.Slot> l = Store.slots(d.rem, Store.dow(Calendar.getInstance()));
                for (Store.Slot s : l) if (s.t == t && !Store.done(s, d)) show(c, s);
            }
            Widgets.updateAll(c);
            schedule(c);
        }
    }

    /** “+1 vaso” desde un widget o desde el aviso de agua. */
    public static class Action extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent in) {
            Store.addWater(c);
            int n = in.getIntExtra("nid", 0);
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (n > 0 && nm != null) nm.cancel(n);
            Widgets.updateAll(c);
            MainActivity.pull();
        }
    }

    public static class Boot extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent in) {
            Widgets.updateAll(c);
            schedule(c);
        }
    }
}
