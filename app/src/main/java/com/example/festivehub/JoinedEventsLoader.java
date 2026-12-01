package com.example.festivehub;

import android.util.Log;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.QuerySnapshot;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the user's joined events. It only reads and never writes registrations.
 *   users/{uid}/registeredEvents/{eventId}  which events the user joined
 *   events/{eventId}                        the latest event details
 *   events/{eventId}/registrations/{uid}    this user's status
 * All listeners are live, so a check-in or an admin's edit appears automatically.
 */
public class JoinedEventsLoader {

    public interface Callback {
        /** confirmed = false means the list so far comes only from the phone's cache. */
        void onEventsChanged(List<JoinedEvent> events, boolean confirmed);

        void onEventsError(Exception e);
    }

    private static final String TAG = "JoinedEventsLoader";

    private static class Entry {
        DocumentSnapshot saved;        // copy under the user
        DocumentSnapshot event;        // events collection
        DocumentSnapshot registration; // registration under the event
        boolean registrationFailed;
        ListenerRegistration eventListener, registrationListener;

        void removeListeners() {
            if (eventListener != null) eventListener.remove();
            if (registrationListener != null) registrationListener.remove();
        }
    }

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final Callback callback;
    private final Map<String, Entry> entries = new LinkedHashMap<>(); // key = eventId
    private ListenerRegistration listListener;
    private boolean confirmed;

    public JoinedEventsLoader(Callback callback) {
        this.callback = callback;
    }

    public void start(String uid) {
        stop();
        listListener = db.collection(UserProfile.COLLECTION).document(uid)
                .collection("registeredEvents")
                .addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                    if (error != null) {
                        stop();
                        callback.onEventsError(error);
                        return;
                    }
                    if (snapshot != null) onList(uid, snapshot);
                });
    }

    public void stop() {
        if (listListener != null) {
            listListener.remove();
            listListener = null;
        }
        for (Entry entry : entries.values()) entry.removeListeners();
        entries.clear();
        confirmed = false;
    }

    private void onList(String uid, QuerySnapshot snapshot) {
        if (!snapshot.getMetadata().isFromCache()) confirmed = true;

        Set<String> ids = new HashSet<>();
        List<String> added = new ArrayList<>();
        for (DocumentSnapshot doc : snapshot.getDocuments()) {
            String eventId = doc.getId(); // one document per event, so no duplicates
            ids.add(eventId);
            Entry entry = entries.get(eventId);
            if (entry == null) {
                entry = new Entry();
                entries.put(eventId, entry);
                added.add(eventId);
            }
            entry.saved = doc;
        }

        // Forget registrations that were cancelled
        entries.entrySet().removeIf(item -> {
            if (ids.contains(item.getKey())) return false;
            item.getValue().removeListeners();
            return true;
        });

        for (String eventId : added) listenTo(uid, eventId);
        publish();
    }

    private void listenTo(String uid, String eventId) {
        Entry entry = entries.get(eventId);
        if (entry == null) return;
        DocumentReference eventRef = db.collection("events").document(eventId);

        entry.eventListener = eventRef.addSnapshotListener(MetadataChanges.INCLUDE, (doc, error) -> {
            if (entries.get(eventId) != entry) return; // old callback
            if (error != null) {
                Log.w(TAG, "Couldn't load event " + eventId, error);
                return; // the card keeps the saved copy
            }
            entry.event = doc;
            publish();
        });

        entry.registrationListener = eventRef.collection("registrations").document(uid)
                .addSnapshotListener(MetadataChanges.INCLUDE, (doc, error) -> {
                    if (entries.get(eventId) != entry) return;
                    if (error != null) {
                        Log.w(TAG, "Couldn't load status for " + eventId, error);
                    }
                    entry.registration = doc;
                    entry.registrationFailed = error != null;
                    publish();
                });
    }

    private void publish() {
        List<JoinedEvent> result = new ArrayList<>();
        for (Map.Entry<String, Entry> item : entries.entrySet()) {
            result.add(toJoinedEvent(item.getKey(), item.getValue()));
        }
        // Newest registration first
        result.sort((a, b) -> Long.compare(b.getRegisteredAt(), a.getRegisteredAt()));
        callback.onEventsChanged(result, confirmed);
    }

    private static JoinedEvent toJoinedEvent(String eventId, Entry entry) {
        boolean hasEvent = entry.event != null && entry.event.exists();
        // Use the live event. Until it loads, use the copy saved at registration.
        DocumentSnapshot details = hasEvent ? entry.event : entry.saved;

        String imageUrl = UserProfile.text(details, "imageUrl");
        String imageName = UserProfile.text(details, "imageName");
        if (imageUrl.isEmpty() && imageName.isEmpty()) {
            imageUrl = UserProfile.text(entry.saved, "imageUrl");
            imageName = UserProfile.text(entry.saved, "imageName");
        }

        Timestamp time = entry.saved.getTimestamp("registeredAt",
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);

        return new JoinedEvent(eventId,
                UserProfile.text(details, "title"),
                UserProfile.text(details, "category"),
                UserProfile.text(details, "dateAndLocation"),
                hasEvent ? price(entry.event) : "",
                imageUrl, imageName,
                time != null ? time.toDate().getTime() : 0,
                status(entry));
    }

    private static String price(DocumentSnapshot event) {
        String text = UserProfile.text(event, "priceText");
        if (!text.isEmpty()) return text;
        Object amount = event.get("priceAmount");
        if (!(amount instanceof Number)) return "";
        long value = ((Number) amount).longValue();
        return value == 0 ? "Free Entry" : "₹" + value;
    }

    private static JoinedEvent.Status status(Entry entry) {
        // "Doesn't exist" is trusted only when it comes from the server
        if (entry.event != null && !entry.event.exists()
                && !entry.event.getMetadata().isFromCache()) {
            return JoinedEvent.Status.EVENT_REMOVED;
        }
        if (entry.registrationFailed) return JoinedEvent.Status.UNKNOWN;
        if (entry.registration == null) return JoinedEvent.Status.CHECKING;
        if (!entry.registration.exists()) {
            return entry.registration.getMetadata().isFromCache()
                    ? JoinedEvent.Status.CHECKING : JoinedEvent.Status.NOT_FOUND;
        }
        return Boolean.TRUE.equals(entry.registration.get("checkedIn"))
                ? JoinedEvent.Status.ATTENDED : JoinedEvent.Status.REGISTERED;
    }
}
