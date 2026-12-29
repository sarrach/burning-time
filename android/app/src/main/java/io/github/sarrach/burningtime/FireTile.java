package io.github.sarrach.burningtime;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: tap to light a one-log fire. While a fire burns, a tap opens the app. */
public class FireTile extends TileService {
    @Override
    public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(Fire.burning(this) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Burning Time");
        t.updateTile();
    }

    @Override
    public void onClick() {
        if (Fire.burning(this)) {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(Fire.open(this));
            } else {
                Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivityAndCollapse(i);
            }
        } else {
            Fire.light(this, 3);
        }
        onStartListening();
    }
}
