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
    static final String ADD = "io.github.sarrach.burningtime.ADD";
    static final String OUT = "io.github.sarrach.burningtime.OUT";
    static final String LIGHT = "io.github.sarrach.burningtime.LIGHT";
    private static final String CH_FIRE = "fire";
    private static final String CH_END = "end";
    private static final int N_FIRE = 1, N_END = 2;

    private Fire() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("fire", Context.MODE_PRIVATE);
    }

    /** State coming from the page. Ignored when the page has not yet seen a change made outside it. */
    static boolean save(Context c, String st, long startAt, long endAt, int logs, long log, int units, int seenRev) {
        SharedPreferences p = prefs(c);
        if (seenRev != p.getInt("rev", 0)) return false;
        SharedPreferences.Editor e = p.edit().putString("st", st).putLong("startAt", startAt).putLong("endAt", endAt)
                .putInt("logs", logs).putLong("log", log > 0 ? log : LOG).putBoolean("natural", false);
        if (units > 0) e.putInt("units", units);
        e.apply();
        return true;
    }

    static String json(Context c) {
        SharedPreferences p = prefs(c);
        return "{\"st\":\"" + p.getString("st", "set") + "\",\"startAt\":" + p.getLong("startAt", 0)
                + ",\"endAt\":" + p.getLong("endAt", 0) + ",\"logs\":" + p.getInt("logs", 0)
                + ",\"natural\":" + p.getBoolean("natural", false) + ",\"rev\":" + p.getInt("rev", 0) + "}";
    }

    private static SharedPreferences.Editor bump(Context c) {
        SharedPreferences p = prefs(c);
        return p.edit().putInt("rev", p.getInt("rev", 0) + 1);
    }

    private static void changed(Context c) {
        sync(c);
        MainActivity a = MainActivity.current;
        if (a != null) a.pull();
    }

    /** Light a fire from outside the app. A unit is five minutes; three units make a log. */
    static void light(Context c, int units) {
        if (burning(c)) return;
        if (units <= 0) units = prefs(c).getInt("units", 6);
        units = Math.max(1, Math.min(12, units));
        long now = System.currentTimeMillis();
        bump(c).putString("st", "burning").putLong("startAt", now).putLong("endAt", now + units * (LOG / 3))
                .putInt("logs", units / 3).putLong("log", LOG).putBoolean("natural", false).apply();
        changed(c);
    }

    static void addLog(Context c) {
        if (!burning(c)) return;
        SharedPreferences p = prefs(c);
        int logs = p.getInt("logs", 0);
        if (logs >= 4) return;
        bump(c).putInt("logs", logs + 1).putLong("endAt", p.getLong("endAt", 0) + p.getLong("log", LOG)).apply();
        changed(c);
    }

    static void putOut(Context c) {
        if (!wasBurning(c)) return;
        bump(c).putString("st", "out").putBoolean("natural", false).apply();
        changed(c);
    }

    static boolean burning(Context c) {
        SharedPreferences p = prefs(c);
        return "burning".equals(p.getString("st", "set")) && p.getLong("endAt", 0) > System.currentTimeMillis();
    }

    static boolean wasBurning(Context c) {
        return "burning".equals(prefs(c).getString("st", "set"));
    }

    static void markOut(Context c) {
        bump(c).putString("st", "out").putBoolean("natural", true).apply();
    }

    static boolean quietAllowed(Context c) {
        return ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted();
    }

    /** Do Not Disturb follows the fire, and goes back to how it was afterwards. */
    private static void quiet(Context c, NotificationManager nm, boolean on) {
        SharedPreferences p = prefs(c);
        try {
            if (!nm.isNotificationPolicyAccessGranted()) return;
            boolean ours = p.getBoolean("quiet", false);
            if (on && !ours) {
                p.edit().putBoolean("quiet", true).putInt("quietBefore", nm.getCurrentInterruptionFilter()).apply();
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS);
            } else if (!on && ours) {
                p.edit().putBoolean("quiet", false).apply();
                nm.setInterruptionFilter(p.getInt("quietBefore", NotificationManager.INTERRUPTION_FILTER_ALL));
            }
        } catch (Exception e) { /* never let this stop the timer */ }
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
        quiet(c, nm, burning(c));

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
            Notification.Builder nb = new Notification.Builder(c, CH_FIRE);
            if (p.getInt("logs", 0) < 4)
                nb.addAction(new Notification.Action.Builder(null, "Add a log", alarm(c, ADD, 3)).build());
            nb.addAction(new Notification.Action.Builder(null, "Put out", alarm(c, OUT, 4)).build());
            Notification n = nb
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
        try { android.service.quicksettings.TileService.requestListeningState(c, new ComponentName(c, FireTile.class)); }
        catch (Exception e) { /* tile not added */ }
    }

    static void widgets(Context c) {
        AppWidgetManager wm = AppWidgetManager.getInstance(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setImageViewResource(R.id.img, picture(c));
        v.setOnClickPendingIntent(R.id.root, "set".equals(prefs(c).getString("st", "set")) || !wasBurning(c) && !burning(c)
                ? alarm(c, LIGHT, 5) : open(c));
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
