package com.webtopplus.app;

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

import java.util.LinkedHashSet;
import java.util.Set;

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
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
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
            views.setTextViewText(R.id.widgetHeader, "Webtop+ • מערכת להיום");
            views.setTextViewText(R.id.widgetStatus, "ממתין לסנכרון");
            views.setViewVisibility(R.id.widgetChangesText, View.GONE);
            views.setTextViewText(R.id.widgetScheduleText, "פתח את Webtop+ פעם אחת לטעינת המערכת");
            manager.updateAppWidget(widgetId, views);
            return;
        }

        try {
            JSONObject obj = new JSONObject(raw);
            String dayTitle = obj.optString("dayTitle", "Webtop+ • מערכת להיום");
            String updatedAt = obj.optString("updatedAt", "");
            int todayChangesCount = obj.optInt("todayChangesCount", 0);

            views.setTextViewText(R.id.widgetHeader, dayTitle);

            String statusText = updatedAt.isEmpty() ? "" : ("עודכן " + updatedAt);
            if (todayChangesCount > 0) {
                statusText = todayChangesCount + " שינויים" + (statusText.isEmpty() ? "" : (" • " + statusText));
            }
            views.setTextViewText(R.id.widgetStatus, statusText);

            // Collect all changes for today (shown at any hour — before, during, or after school)
            Set<String> changeLines = new LinkedHashSet<>();
            JSONArray todayChanges = obj.optJSONArray("todayChanges");
            if (todayChanges != null) {
                for (int i = 0; i < todayChanges.length(); i++) {
                    String item = todayChanges.optString(i, "").trim();
                    if (!item.isEmpty()) {
                        changeLines.add(item);
                    }
                }
            }

            // Build the complete schedule for today regardless of time of day
            JSONArray lessons = obj.optJSONArray("lessons");
            StringBuilder scheduleSb = new StringBuilder();
            if (lessons != null && lessons.length() > 0) {
                for (int i = 0; i < lessons.length(); i++) {
                    JSONObject l = lessons.getJSONObject(i);
                    String hour = l.optString("hour", "");
                    String subject = l.optString("subject", "שיעור");
                    String time = l.optString("time", "");
                    String room = l.optString("room", "");
                    String change = l.optString("change", "").trim();
                    boolean isNow = l.optBoolean("isNow", false);

                    if (!change.isEmpty()) {
                        changeLines.add("שעה " + hour + " (" + subject + "): " + change);
                    }

                    if (scheduleSb.length() > 0) {
                        scheduleSb.append("\n");
                    }

                    scheduleSb.append(isNow ? "◀ " : "• ");
                    scheduleSb.append("שעה ").append(hour).append(" | ").append(subject);
                    if (!time.isEmpty()) {
                        scheduleSb.append(" (").append(time).append(")");
                    }
                    if (!room.isEmpty()) {
                        scheduleSb.append(" • ").append(room);
                    }
                    if (!change.isEmpty()) {
                        scheduleSb.append(" [שינוי]");
                    }
                }
            } else {
                scheduleSb.append("אין שיעורים רשומים להיום");
            }

            if (!changeLines.isEmpty()) {
                StringBuilder changesSb = new StringBuilder();
                for (String line : changeLines) {
                    if (changesSb.length() > 0) {
                        changesSb.append("\n");
                    }
                    changesSb.append("⚡ ").append(line);
                }
                views.setTextViewText(R.id.widgetChangesText, changesSb.toString());
                views.setViewVisibility(R.id.widgetChangesText, View.VISIBLE);
            } else {
                views.setViewVisibility(R.id.widgetChangesText, View.GONE);
            }

            views.setTextViewText(R.id.widgetScheduleText, scheduleSb.toString());
        } catch (Exception ignored) {
        }

        manager.updateAppWidget(widgetId, views);
    }
}

