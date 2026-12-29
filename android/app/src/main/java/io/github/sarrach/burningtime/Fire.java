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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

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
    static boolean save(Context c, String st, long startAt, long endAt, String slots, long log, int units, int seenRev) {
        SharedPreferences p = prefs(c);
        if (seenRev != p.getInt("rev", 0)) return false;
        SharedPreferences.Editor e = p.edit().putString("st", st).putLong("startAt", startAt).putLong("endAt", endAt)
                .putString("slots", slots).putLong("log", log > 0 ? log : LOG).putBoolean("natural", false);
        if (units > 0) e.putInt("units", units);
        e.apply();
        return true;
    }

    /** Settings and weather from the page. Only the page changes the settings, so these always count. */
    static void saveSettings(Context c, JSONObject o) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit().putBoolean("quietOn", o.optBoolean("quiet", true))
                .putBoolean("nightOn", o.optBoolean("night", true)).putBoolean("wxOn", o.optBoolean("weather", true));
        if (o.has("lat")) e.putFloat("lat", (float) o.optDouble("lat")).putFloat("lon", (float) o.optDouble("lon"));
        if (o.optLong("wxAt", 0) >= p.getLong("wxAt", 0)) putWeather(e, o.optLong("wxAt", 0), o.optDouble("rain", 0), o.optDouble("snow", 0), o.optDouble("wind", 0));
        e.apply();
    }

    private static void putWeather(SharedPreferences.Editor e, long at, double rain, double snow, double wind) {
        e.putLong("wxAt", at).putFloat("rain", (float) rain).putFloat("snow", (float) snow).putFloat("wind", (float) wind);
    }

    /** The app keeps the weather fresh while it is open. This does it for the pictures while it is closed. */
    static boolean weatherIsOld(Context c) {
        SharedPreferences p = prefs(c);
        return p.getBoolean("wxOn", true) && p.contains("lat") && System.currentTimeMillis() - p.getLong("wxAt", 0) > 1500000L;
    }

    /** Uses the network, so never call it on the main thread. Same service and same scales as index.html. */
    static void fetchWeather(Context c) {
        SharedPreferences p = prefs(c);
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL("https://api.open-meteo.com/v1/forecast?latitude=" + oneDecimal(p.getFloat("lat", 0))
                    + "&longitude=" + oneDecimal(p.getFloat("lon", 0)) + "&current=rain,showers,snowfall,wind_speed_10m").openConnection();
            h.setConnectTimeout(3500);
            h.setReadTimeout(3500);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
            }
            JSONObject o = new JSONObject(buf.toString("UTF-8")).getJSONObject("current");
            SharedPreferences.Editor e = p.edit();
            putWeather(e, System.currentTimeMillis(), part((o.optDouble("rain", 0) + o.optDouble("showers", 0)) / 2.5),
                    part(o.optDouble("snowfall", 0) / 0.8), part((o.optDouble("wind_speed_10m", 0) - 10) / 35));
            e.apply();
        } catch (Exception e) {
            // No connection: the pictures go on with the last weather until it is too old to show.
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static String oneDecimal(float v) { return String.format(java.util.Locale.US, "%.1f", v); }

    private static double part(double v) { return Double.isNaN(v) ? 0 : Math.max(0, Math.min(1, v)); }

    static String json(Context c) {
        SharedPreferences p = prefs(c);
        return "{\"st\":\"" + p.getString("st", "set") + "\",\"startAt\":" + p.getLong("startAt", 0)
                + ",\"endAt\":" + p.getLong("endAt", 0) + ",\"logs\":" + slots(c).length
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

    /** Which of the four places in the pile hold a log. The last one burns first. */
    private static int[] slots(Context c) {
        String s = prefs(c).getString("slots", "");
        if (s.isEmpty()) return new int[0];
        String[] parts = s.split(",");
        int[] r = new int[parts.length];
        for (int i = 0; i < r.length; i++) r[i] = Integer.parseInt(parts[i]) & 3;
        return r;
    }

    /** Light a fire from outside the app. A unit is five minutes; three units make a log. */
    static void light(Context c, int units) {
        if (burning(c)) return;
        if (units <= 0) units = prefs(c).getInt("units", 6);
        units = Math.max(1, Math.min(12, units));
        long now = System.currentTimeMillis();
        bump(c).putString("st", "burning").putLong("startAt", now).putLong("endAt", now + units * (LOG / 3))
                .putString("slots", "0,1,2,3".substring(0, Math.max(0, units / 3 * 2 - 1))).putLong("log", LOG).putBoolean("natural", false).apply();
        changed(c);
    }

    static void addLog(Context c) {
        if (!burning(c)) return;
        SharedPreferences p = prefs(c);
        // Drop logs that have already burned, then put the new one in the first free place, as the page does.
        String kept = "";
        int[] all = slots(c);
        int left = logsLeft(c);
        if (left >= 4) return;
        for (int i = 0; i < left; i++) kept += "," + all[i];
        int free = 0;
        while (kept.contains("," + free)) free++;
        bump(c).putString("slots", free + kept).putLong("endAt", p.getLong("endAt", 0) + p.getLong("log", LOG)).apply();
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
            on = on && p.getBoolean("quietOn", true);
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
        return Math.max(0, Math.min(slots(c).length, byTime));
    }

    /** The fire as it is right now: logs, kindling, how far they have burned, and the weather. */
    private static FireArt art(Context c) {
        SharedPreferences p = prefs(c);
        FireArt a = new FireArt();
        if (burning(c)) {
            a.burning(slots(c), p.getLong("endAt", 0) - System.currentTimeMillis(), p.getLong("log", LOG));
        } else if ("set".equals(p.getString("st", "set"))) {
            int units = p.getInt("units", 6);
            a.slots = java.util.Arrays.copyOf(new int[]{0, 1, 2, 3}, units / 3);
            a.sticks = units % 3;
        } else {
            a.mode = "out";
        }
        if (p.getBoolean("wxOn", true) && System.currentTimeMillis() - p.getLong("wxAt", 0) < 5400000L) {
            a.rain = p.getFloat("rain", 0);
            a.snow = p.getFloat("snow", 0);
            a.wind = p.getFloat("wind", 0);
        }
        return a;
    }

    /** One still. cell is the size of a dot's square in pixels. */
    private static Bitmap picture(Context c, FireArt a, int f, int cell) {
        Bitmap b = Bitmap.createBitmap(FireArt.SIZE * cell, FireArt.SIZE * cell, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.BLACK);
        Canvas k = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean dim = prefs(c).getBoolean("nightOn", true) && FireArt.night();
        paint.setColor(dim ? Color.rgb(102, 101, 97) : Color.rgb(242, 240, 232));
        a.draw(f, (x, y, fill) -> {
            float gap = (float) (cell * (1 - fill) / 2);
            k.drawRect(x * cell + gap, y * cell + gap, (x + 1) * cell - gap, (y + 1) * cell - gap, paint);
        });
        return b;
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
    static synchronized void sync(Context c) {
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
            // Redraw each time a stick's worth (five minutes) has burned. This one may wait while the phone
            // sleeps, so it never uses up the allowance that gets the end alarm through on time.
            long step = log / 3, next = endAt - (endAt - System.currentTimeMillis() - 1) / step * step + 500;
            if (next < endAt) {
                if (exact) am.setExact(AlarmManager.RTC_WAKEUP, next, tick);
                else am.set(AlarmManager.RTC_WAKEUP, next, tick);
            }

            String text = left == 0 ? "Kindling is catching" : left == 1 ? "One log on the fire" : left + " logs on the fire";
            Notification.Builder nb = new Notification.Builder(c, CH_FIRE);
            FireArt art = art(c);
            if (left < 4)
                nb.addAction(new Notification.Action.Builder(null, "Add a log", alarm(c, ADD, 3)).build());
            nb.addAction(new Notification.Action.Builder(null, "Put out", alarm(c, OUT, 4)).build());
            Notification n = nb
                    .setSmallIcon(R.drawable.ic_flame)
                    .setContentTitle("Burning Time")
                    .setContentText(text)
                    .setLargeIcon(picture(c, art, 3, 3))
                    .setStyle(new Notification.BigPictureStyle()
                            .bigPicture(picture(c, art, 3, 8)))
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
        // The home screen flips through these by itself, which is what makes the widget's fire move.
        FireArt art = art(c);
        int frames = "lit".equals(art.mode) ? 6 : 1;
        v.removeAllViews(R.id.flip);
        for (int i = 0; i < frames; i++) {
            RemoteViews one = new RemoteViews(c.getPackageName(), R.layout.widget_frame);
            one.setImageViewBitmap(R.id.img, picture(c, art, i * 3, 4));
            v.addView(R.id.flip, one);
        }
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
                .setLargeIcon(picture(c, art(c), 3, 3))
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
