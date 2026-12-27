package com.glasshome.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

public class DateWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        int layout = c.getResources().getIdentifier("glass_date", "layout", Glass.RES_PKG);
        for (int id : ids) m.updateAppWidget(id, new RemoteViews(c.getPackageName(), layout));
    }
}
