package io.github.sarrach.burningtime;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

public class FireWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context c, AppWidgetManager wm, int[] ids) {
        Fire.widgets(c);
        FireReceiver.refresh(c, this);
    }
}
