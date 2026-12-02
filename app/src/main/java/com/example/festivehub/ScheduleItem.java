package com.example.festivehub;

public class ScheduleItem {
    public String id;
    public String title;
    public String time;
    public String venue;
    public String description;
    public long order;

    public ScheduleItem() { } // needed by Firestore
}
