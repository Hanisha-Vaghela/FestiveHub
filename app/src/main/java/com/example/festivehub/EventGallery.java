package com.example.festivehub;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Gallery of one event. Open it with the "eventId" extra.
 * Everyone who is logged in can view. Admins can upload to any event,
 * volunteers only to events assigned to them.
 */
public class EventGallery extends AppCompatActivity implements GalleryUploader.Listener {

    private static final int MAX_PICK = 10;

    private TextView tvTitle, tvEmpty, tvStatus ;
    private Button btnUpload;
    private ProgressBar progress;

    private final List<GalleryImage> images = new ArrayList<>();
    private GalleryAdapter adapter;

    private FirebaseFirestore db;
    private FirebaseUser user;
    private ListenerRegistration galleryListener;

    private String eventId;
    private String eventTitle = "";
    private String role = "user";
    private boolean canUpload = false;
    private List<Uri> waitingPick; // picked while permission was still loading

    private final ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(
                    new ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK),
                    this::onPhotosPicked);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_event_gallery);

        tvTitle = findViewById(R.id.gallery_title);
        tvEmpty = findViewById(R.id.gallery_empty);
        tvStatus = findViewById(R.id.gallery_status);
        btnUpload = findViewById(R.id.gallery_btn_upload);
        progress = findViewById(R.id.gallery_progress);

//        tvCaption = findViewById(R.id.tvCaption);
        findViewById(R.id.gallery_back).setOnClickListener(v -> finish());

        db = FirebaseFirestore.getInstance();
        user = FirebaseAuth.getInstance().getCurrentUser();
        eventId = getIntent().getStringExtra("eventId");
        if (user == null || eventId == null || eventId.isEmpty()) {
            Toast.makeText(this, user == null ? "Please login first" : "Event not found",
                    Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        adapter = new GalleryAdapter(images, this::showImage);
        RecyclerView grid = findViewById(R.id.gallery_rv);
        int columns = Math.max(2, getResources().getConfiguration().screenWidthDp / 180);
        grid.setLayoutManager(new GridLayoutManager(this, columns));
        grid.setAdapter(adapter);

        btnUpload.setOnClickListener(v -> picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build()));

        loadEventAndPermission();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (adapter == null) return;
        listenToGallery();
        GalleryUploader.get().attach(this);
    }

    @Override
    protected void onStop() {
        GalleryUploader.get().detach(this);
        if (galleryListener != null) {
            galleryListener.remove();
            galleryListener = null;
        }
        super.onStop();
    }

    // ---------- Who may upload ----------

    private void loadEventAndPermission() {
        db.collection("events").document(eventId).get()
                .addOnSuccessListener(this, event -> {
                    if (!event.exists()) {
                        Toast.makeText(this, "This event no longer exists", Toast.LENGTH_SHORT).show();
                        finish();
                        return;
                    }
                    eventTitle = UserProfile.text(event, "title");
                    tvTitle.setText(eventTitle.isEmpty() ? "Event Gallery" : eventTitle);
                    checkRole();
                })
                .addOnFailureListener(this, e -> toast("Couldn't load event: " + e.getMessage()));
    }

    private void checkRole() {
        db.collection(UserProfile.COLLECTION).document(user.getUid()).get()
                .addOnSuccessListener(this, doc -> {
                    role = UserProfile.text(doc, UserProfile.ROLE).toLowerCase(Locale.ROOT);
                    if (role.equals("admin")) {
                        allowUpload();
                    } else if (role.equals("volunteer")) {
                        checkAssignment();
                    }
                })
                .addOnFailureListener(this,
                        e -> toast("Couldn't check upload permission: " + e.getMessage()));
    }

    // The same assignment rule as the QR scanner: volunteers.assignedEvent = event title
    private void checkAssignment() {
        String email = user.getEmail();
        if (email == null) return;
        db.collection("volunteers")
                .whereIn("email", Arrays.asList(email, email.toLowerCase(Locale.ROOT)))
                .get()
                .addOnSuccessListener(this, snapshot -> {
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        String assigned = UserProfile.text(doc, "assignedEvent");
                        if (!assigned.isEmpty() && assigned.equalsIgnoreCase(eventTitle.trim())) {
                            allowUpload();
                            return;
                        }
                    }
                })
                .addOnFailureListener(this,
                        e -> toast("Couldn't check your assignment: " + e.getMessage()));
    }

    private void allowUpload() {
        canUpload = true;
        btnUpload.setVisibility(View.VISIBLE);
        onUploadChanged();
        if (waitingPick != null) {
            List<Uri> uris = waitingPick;
            waitingPick = null;
            onPhotosPicked(uris);
        }
    }

    // ---------- Show photos ----------

    private void listenToGallery() {
        tvEmpty.setText("Loading photos...");
        tvEmpty.setVisibility(images.isEmpty() ? View.VISIBLE : View.GONE);

        galleryListener = db.collection("events").document(eventId).collection("gallery")
                .orderBy("uploadedAt", Query.Direction.DESCENDING)
                .addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                    if (error != null) {
                        tvEmpty.setText("Couldn't load photos: " + error.getMessage()
                                + "\nOpen the gallery again to retry.");
                        tvEmpty.setVisibility(View.VISIBLE);
                        return;
                    }
                    if (snapshot == null) return;
                    images.clear();
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        GalleryImage image = GalleryImage.from(doc);
                        if (!image.imageUrl.isEmpty()) images.add(image);
                    }
                    adapter.notifyDataSetChanged();
                    // An empty cache doesn't prove that the gallery is empty
                    tvEmpty.setText(snapshot.getMetadata().isFromCache()
                            ? "Loading photos...\nCheck your internet if this takes long."
                            : "No photos for this event yet.");
                    tvEmpty.setVisibility(images.isEmpty() ? View.VISIBLE : View.GONE);
                });
    }

    private void showImage(GalleryImage image) {
        ImageView full = new ImageView(this);
        full.setAdjustViewBounds(true);
        full.setContentDescription("Event photo");
        full.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Glide.with(this).load(image.imageUrl)
                .error(android.R.drawable.ic_menu_report_image)
                .into(full);

        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setView(full)
                .setPositiveButton("Close", null);
        // Admins can remove any photo, uploaders only their own
        if (role.equals("admin") || (canUpload && user.getUid().equals(image.uploadedBy))) {
            dialog.setNeutralButton("Remove", (d, which) -> confirmRemove(image));
        }
        dialog.show();
    }

    private void confirmRemove(GalleryImage image) {
        new AlertDialog.Builder(this)
                .setTitle("Remove photo?")
                .setMessage("It will be removed from this gallery. The file stays in Cloudinary.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, which) ->
                        db.collection("events").document(eventId).collection("gallery")
                                .document(image.id).delete()
                                .addOnFailureListener(this,
                                        e -> toast("Couldn't remove: " + e.getMessage())))
                .show();
    }

    // ---------- Upload ----------

    private void onPhotosPicked(List<Uri> uris) {
        if (uris.isEmpty()) return;
        // If Android recreated this screen, permission may still be loading
        if (!canUpload) {
            waitingPick = uris; // allowUpload() will start it
            return;
        }
        // Older phones use a file picker that doesn't enforce the limit
        if (uris.size() > MAX_PICK) {
            uris = new ArrayList<>(uris.subList(0, MAX_PICK));
            toast("Only the first " + MAX_PICK + " photos will be uploaded.");
        }
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current == null) return;
        GalleryUploader.get().start(this, eventId, eventTitle, current.getUid(), role, uris);
    }

    @Override
    public void onUploadChanged() {
        GalleryUploader uploader = GalleryUploader.get();
        boolean busy = uploader.isBusy();
        boolean here = busy && eventId.equals(uploader.getEventId());
        progress.setVisibility(here ? View.VISIBLE : View.GONE);
        tvStatus.setVisibility(here ? View.VISIBLE : View.GONE);
        tvStatus.setText(uploader.getStatus());
        btnUpload.setEnabled(!busy);
        btnUpload.setAlpha(busy ? 0.5f : 1f);
        btnUpload.setText(busy && !here ? "Another upload is running" : "+ Upload Photos");
    }

    @Override
    public void onUploadFinished(String finishedEventId, String message, boolean canRetry) {
        if (!canRetry) {
            toast(message);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Upload problem")
                .setMessage(message)
                .setNegativeButton("Close", null)
                .setPositiveButton("Retry", (d, which) -> GalleryUploader.get().retry())
                .show();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
