package io.github.sarrach.burningtime;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.widget.RemoteViews;

/** What the fire looks like outside the app: the alarm at the end, the widget, the lock screen. */
final class Fire {
    static final long LOG = 900000L;
    static final String TICK = "io.github.sarrach.burningtime.TICK";
    static final String END = "io.github.sarrach.burningtime.END";
    private static final String CH_FIRE = "fire";
    private static final String CH_END = "end";
    private static final int N_FIRE = 1, N_END = 2;

    private Fire() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("fire", Context.MODE_PRIVATE);
    }

    static void save(Context c, String st, long endAt, int logs, long log) {
        prefs(c).edit().putString("st", st).putLong("endAt", endAt).putInt("logs", logs)
                .putLong("log", log > 0 ? log : LOG).apply();
    }

    static boolean burning(Context c) {
        SharedPreferences p = prefs(c);
        return "burning".equals(p.getString("st", "set")) && p.getLong("endAt", 0) > System.currentTimeMillis();
    }

    static boolean wasBurning(Context c) {
        return "burning".equals(prefs(c).getString("st", "set"));
    }

    static void markOut(Context c) {
        prefs(c).edit().putString("st", "out").apply();
    }

    /** Logs still on the fire right now. Kindling burns before the first log. */
    static int logsLeft(Context c) {
        SharedPreferences p = prefs(c);
        long log = p.getLong("log", LOG);
        long rem = p.getLong("endAt", 0) - System.currentTimeMillis();
        int byTime = (int) Math.ceil(rem / (double) log);
        return Math.max(0, Math.min(p.getInt("logs", 0), byTime));
    }

    static int picture(Context c) {
        String st = prefs(c).getString("st", "set");
        if (burning(c)) {
            switch (logsLeft(c)) {
                case 0: return R.drawable.fire_0;
                case 1: return R.drawable.fire_1;
                case 2: return R.drawable.fire_2;
                case 3: return R.drawable.fire_3;
                default: return R.drawable.fire_4;
            }
        }
        return "set".equals(st) ? R.drawable.fire_idle : R.drawable.fire_out;
    }

    static PendingIntent open(Context c) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent alarm(Context c, String action, int code) {
        Intent i = new Intent(c, FireReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Bring the alarms, the widget and the lock screen in line with the saved fire. */
    static void sync(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent end = alarm(c, END, 2), tick = alarm(c, TICK, 1);
        am.cancel(end);
        am.cancel(tick);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        channels(nm);

        if (burning(c)) {
            SharedPreferences p = prefs(c);
            long endAt = p.getLong("endAt", 0), log = p.getLong("log", LOG);
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, end);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, end);

            int left = logsLeft(c);
            if (left > 1) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt - (left - 1) * log + 500, tick);
            else if (left == 1 && endAt - System.currentTimeMillis() > log)
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt - log + 500, tick);

            String text = left == 0 ? "Kindling is catching" : left == 1 ? "One log on the fire" : left + " logs on the fire";
            Notification n = new Notification.Builder(c, CH_FIRE)
                    .setSmallIcon(R.drawable.ic_flame)
                    .setContentTitle("Burning Time")
                    .setContentText(text)
                    .setLargeIcon(BitmapFactory.decodeResource(c.getResources(), picture(c)))
                    .setStyle(new Notification.BigPictureStyle()
                            .bigPicture(BitmapFactory.decodeResource(c.getResources(), picture(c))))
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setContentIntent(open(c))
                    .build();
            try { nm.notify(N_FIRE, n); } catch (Exception e) { /* notifications may be off */ }
        } else {
            nm.cancel(N_FIRE);
        }
        widgets(c);
    }

    static void widgets(Context c) {
        AppWidgetManager wm = AppWidgetManager.getInstance(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setImageViewResource(R.id.img, picture(c));
        v.setOnClickPendingIntent(R.id.root, open(c));
        wm.updateAppWidget(new ComponentName(c, FireWidget.class), v);
    }

    static void ended(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        channels(nm);
        Notification n = new Notification.Builder(c, CH_END)
                .setSmallIcon(R.drawable.ic_flame)
                .setContentTitle("The fire is out")
                .setContentText("Tap to build another.")
                .setLargeIcon(BitmapFactory.decodeResource(c.getResources(), R.drawable.fire_out))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(open(c))
                .build();
        try { nm.notify(N_END, n); } catch (Exception e) { /* notifications may be off */ }
    }

    static void clearEnd(Context c) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(N_END);
    }

    private static void channels(NotificationManager nm) {
        NotificationChannel fire = new NotificationChannel(CH_FIRE, "Fire is burning", NotificationManager.IMPORTANCE_LOW);
        fire.setDescription("Shows the fire on the lock screen while it burns");
        fire.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(fire);
        NotificationChannel end = new NotificationChannel(CH_END, "Fire is out", NotificationManager.IMPORTANCE_HIGH);
        end.setDescription("Tells you when the last log has burned");
        end.enableVibration(true);
        end.setVibrationPattern(new long[]{0, 400, 200, 400, 200, 700});
        end.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(end);
    }
}
