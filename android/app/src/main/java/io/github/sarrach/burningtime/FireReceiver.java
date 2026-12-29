package io.github.sarrach.burningtime;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class FireReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Fire.END.equals(a)) {
            if (Fire.wasBurning(c)) {
                Fire.markOut(c);
                Fire.sync(c);
                if (MainActivity.visible && MainActivity.current != null) MainActivity.current.pull();
                else Fire.ended(c);
            }
            return;
        }
        if (Fire.ADD.equals(a)) { Fire.addLog(c); return; }
        if (Fire.OUT.equals(a)) { Fire.putOut(c); return; }
        if (Fire.LIGHT.equals(a)) { Fire.light(c, 0); return; }
        Fire.sync(c);
        refresh(c, this);
    }

    /** If the weather is old, get it and draw the pictures again. */
    static void refresh(Context c, BroadcastReceiver r) {
        if (!Fire.weatherIsOld(c)) return;
        PendingResult done = r.goAsync();
        new Thread(() -> {
            try { Fire.fetchWeather(c); Fire.sync(c); } finally { if (done != null) done.finish(); }
        }).start();
    }
}
