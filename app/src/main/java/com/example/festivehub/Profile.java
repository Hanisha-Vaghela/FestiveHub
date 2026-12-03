package com.example.festivehub;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.ArrayList;
import java.util.List;

public class Profile extends AppCompatActivity implements ProfilePhotoUploader.Listener,
        RegisteredEventAdapter.Listener, JoinedEventsLoader.Callback {

    TextView tvBack, tvAvatar, tvName, tvEmail, tvMobile, tvNoEvents;
    RecyclerView rvRegistered;
    Button btnLogout, btnAdmin, btnEditProfile;

    FirebaseAuth auth;
    FirebaseFirestore db;

    private final ArrayList<JoinedEvent> joinedEvents = new ArrayList<>();
    private RegisteredEventAdapter adapter;
    private JoinedEventsLoader eventsLoader;
    private Button btnEventsAction;
    private boolean eventsConfirmed = false;
    private String eventsError = null;
    String currentUserRole = "user";
    private ImageView ivAvatar;
    private boolean repairTried = false;

    private Button btnPhoto;
    private ProgressBar photoProgress;
    private TextView tvPhotoStatus;
    private String currentImageUrl = "";

    // Opens the phone's photo picker. No storage permission is needed.
    // It must be registered here, before the screen starts.
    private final ActivityResultLauncher<PickVisualMediaRequest> photoPicker =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(),
                    this::onPhotoPicked);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        tvBack = findViewById(R.id.profile_back);
        tvAvatar = findViewById(R.id.profile_avatar);
        ivAvatar = findViewById(R.id.profile_avatar_image);
        btnPhoto = findViewById(R.id.profile_btn_photo);
        photoProgress = findViewById(R.id.profile_photo_progress);
        tvPhotoStatus = findViewById(R.id.profile_photo_status);
        tvName = findViewById(R.id.profile_name);
        tvEmail = findViewById(R.id.profile_email);
        tvMobile = findViewById(R.id.profile_mobile);
        tvNoEvents = findViewById(R.id.profile_no_events);
        rvRegistered = findViewById(R.id.profile_rv_events);
        btnLogout = findViewById(R.id.profile_btn_logout);
        btnAdmin = findViewById(R.id.profile_btn_admin);
        btnEditProfile = findViewById(R.id.profile_btn_edit);
        btnEventsAction = findViewById(R.id.profile_btn_events_action);

        auth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();

        FirebaseUser user = auth.getCurrentUser();
        if (user == null) {
            goToLogin();
            return;
        }

        btnPhoto.setOnClickListener(v -> openGallery());
        findViewById(R.id.profile_avatar_container).setOnClickListener(v -> openGallery());

        if (tvBack != null) {
            tvBack.setOnClickListener(v -> finish());
        }
        if (btnAdmin != null) {
            btnAdmin.setOnClickListener(v -> startActivity(new Intent(Profile.this, AdminDashboard.class)));
        }
        if (btnEditProfile != null) {
            btnEditProfile.setOnClickListener(v -> startActivity(new Intent(Profile.this, EditProfile.class)));
        }
        if (btnLogout != null) {
            btnLogout.setOnClickListener(v -> {
                eventsLoader.stop(); // avoids a permission error after sign out
                ProfilePhotoUploader.get().cancel();
                auth.signOut();
                Toast.makeText(this, "Logged out", Toast.LENGTH_SHORT).show();
                goToLogin();
            });
        }

        adapter = new RegisteredEventAdapter(joinedEvents, this);
        rvRegistered.setLayoutManager(new LinearLayoutManager(this));
        rvRegistered.setAdapter(adapter);
        eventsLoader = new JoinedEventsLoader(this);
        btnEventsAction.setOnClickListener(v -> onEventsAction());

        showBasicInfo(user);
        updateEventsSection();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (auth.getCurrentUser() != null) {
            startEventsLoader();
            setUploading(ProfilePhotoUploader.get().isBusy());
            ProfilePhotoUploader.get().attach(this);
        }
    }

    @Override
    protected void onStop() {
        ProfilePhotoUploader.get().detach(this);
        if (eventsLoader != null) eventsLoader.stop();
        super.onStop();
    }

    // Runs on first open and again after returning from EditProfile
    @Override
    protected void onResume() {
        super.onResume();
        FirebaseUser user = auth.getCurrentUser();
        if (user != null) {
            repairTried = false;
            loadProfile(user);
        }
    }

    private void showBasicInfo(FirebaseUser user) {
        String email = user.getEmail() != null ? user.getEmail() : "";
        if (tvEmail != null) tvEmail.setText(email);
        setName(email.contains("@") ? email.substring(0, email.indexOf("@")) : "User");
        if (tvMobile != null) tvMobile.setText("Not added");
    }

    private void setName(String name) {
        if (tvName != null) tvName.setText(name);
        if (tvAvatar != null) tvAvatar.setText(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase());
    }

    private void loadProfile(FirebaseUser user) {
        db.collection(UserProfile.COLLECTION).document(user.getUid()).get()
                .addOnSuccessListener(this, doc -> {
                    if (doc.exists()) {
                        showProfile(doc);
                    }
                    if (UserProfile.needsRepair(doc, user) && !repairTried) {
                        repairTried = true;
                        repairProfile(user);
                    }
                })
                .addOnFailureListener(this, e -> Toast.makeText(this,
                        "Couldn't load profile: " + e.getMessage(), Toast.LENGTH_LONG).show());
    }

    // Adds missing fields (or the whole document), then shows the saved result
    private void repairProfile(FirebaseUser user) {
        UserProfile.repair(user)
                .addOnSuccessListener(this, unused -> loadProfile(user))
                .addOnFailureListener(this, e -> Toast.makeText(this,
                        "Couldn't complete profile: " + e.getMessage(), Toast.LENGTH_LONG).show());
    }

    private void showProfile(DocumentSnapshot doc) {
        String name = UserProfile.text(doc, UserProfile.NAME);
        String email = UserProfile.text(doc, UserProfile.EMAIL);
        String contact = UserProfile.contact(doc);
        String role = UserProfile.text(doc, UserProfile.ROLE);

        if (!role.isEmpty()) {
            currentUserRole = role;
        }
        if (btnAdmin != null) {
            btnAdmin.setVisibility("admin".equalsIgnoreCase(currentUserRole) ? View.VISIBLE : View.GONE);
        }
        updateEventsSection(); // volunteers don't see "My Events"

        // Missing values keep the defaults set by showBasicInfo()
        if (!name.isEmpty()) setName(name);
        if (!email.isEmpty() && tvEmail != null) tvEmail.setText(email);
        if (tvMobile != null) tvMobile.setText(contact.isEmpty() ? "Not added" : contact);

        showProfileImage(UserProfile.text(doc, UserProfile.IMAGE_URL));
    }

    // ---------- Profile photo ----------

    private void openGallery() {
        if (ProfilePhotoUploader.get().isBusy()) return;
        photoPicker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build());
    }

    private void onPhotoPicked(Uri uri) {
        FirebaseUser user = auth.getCurrentUser();
        if (uri == null || user == null) return; // nothing was selected
        ProfilePhotoUploader.get().start(this, user.getUid(), uri);
    }

    private boolean isCurrentUser(String uid) {
        FirebaseUser user = auth.getCurrentUser();
        return user != null && user.getUid().equals(uid);
    }

    private void setUploading(boolean uploading) {
        btnPhoto.setEnabled(!uploading);
        photoProgress.setVisibility(uploading ? View.VISIBLE : View.GONE);
        if (!uploading) {
            tvPhotoStatus.setVisibility(View.GONE);
            updatePhotoButtonText();
        }
    }

    private void updatePhotoButtonText() {
        btnPhoto.setText(currentImageUrl.isEmpty() ? "Upload Photo" : "Change Photo");
    }

    private void showPhotoStatus(String message) {
        tvPhotoStatus.setText(message);
        tvPhotoStatus.setVisibility(View.VISIBLE);
    }

    @Override
    public void onProgress(String uid, int percent) {
        if (!isCurrentUser(uid)) return;
        setUploading(true);
        btnPhoto.setText("Uploading...");
        showPhotoStatus(percent < 0 ? "Please wait..." : "Uploading " + percent + "%");
    }

    @Override
    public void onSuccess(String uid, String url, String message) {
        if (!isCurrentUser(uid)) return;
        setUploading(false);
        showProfileImage(url);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onError(String uid, String message, boolean canRetry) {
        if (!isCurrentUser(uid)) return;
        setUploading(false);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Photo not updated")
                .setMessage(message)
                .setNegativeButton("Close", null);
        if (canRetry) {
            dialog.setPositiveButton("Retry",
                    (d, which) -> ProfilePhotoUploader.get().retry(this, uid));
        }
        dialog.show();
    }

    // The first letter stays visible until a photo has loaded, and if there is no photo
    private void showProfileImage(String url) {
        if (ivAvatar == null) return;
        currentImageUrl = url;
        boolean uploading = ProfilePhotoUploader.get().isBusy();
        if (!uploading) {
            updatePhotoButtonText();
            tvPhotoStatus.setVisibility(View.GONE);
        }

        if (url.isEmpty()) {
            Glide.with(this).clear(ivAvatar);
            ivAvatar.setVisibility(View.GONE);
            tvAvatar.setVisibility(View.VISIBLE);
            return;
        }

        ivAvatar.setVisibility(View.VISIBLE);
        Glide.with(this)
                .load(url)
                .circleCrop()
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, @Nullable Object model,
                                                @NonNull Target<Drawable> target,
                                                boolean isFirstResource) {
                        tvAvatar.setVisibility(View.VISIBLE);
                        if (!ProfilePhotoUploader.get().isBusy()) {
                            showPhotoStatus("Couldn't load your photo. Check your internet, "
                                    + "or upload it again.");
                        }
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model,
                                                   Target<Drawable> target,
                                                   @NonNull DataSource dataSource,
                                                   boolean isFirstResource) {
                        tvAvatar.setVisibility(View.INVISIBLE);
                        return false;
                    }
                })
                .into(ivAvatar);
    }

    // ---------- My Events ----------

    private void startEventsLoader() {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return;
        eventsError = null;
        eventsConfirmed = false;
        eventsLoader.start(user.getUid());
        updateEventsSection();
    }

    @Override
    public void onEventsChanged(List<JoinedEvent> events, boolean confirmed) {
        eventsConfirmed = confirmed;
        eventsError = null;
        joinedEvents.clear();
        joinedEvents.addAll(events);
        adapter.notifyDataSetChanged();
        updateEventsSection();
    }

    @Override
    public void onEventsError(Exception e) {
        eventsError = "Couldn't load your events: " + e.getMessage();
        joinedEvents.clear();
        adapter.notifyDataSetChanged();
        updateEventsSection();
    }

    // Shows exactly one of: the list, loading text, empty state or error
    private void updateEventsSection() {
        boolean volunteer = "volunteer".equalsIgnoreCase(currentUserRole);
        findViewById(R.id.profile_events_title).setVisibility(volunteer ? View.GONE : View.VISIBLE);
        rvRegistered.setVisibility(volunteer || joinedEvents.isEmpty() ? View.GONE : View.VISIBLE);

        String message = null;
        String action = null;
        if (eventsError != null) {
            message = eventsError;
            action = "Retry";
        } else if (joinedEvents.isEmpty()) {
            if (eventsConfirmed) {
                message = "You haven't joined any events yet.";
                action = "Explore Events";
            } else {
                // An empty cache doesn't prove that there are no events
                message = "Loading your events...\nCheck your internet if this takes long.";
            }
        }

        tvNoEvents.setText(message);
        tvNoEvents.setVisibility(!volunteer && message != null ? View.VISIBLE : View.GONE);
        btnEventsAction.setText(action);
        btnEventsAction.setVisibility(!volunteer && action != null ? View.VISIBLE : View.GONE);
    }

    private void onEventsAction() {
        if (eventsError != null) {
            startEventsLoader();
            return;
        }
        // Return to the existing Home screen, or open it if it isn't already open
        Intent intent = new Intent(this, Home.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
//        clear top use for the back stack gose back to that screen closes every screen so it does not create any copy
//        singletop reusing the existing home insted of distroying
        startActivity(intent);
        finish();
    }

    @Override
    public void onEventClick(JoinedEvent event) {
        if (event.getStatus() == JoinedEvent.Status.EVENT_REMOVED) {
            Toast.makeText(this, "This event no longer exists", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, Event_Detail.class);
        intent.putExtra("eventId", event.getEventId());
        startActivity(intent);
    }

    @Override
    public void onViewQrClick(JoinedEvent event) {
        Intent intent = new Intent(this, UserQR.class);
        intent.putExtra("eventId", event.getEventId());
        intent.putExtra("eventTitle", event.getTitle());
        startActivity(intent);
    }

    private void goToLogin() {
        Intent intent = new Intent(this, Login.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

}
