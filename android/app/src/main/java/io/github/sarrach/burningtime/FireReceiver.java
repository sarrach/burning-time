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
                if (!MainActivity.visible) Fire.ended(c);
            }
        }
        Fire.sync(c);
    }
}
