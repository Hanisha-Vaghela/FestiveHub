package com.example.festivehub;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.Locale;

// Splash screen: decides which screen to open
public class MainActivity extends AppCompatActivity {

    private static final long SPLASH_DELAY_MS = 2000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable openNextScreen = this::checkLoggedInUser;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        handler.postDelayed(openNextScreen, SPLASH_DELAY_MS);
    }

    @Override
    protected void onDestroy() {
        // Don't open a screen if the splash has already been closed
        handler.removeCallbacks(openNextScreen);
        super.onDestroy();
    }

    private void checkLoggedInUser() {
        // Firebase remembers the logged-in user, even after the app is closed
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            openScreen(Login.class);
            return;
        }

        FirebaseFirestore.getInstance().collection("users").document(user.getUid()).get()
                .addOnSuccessListener(this, doc -> {
                    String role = doc.exists() ? doc.getString("role") : null;

                    if ("volunteer".equalsIgnoreCase(role)) {
                        openScreen(VolunteerHomeScreen.class);
                    } else if ("admin".equalsIgnoreCase(role) || "user".equalsIgnoreCase(role)) {
                        openScreen(Home.class);
                    } else {
                        // Same fallback as Login, for old accounts without a role
                        checkVolunteerList(user.getEmail());
                    }
                })
                .addOnFailureListener(this, e -> showRetryDialog());
    }

    private void checkVolunteerList(String email) {
        if (email == null) {
            openScreen(Home.class);
            return;
        }
        FirebaseFirestore.getInstance().collection("volunteers")
                .whereEqualTo("email", email.toLowerCase(Locale.ROOT)).limit(1).get()
                .addOnSuccessListener(this, snap ->
                        openScreen(snap.isEmpty() ? Home.class : VolunteerHomeScreen.class))
                .addOnFailureListener(this, e -> openScreen(Home.class));
    }

    // The user stays logged in if their role can't be loaded
    private void showRetryDialog() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Couldn't load your account")
                .setMessage("Check your internet connection and try again.")
                .setPositiveButton("Retry", (dialog, which) -> checkLoggedInUser())
                .setNegativeButton("Close", (dialog, which) -> finish())
                .setCancelable(false)
                .show();
    }

    private void openScreen(Class<?> target) {
        Intent intent = new Intent(this, target);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
