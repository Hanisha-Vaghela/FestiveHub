package com.example.festivehub;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Uploads event photos one at a time:
 * Cloudinary first, then the link, file path and event link are saved in
 * events/{eventId}/gallery/{imageId}.
 *
 * There is one shared instance, so uploads continue if the screen is rotated or closed
 * (but not if the app is closed). Call its methods on the main thread.
 */
public class GalleryUploader {

    public interface Listener {
        /** Called when the status changes. Read isBusy() and getStatus(). */
        void onUploadChanged();

        /** Called once when a batch ends. */
        void onUploadFinished(String eventId, String message, boolean canRetry);
    }

    private static final String TAG = "GalleryUploader";
    private static final int MAX_SIZE_PX = 1600;
    private static final long UPLOAD_LIMIT_MS = 90_000;
    private static final long SAVE_WAIT_MS = 20_000;

    /** One selected photo. result is set once Cloudinary has it, so Retry won't upload twice. */
    private static class Item {
        final Uri uri;
        CloudinaryUploader.Result result;
        DocumentReference ref;

        Item(Uri uri) {
            this.uri = uri;
        }
    }

    private static final GalleryUploader INSTANCE = new GalleryUploader();

    public static GalleryUploader get() {
        return INSTANCE;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final List<Item> queue = new ArrayList<>();
    private final List<Item> failed = new ArrayList<>();

    private Context app;
    private Listener listener;
    private String eventId, eventTitle, uid, role;
    private String status = "";
    private String lastError = "";
    private Runnable pendingResult;
    private boolean busy;
    private boolean savePending; // at least one record is waiting for the internet
    private int total, done;

    private GalleryUploader() {
    }

    public boolean isBusy() {
        return busy;
    }

    public String getEventId() {
        return eventId;
    }

    public String getStatus() {
        return status;
    }

    public void attach(Listener newListener) {
        listener = newListener;
        listener.onUploadChanged();
        if (!busy && pendingResult != null) {
            Runnable result = pendingResult;
            pendingResult = null;
            result.run();
        }
    }

    public void detach(Listener oldListener) {
        if (listener == oldListener) listener = null;
    }

    public void start(Context context, String eventId, String eventTitle, String uid,
                      String role, List<Uri> uris) {
        if (busy || uris.isEmpty()) return;
        this.app = context.getApplicationContext();
        this.eventId = eventId;
        this.eventTitle = eventTitle;
        this.uid = uid;
        this.role = role;
        List<Item> items = new ArrayList<>();
        for (Uri uri : uris) items.add(new Item(uri));
        run(items);
    }

    /** Tries the failed photos of the last batch again. */
    public void retry() {
        if (busy || failed.isEmpty()) return;
        run(new ArrayList<>(failed));
    }

    private void run(List<Item> items) {
        queue.clear();
        queue.addAll(items);
        failed.clear();
        pendingResult = null;
        lastError = "";
        savePending = false;
        total = items.size();
        done = 0;
        busy = true;
        next();
    }

    private void next() {
        if (queue.isEmpty()) {
            finish();
            return;
        }
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || !user.getUid().equals(uid)) { // logged out or switched account
            queue.clear();
            failed.clear();
            busy = false;
            status = "";
            if (listener != null) listener.onUploadChanged();
            return;
        }
        Item item = queue.remove(0);
        if (item.result != null) {
            save(item);
        } else {
            upload(item);
        }
    }

    private void upload(Item item) {
        setStatus("Uploading photo " + (done + 1) + " of " + total + "...");
        CloudinaryUploader uploader = new CloudinaryUploader();
        boolean[] ended = {false}; // only used on the main thread

        Runnable tooSlow = () -> {
            if (ended[0]) return;
            ended[0] = true;
            worker.execute(uploader::cancel);
            itemFailed(item, "Upload took too long. Check your internet.");
        };
        main.postDelayed(tooSlow, UPLOAD_LIMIT_MS);

        worker.execute(() -> {
            CloudinaryUploader.Result result = null;
            String error = null;
            try {
                byte[] jpeg;
                try {
                    jpeg = ImageCompressor.toJpeg(app, item.uri, MAX_SIZE_PX);
                } catch (Exception e) {
                    throw new IllegalStateException("A selected image couldn't be opened.", e);
                }
                result = uploader.uploadFile(jpeg, percent -> { });
            } catch (CloudinaryUploader.CloudinaryException e) {
                error = "Cloudinary: " + e.getMessage();
            } catch (IllegalStateException e) {
                error = e.getMessage();
            } catch (Exception e) {
                Log.e(TAG, "Upload failed", e);
                error = "Upload failed. Check your internet connection.";
            }
            CloudinaryUploader.Result uploaded = result;
            String message = error;
            main.post(() -> {
                if (ended[0]) return;
                ended[0] = true;
                main.removeCallbacks(tooSlow);
                if (uploaded == null) {
                    itemFailed(item, message);
                } else {
                    item.result = uploaded;
                    save(item);
                }
            });
        });
    }

    private void save(Item item) {
        setStatus("Saving photo " + (done + 1) + " of " + total + "...");
        if (item.ref == null) {
            // The same document is reused on Retry, so a photo is never listed twice
            item.ref = FirebaseFirestore.getInstance().collection("events").document(eventId)
                    .collection("gallery").document();
        }

        Map<String, Object> data = new HashMap<>();
        data.put("imageId", item.ref.getId());
        data.put("imageUrl", item.result.url);           // link used to show the photo
        data.put("filePath", item.result.filePath);      // Cloudinary file path (public ID)
        data.put("eventId", eventId);
        data.put("eventTitle", eventTitle);
        data.put("eventPath", "events/" + eventId);      // link to the event document
        data.put("uploadedBy", uid);
        data.put("uploaderRole", role);
        data.put("uploadedAt", FieldValue.serverTimestamp());

        boolean[] ended = {false};
        // Offline, Firestore waits for the server, but it keeps the write while the app runs
        Runnable slow = () -> {
            if (ended[0]) return;
            ended[0] = true;
            savePending = true;
            done++;
            next();
        };
        main.postDelayed(slow, SAVE_WAIT_MS);

        item.ref.set(data)
                .addOnSuccessListener(unused -> {
                    if (ended[0]) return;
                    ended[0] = true;
                    main.removeCallbacks(slow);
                    done++;
                    next();
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Saving photo record failed", e);
                    if (ended[0]) return;
                    ended[0] = true;
                    main.removeCallbacks(slow);
                    itemFailed(item, "Couldn't save in Firebase: " + e.getMessage());
                });
    }

    private void itemFailed(Item item, String message) {
        failed.add(item);
        lastError = message;
        done++;
        next();
    }

    private void finish() {
        busy = false;
        status = "";
        String message;
        if (!failed.isEmpty()) {
            message = failed.size() + " of " + total + " photo(s) failed.\n" + lastError;
        } else if (savePending) {
            message = "Photos uploaded. Saving will finish when the internet returns. "
                    + "Keep the app open.";
        } else {
            message = total + " photo(s) added to the gallery";
        }
        boolean canRetry = !failed.isEmpty();
        String finishedEvent = eventId;
        Runnable result = () -> listener.onUploadFinished(finishedEvent, message, canRetry);
        if (listener != null) {
            listener.onUploadChanged();
            result.run();
        } else {
            pendingResult = result;
        }
    }

    private void setStatus(String text) {
        status = text;
        if (listener != null) listener.onUploadChanged();
    }
}
