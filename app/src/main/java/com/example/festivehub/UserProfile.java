package com.example.festivehub;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;

import java.util.HashMap;
import java.util.Map;

/**
 * One place for the structure of users/{uid}.
 * "contact" is the profile phone field. "mobile" holds the same value because
 * event registration (Event_Detail) and older accounts use it.
 */
public final class UserProfile {

    public static final String COLLECTION = "users";

    public static final String UID = "uid";
    public static final String NAME = "name";
    public static final String EMAIL = "email";
    public static final String CONTACT = "contact";
    public static final String MOBILE = "mobile";
    public static final String IMAGE_URL = "profileImageUrl";
    public static final String ROLE = "role";
    public static final String CREATED_AT = "createdAt";

    private UserProfile() {
    }

    /** Reads a field as text. A missing field gives "" and a wrong type doesn't crash. */
    public static String text(DocumentSnapshot doc, String field) {
        Object value = doc.get(field);
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** New accounts have "contact". Old accounts only have "mobile". */
    public static String contact(DocumentSnapshot doc) {
        String contact = text(doc, CONTACT);
        return contact.isEmpty() ? text(doc, MOBILE) : contact;
    }

    public static boolean needsRepair(DocumentSnapshot doc, FirebaseUser user) {
        return !doc.exists()
                || text(doc, ROLE).isEmpty()
                || !missingFields(doc, user).isEmpty();
    }

    /**
     * Adds only the missing profile fields to users/{uid}, creating the document if needed.
     * An existing role is never changed. Needs an internet connection.
     */
    public static Task<Void> repair(FirebaseUser user) {
        DocumentReference ref = FirebaseFirestore.getInstance()
                .collection(COLLECTION).document(user.getUid());

        // Read from the server, so an old cached copy can't mislead us
        return ref.get(Source.SERVER).continueWithTask(readTask -> {
            if (!readTask.isSuccessful()) {
                return Tasks.forException(errorOf(readTask));
            }
            DocumentSnapshot doc = readTask.getResult();
            if (!needsRepair(doc, user)) {
                return Tasks.forResult(null);
            }
            if (!text(doc, ROLE).isEmpty()) {
                return write(ref, user, null);
            }
            // A missing role is always filled with "user". Only an admin makes volunteers.
            return write(ref, user, "user");
        });
    }

    // A transaction re-reads the document just before writing
    private static Task<Void> write(DocumentReference ref, FirebaseUser user, String newRole) {
        return ref.getFirestore().runTransaction(transaction -> {
            DocumentSnapshot doc = transaction.get(ref);
            Map<String, Object> changes = missingFields(doc, user);

            if (newRole != null && text(doc, ROLE).isEmpty()) {
                changes.put(ROLE, newRole);
            }

            if (!doc.exists()) {
                changes.put(CREATED_AT, FieldValue.serverTimestamp());
                transaction.set(ref, changes);
            } else if (!changes.isEmpty()) {
                transaction.update(ref, changes); // other fields stay as they are
            }
            return null;
        });
    }

    // Profile fields (except role) that are absent or can be filled from known data
    //map name and value ne store karse before saving to fire store
    private static Map<String, Object> missingFields(DocumentSnapshot doc, FirebaseUser user) {
        Map<String, Object> changes = new HashMap<>();
        String authEmail = user.getEmail() != null ? user.getEmail() : "";
        String phone = contact(doc);

        if (!user.getUid().equals(text(doc, UID))) {
            changes.put(UID, user.getUid());
        }
        if (doc.get(NAME) == null) {
            String displayName = user.getDisplayName();
            changes.put(NAME, displayName != null ? displayName : "");
        }
        if (doc.get(EMAIL) == null || (text(doc, EMAIL).isEmpty() && !authEmail.isEmpty())) {
            changes.put(EMAIL, authEmail);
        }
        if (doc.get(CONTACT) == null || (text(doc, CONTACT).isEmpty() && !phone.isEmpty())) {
            changes.put(CONTACT, phone);
        }
        if (doc.get(MOBILE) == null || (text(doc, MOBILE).isEmpty() && !phone.isEmpty())) {
            changes.put(MOBILE, phone);
        }
        if (doc.get(IMAGE_URL) == null) {
            changes.put(IMAGE_URL, "");
        }
        return changes;
    }

    private static Exception errorOf(Task<?> task) {
        Exception e = task.getException();
        return e != null ? e : new Exception("Request cancelled");
    }
}
