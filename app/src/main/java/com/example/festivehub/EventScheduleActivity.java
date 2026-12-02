package com.example.festivehub;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EventScheduleActivity extends AppCompatActivity {

    private final List<ScheduleItem> items = new ArrayList<>();
    private final Set<String> savedIds = new HashSet<>();
    private ScheduleAdapter adapter;
    private TextView tvEmpty;

    private FirebaseFirestore db;
    private FirebaseUser user;
    private String eventId, eventName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_event_schedule);

        db = FirebaseFirestore.getInstance();
        user = FirebaseAuth.getInstance().getCurrentUser();
        eventId = getIntent().getStringExtra("eventId");
        eventName = getIntent().getStringExtra("eventName");

        ((TextView) findViewById(R.id.tvEventName)).setText(eventName);
        findViewById(R.id.tvBack).setOnClickListener(v -> finish());
        tvEmpty = findViewById(R.id.tvEmpty);

        RecyclerView rv = findViewById(R.id.rvSchedule);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ScheduleAdapter(items, savedIds, this::onToggle);
        rv.setAdapter(adapter);

        loadSavedIds();
    }

    // Step 1: find which items this user already added
    private void loadSavedIds() {
        if (user == null) {
            loadSchedule();
            return;
        }
        db.collection("users").document(user.getUid()).collection("mySchedule")
                .whereEqualTo("eventId", eventId)
                .get()
                .addOnSuccessListener(snap -> {
                    savedIds.clear();
                    for (DocumentSnapshot d : snap.getDocuments()) savedIds.add(d.getId());
                    loadSchedule();
                })
                .addOnFailureListener(e -> loadSchedule());
    }

    // Step 2: load the event schedule
    private void loadSchedule() {
        db.collection("events").document(eventId).collection("schedule")
                .orderBy("order", Query.Direction.ASCENDING)
                .get()
                .addOnSuccessListener(snap -> {
                    items.clear();
                    for (DocumentSnapshot d : snap.getDocuments()) {
                        ScheduleItem item = d.toObject(ScheduleItem.class);
                        if (item != null) {
                            item.id = d.getId();
                            items.add(item);
                        }
                    }
                    adapter.notifyDataSetChanged();
                    tvEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                })
                .addOnFailureListener(e ->
                        Toast.makeText(this, "Could not load schedule", Toast.LENGTH_SHORT).show());
    }

    // Step 3: Add / Remove from My Schedule
    private void onToggle(ScheduleItem item, boolean isAlreadyAdded) {
        if (user == null) {
            Toast.makeText(this, "Please login first", Toast.LENGTH_SHORT).show();
            return;
        }

        com.google.firebase.firestore.DocumentReference ref = db.collection("users")
                .document(user.getUid()).collection("mySchedule").document(item.id);

        if (isAlreadyAdded) {
            ref.delete().addOnSuccessListener(a -> {
                savedIds.remove(item.id);
                adapter.notifyDataSetChanged();
                Toast.makeText(this, "Removed from My Schedule", Toast.LENGTH_SHORT).show();
            });
        } else {
            Map<String, Object> data = new HashMap<>();
            data.put("eventId", eventId);
            data.put("eventName", eventName);
            data.put("title", item.title);
            data.put("time", item.time);
            data.put("venue", item.venue);
            data.put("order", item.order);

            ref.set(data).addOnSuccessListener(a -> {
                savedIds.add(item.id);
                adapter.notifyDataSetChanged();
                Toast.makeText(this, "Added to My Schedule", Toast.LENGTH_SHORT).show();
            });
        }
    }
}