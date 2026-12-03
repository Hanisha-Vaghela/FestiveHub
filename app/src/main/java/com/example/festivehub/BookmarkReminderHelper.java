package com.example.festivehub;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.Toast;

import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class BookmarkReminderHelper {

    /**
     * Saves or removes a bookmarked event with reminderFlag in users/{uid}/mySchedule/{eventId}
     */
    public static void setBookmarkWithReminder(Context context, String uid, EventList event,
                                               boolean bookmarked, boolean reminderEnabled,
                                               Runnable onComplete) {
        FirebaseFirestore db = FirebaseFirestore.getInstance();

        if (!bookmarked) {
            db.collection("users").document(uid)
                    .collection("mySchedule").document(event.getId())
                    .delete()
                    .addOnSuccessListener(unused -> {
                        cancelAlarm(context, event.getId());
                        Toast.makeText(context, "Bookmark & reminder removed", Toast.LENGTH_SHORT).show();
                        if (onComplete != null) onComplete.run();
                    });
            return;
        }

        Map<String, Object> data = new HashMap<>();
        data.put("id", event.getId());
        data.put("eventId", event.getId());
        data.put("title", event.getTitle());
        data.put("category", event.getCategory());
        data.put("dateAndLocation", event.getDateAndLocation());
        data.put("imageUrl", event.getImageUrl());
        data.put("imageName", event.getImageName());
        data.put("bookmarked", true);
        data.put("reminderFlag", reminderEnabled);
        data.put("updatedAt", FieldValue.serverTimestamp());

        db.collection("users").document(uid)
                .collection("mySchedule").document(event.getId())
                .set(data)
                .addOnSuccessListener(unused -> {
                    if (reminderEnabled) {
                        scheduleAlarm(context, event);
                        Toast.makeText(context, "Bookmarked with Reminder ON", Toast.LENGTH_SHORT).show();
                    } else {
                        cancelAlarm(context, event.getId());
                        Toast.makeText(context, "Bookmarked (Reminder OFF)", Toast.LENGTH_SHORT).show();
                    }
                    if (onComplete != null) onComplete.run();
                })
                .addOnFailureListener(e ->
                        Toast.makeText(context, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    public static void scheduleAlarm(Context context, EventList event) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.putExtra("eventId", event.getId());
        intent.putExtra("eventTitle", event.getTitle());
        intent.putExtra("dateLocation", event.getDateAndLocation());

        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                event.getId().hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        long triggerAtMillis = parseEventTriggerTime(event.getDateAndLocation());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent);
        }
    }

    public static void cancelAlarm(Context context, String eventId) {
        if (eventId == null) return;
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        Intent intent = new Intent(context, ReminderReceiver.class);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                eventId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        alarmManager.cancel(pendingIntent);
    }

    // Parses "Oct 15, 2026 • SG Highway, Ahmedabad" -> triggers 1 hour before (or 10s from now if date is past/unparseable for testing)
    private static long parseEventTriggerTime(String dateAndLocation) {
        try {
            if (dateAndLocation != null && dateAndLocation.contains("•")) {
                String datePart = dateAndLocation.split("•")[0].trim();
                Date parsed = new SimpleDateFormat("MMM dd, yyyy", Locale.ENGLISH).parse(datePart);
                if (parsed != null) {
                    // Set reminder for 9:00 AM on the event day
                    long eventMorning = parsed.getTime() + (9 * 60 * 60 * 1000L);
                    if (eventMorning > System.currentTimeMillis()) {
                        return eventMorning;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // Fallback: 10 seconds from now so you can immediately verify notifications during demo/testing
        return System.currentTimeMillis() + 10_000L;
    }
}