package com.example.festivehub;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.FutureTarget;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Uploads a profile photo:
 * 1) resize the picked image  2) upload it to Cloudinary
 * 3) get the secure_url link  4) save the link in users/{uid}.profileImageUrl
 *
 * There is one shared instance, so an upload keeps running if the Profile screen is
 * rotated or closed. All methods must be called on the main thread.
 */
public class ProfilePhotoUploader {

    /** The Profile screen implements this to show progress and results. */
    public interface Listener {
        void onProgress(String uid, int percent); // -1 = percent not known

        void onSuccess(String uid, String url, String message);

        void onError(String uid, String message, boolean canRetry);
    }

    private static final String TAG = "ProfilePhotoUploader";
    private static final int MAX_SIZE_PX = 1024;
    private static final long UPLOAD_LIMIT_MS = 90_000;
    private static final long SAVE_WAIT_MS = 30_000;

    private static final ProfilePhotoUploader INSTANCE = new ProfilePhotoUploader();

    public static ProfilePhotoUploader get() {
        return INSTANCE;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService background = Executors.newSingleThreadExecutor();

    private Listener listener;
    private final ExecutorService network = Executors.newCachedThreadPool();
    private CloudinaryUploader activeUpload;
    private String uploadedUrl;     // set when Cloudinary has the image, so Retry only saves
    private Runnable pendingResult; // a result that arrived while no screen was open
    private byte[] lastImage;       // kept for "Retry"
    private String uid;
    private boolean busy;
    private int percent = -1;
    private int jobId;              // changes for every job, so old callbacks are ignored

    private ProfilePhotoUploader() {
    }

    public boolean isBusy() {
        return busy;
    }

    public void attach(Listener newListener) {
        listener = newListener;
        if (busy) {
            listener.onProgress(uid, percent);
        } else if (pendingResult != null) {
            Runnable result = pendingResult;
            pendingResult = null;
            result.run();
        }
    }

    public void detach(Listener oldListener) {
        if (listener == oldListener) {
            listener = null;
        }
    }

    public void start(Context context, String userId, Uri imageUri) {
        if (busy) return;
        Context app = context.getApplicationContext();
        int job = begin(userId);
        lastImage = null;
        uploadedUrl = null;

        background.execute(() -> {
            FutureTarget<Bitmap> target = null;
            try {
                // Glide shrinks large photos and also fixes camera rotation
                target = Glide.with(app)
                        .asBitmap()
                        .load(imageUri)
                        .diskCacheStrategy(DiskCacheStrategy.NONE)
                        .skipMemoryCache(true)
                        .centerInside()
                        .submit(MAX_SIZE_PX, MAX_SIZE_PX);

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!target.get().compress(Bitmap.CompressFormat.JPEG, 85, out)) {
                    throw new IllegalStateException("Compression failed");
                }
                byte[] image = out.toByteArray();

                main.post(() -> {
                    if (job != jobId) return;
                    lastImage = image;
                    upload(app, job);
                });
            } catch (Exception e) {
                Log.e(TAG, "Couldn't read image", e);
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                main.post(() -> fail(job,
                        "Couldn't open this image. Please choose another one.", false));
            } finally {
                if (target != null) Glide.with(app).clear(target);
            }
        });
    }

    /** Tries again. If the image is already on Cloudinary, only the link is saved. */
    public void retry(Context context, String userId) {
        if (busy || !userId.equals(uid) || (lastImage == null && uploadedUrl == null)) return;
        int job = begin(userId);
        if (uploadedUrl != null) {
            saveUrl(job, uploadedUrl);
        } else {
            upload(context.getApplicationContext(), job);
        }
    }

    /** Called on logout. */
    public void cancel() {
        jobId++;
        stop(activeUpload);
        activeUpload = null;
        uploadedUrl = null;
        busy = false;
        lastImage = null;
        pendingResult = null;
    }

    private int begin(String userId) {
        uid = userId;
        busy = true;
        pendingResult = null;
        publishProgress(-1);
        return ++jobId;
    }

    private void upload(Context app, int job) {
        if (!isOnline(app)) {
            fail(job, "No internet connection. Connect and try again.", true);
            return;
        }

        if (!CloudinaryUploader.isConfigured()) {
            fail(job, "Cloudinary isn't set up. Add your cloud name and upload preset "
                    + "in CloudinaryUploader.java.", false);
            return;
        }

        byte[] image = lastImage;
        CloudinaryUploader uploader = new CloudinaryUploader();
        activeUpload = uploader;

        // Stops an upload that hangs on a very bad connection
        Runnable tooSlow = () -> {
            if (job != jobId) return;
            stop(uploader);
            fail(job, "Upload is taking too long. Check your internet and try again.", true);
            jobId++; // ignore anything this upload reports later
        };
        main.postDelayed(tooSlow, UPLOAD_LIMIT_MS);

        network.execute(() -> {
            try {
                String url = uploader.upload(image, value -> main.post(() -> {
                    if (job == jobId && busy) publishProgress(value);
                }));
                main.post(() -> {
                    main.removeCallbacks(tooSlow);
                    if (job != jobId) return;
                    activeUpload = null;
                    uploadedUrl = url;
                    publishProgress(-1);
                    saveUrl(job, url);
                });
            } catch (Exception e) { // an error here must not crash the app
                Log.e(TAG, "Upload failed", e);
                String message = e instanceof CloudinaryUploader.CloudinaryException
                        ? "Cloudinary: " + e.getMessage()
                        : "Upload failed. Check your internet connection.";
                main.post(() -> {
                    main.removeCallbacks(tooSlow);
                    fail(job, message, true);
                });
            }
        });
    }

    // Closing a connection is network work, so it runs off the main thread
    private void stop(CloudinaryUploader uploader) {
        if (uploader != null) network.execute(uploader::cancel);
    }

    private void saveUrl(int job, String url) {
        if (job != jobId) return;
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current == null || !current.getUid().equals(uid)) {
            fail(job, "You were logged out. Photo not saved.", false);
            return;
        }

        // If the internet drops now, Firestore keeps the change and sends it later
        Runnable slowNetwork = () -> succeed(job, url,
                "Photo uploaded. Your profile will finish saving when the internet returns.");
        main.postDelayed(slowNetwork, SAVE_WAIT_MS);

        // update() changes only this field. It keeps role and other details,
        // and never creates a new document.
        FirebaseFirestore.getInstance().collection(UserProfile.COLLECTION).document(uid)
                .update(UserProfile.IMAGE_URL, url)
                .addOnSuccessListener(unused -> {
                    main.removeCallbacks(slowNetwork);
                    succeed(job, url, "Profile photo updated");
                })
                .addOnFailureListener(e -> {
                    main.removeCallbacks(slowNetwork);
                    Log.e(TAG, "Saving URL failed", e);
                    fail(job, messageFor(e), true);
                });
    }

    private void publishProgress(int value) {
        percent = value;
        if (listener != null) listener.onProgress(uid, value);
    }

    private void succeed(int job, String url, String message) {
        if (job != jobId || !busy) return;
        busy = false;
        lastImage = null;
        uploadedUrl = null;
        String owner = uid;
        deliver(() -> listener.onSuccess(owner, url, message));
    }

    private void fail(int job, String message, boolean canRetry) {
        if (job != jobId) return;
        busy = false;
        String owner = uid;
        deliver(() -> listener.onError(owner, message, canRetry));
    }

    private void deliver(Runnable result) {
        if (listener != null) {
            result.run();
        } else {
            pendingResult = result;
        }
    }

    private static boolean isOnline(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return true; // let Firebase report the error
        Network network = manager.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        return capabilities != null
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private static String messageFor(Exception e) {
        if (e instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) e).getCode();
            if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return "Permission denied while saving. Check Firestore rules.";
            }
            if (code == FirebaseFirestoreException.Code.NOT_FOUND) {
                return "Your profile record is missing. Reopen Profile and try again.";
            }
        }
        return "Couldn't save photo: " + e.getMessage();
    }
}
