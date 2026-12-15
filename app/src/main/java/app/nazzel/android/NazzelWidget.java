package app.nazzel.android;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * One square on his home screen: the app's own mark, and the one action he does
 * most. A widget cannot read the clipboard itself - Android gives the clipboard
 * only to the app with focus - so the button opens Nazzel with the intent to
 * paste and go, and the app does the reading the moment it is in front.
 */
public class NazzelWidget extends AppWidgetProvider {

    static final String EXTRA_AUTO_PASTE = "app.nazzel.android.extra.AUTO_PASTE";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) manager.updateAppWidget(id, views(context));
    }

    static RemoteViews views(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_nazzel);

        Intent paste = new Intent(context, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_AUTO_PASTE, true);
        views.setOnClickPendingIntent(R.id.widgetPaste, PendingIntent.getActivity(context, 11, paste,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        views.setOnClickPendingIntent(R.id.widgetOpen, PendingIntent.getActivity(context, 12, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        return views;
    }
}
