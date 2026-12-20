package com.webtopplus.app; // החלף בדיוק לשורת ה-package שבראש MainActivity.java

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

public class WebtopWidgetProvider extends AppWidgetProvider {

    public static final String PREFS_NAME = "webtop_widget_prefs";
    public static final String KEY_WIDGET_JSON = "widget_json";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int appWidgetId : appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId);
        }
    }

    public static void refreshAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName provider = new ComponentName(context, WebtopWidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(provider);
        for (int id : ids) {
            updateSingleWidget(context, manager, id);
        }
    }

    private static void updateSingleWidget(Context context, AppWidgetManager manager, int widgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_webtop);

        Intent launchIntent = new Intent(context, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        views.setOnClickPendingIntent(R.id.widgetRoot, pendingIntent);

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_WIDGET_JSON, "");

        if (raw == null || raw.isEmpty()) {
            views.setTextViewText(R.id.widgetStatus, "ממתין לסנכרון");
            views.setTextViewText(R.id.widgetSubject, "פתח את Webtop+ לרענון");
            views.setTextViewText(R.id.widgetMeta, "");
            views.setViewVisibility(R.id.widgetChange, View.GONE);
            views.setTextViewText(R.id.widgetUpcoming, "");
            manager.updateAppWidget(widgetId, views);
            return;
        }

        try {
            JSONObject obj = new JSONObject(raw);
            String statusLabel = obj.optString("statusLabel", "");
            String subject = obj.optString("currentSubject", "אין שיעורים");
            String meta = obj.optString("currentMeta", "");
            String change = obj.optString("currentChange", "");
            String updatedAt = obj.optString("updatedAt", "");
            int changesCount = obj.optInt("changesCount", 0);

            String header = changesCount > 0 ? ("Webtop+ • " + changesCount + " שינויים") : "Webtop+";
            views.setTextViewText(R.id.widgetHeader, header);
            views.setTextViewText(R.id.widgetStatus, statusLabel.isEmpty() ? updatedAt : statusLabel);
            views.setTextViewText(R.id.widgetSubject, subject);
            views.setTextViewText(R.id.widgetMeta, meta);

            if (change != null && !change.isEmpty()) {
                views.setTextViewText(R.id.widgetChange, "שינוי: " + change);
                views.setViewVisibility(R.id.widgetChange, View.VISIBLE);
            } else {
                views.setViewVisibility(R.id.widgetChange, View.GONE);
            }

            JSONArray lessons = obj.optJSONArray("lessons");
            StringBuilder sb = new StringBuilder();
            if (lessons != null) {
                int max = Math.min(lessons.length(), 4);
                for (int i = 0; i < max; i++) {
                    JSONObject l = lessons.getJSONObject(i);
                    String line = "שעה " + l.optString("hour") + " • " + l.optString("subject");
                    String time = l.optString("time", "");
                    if (!time.isEmpty()) line += " (" + time + ")";
                    String ch = l.optString("change", "");
                    if (!ch.isEmpty()) line += " [שינוי]";
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(line);
                }
            }
            views.setTextViewText(R.id.widgetUpcoming, sb.toString());
        } catch (Exception ignored) {
        }

        manager.updateAppWidget(widgetId, views);
    }
}

