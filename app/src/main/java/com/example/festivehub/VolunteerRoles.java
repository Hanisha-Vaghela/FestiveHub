package com.example.festivehub;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Admin only. Changes a registered user's role and keeps the volunteers records in step.
 * Each change is one batch, so the role and the records are saved together or not at all.
 * Reads come from the server, so these need an internet connection.
 */
final class VolunteerRoles {

    private static final String VOLUNTEERS = "volunteers";

    private VolunteerRoles() {
    }

    private static Task<QuerySnapshot> recordsOf(FirebaseFirestore db, String email) {
        return db.collection(VOLUNTEERS).whereIn("email", emails(email)).get(Source.SERVER);
    }

    private static List<String> emails(String email) {
        return Arrays.asList(email, email.toLowerCase(Locale.ROOT));
    }

    /** Makes this user a volunteer and saves the chosen event (it can be empty). */
    static Task<Void> makeVolunteer(String uid, String name, String mobile, String email,
                                    String event, String editingId) {
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        return recordsOf(db, email).continueWithTask(task -> {
            if (!task.isSuccessful()) return Tasks.forException(errorOf(task));

            Map<String, String> records = new LinkedHashMap<>();
            for (DocumentSnapshot doc : task.getResult().getDocuments()) {
                records.put(doc.getId(), UserProfile.text(doc, "assignedEvent"));
            }
            String target = VolunteerPlan.target(records, editingId, event);
            if (target.equals(VolunteerPlan.DUPLICATE)) {
                return Tasks.forException(
                        new Exception("This user is already assigned to that event"));
            }

            WriteBatch batch = db.batch();
            if (!target.equals(VolunteerPlan.NO_RECORD)) {
                Map<String, Object> data = new HashMap<>();
                data.put("name", name);
                data.put("mobile", mobile);
                data.put("email", email.toLowerCase(Locale.ROOT)); // same as the login email
                data.put("assignedEvent", event);

                DocumentReference ref;
                if (target.equals(VolunteerPlan.NEW_RECORD)) {
                    ref = db.collection(VOLUNTEERS).document();
                    data.put("createdAt", FieldValue.serverTimestamp());
                } else {
                    ref = db.collection(VOLUNTEERS).document(target);
                }
                batch.set(ref, data, SetOptions.merge());
            }
            batch.update(db.collection(UserProfile.COLLECTION).document(uid),
                    UserProfile.ROLE, "volunteer");
            return batch.commit();
        });
    }

    /** Makes this user a normal user and removes all of their event assignments. */
    static Task<Void> makeNormalUser(String uid, String email) {
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        return recordsOf(db, email).continueWithTask(task -> {
            if (!task.isSuccessful()) return Tasks.forException(errorOf(task));

            WriteBatch batch = db.batch();
            for (DocumentSnapshot doc : task.getResult().getDocuments()) {
                batch.delete(doc.getReference());
            }
            batch.update(db.collection(UserProfile.COLLECTION).document(uid),
                    UserProfile.ROLE, "user");
            return batch.commit();
        });
    }

    /**
     * Removes one assignment. If it was the person's last one, they become a normal user.
     * The result is true in that case.
     */
    static Task<Boolean> removeRecord(DocumentSnapshot record) {
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        String email = UserProfile.text(record, "email");
        if (email.isEmpty()) {
            return record.getReference().delete().continueWithTask(task ->
                    task.isSuccessful() ? Tasks.forResult(false)
                            : Tasks.forException(errorOf(task)));
        }

        return recordsOf(db, email).continueWithTask(recordsTask -> {
            if (!recordsTask.isSuccessful()) return Tasks.forException(errorOf(recordsTask));

            boolean last = true;
            for (DocumentSnapshot doc : recordsTask.getResult().getDocuments()) {
                if (!doc.getId().equals(record.getId())) last = false;
            }
            boolean wasLast = last;

            return db.collection(UserProfile.COLLECTION)
                    .whereIn(UserProfile.EMAIL, emails(email)).get(Source.SERVER)
                    .continueWithTask(usersTask -> {
                        if (!usersTask.isSuccessful()) {
                            return Tasks.forException(errorOf(usersTask));
                        }
                        WriteBatch batch = db.batch();
                        batch.delete(record.getReference());
                        boolean changed = false;
                        if (wasLast) {
                            for (DocumentSnapshot user : usersTask.getResult().getDocuments()) {
                                // Only volunteers are changed. An admin is never touched.
                                if (UserProfile.text(user, UserProfile.ROLE)
                                        .equalsIgnoreCase("volunteer")) {
                                    batch.update(user.getReference(), UserProfile.ROLE, "user");
                                    changed = true;
                                }
                            }
                        }
                        boolean becameUser = changed;
                        return batch.commit().continueWithTask(commit ->
                                commit.isSuccessful() ? Tasks.forResult(becameUser)
                                        : Tasks.forException(errorOf(commit)));
                    });
        });
    }

    private static Exception errorOf(Task<?> task) {
        Exception e = task.getException();
        return e != null ? e : new Exception("Request cancelled");
    }
}
