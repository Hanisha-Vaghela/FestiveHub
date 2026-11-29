package com.example.festivehub;

import android.content.Intent;
import android.os.Bundle;
import android.util.Patterns;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;

import java.util.Locale;

public class ForgotPassword extends AppCompatActivity {

    EditText etEmail;
    Button btnSendResetLink;
    TextView tvBackToLogin;
    private FirebaseAuth auth;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_forgot_password);

        etEmail = findViewById(R.id.forgot_email);
        btnSendResetLink = findViewById(R.id.btnSendResetLink);
        tvBackToLogin = findViewById(R.id.forgot_back_to_login);
        auth = FirebaseAuth.getInstance();

        btnSendResetLink.setOnClickListener(v -> {
            String email = etEmail.getText().toString().trim().toLowerCase(Locale.ROOT);

            if (email.isEmpty()) {
                etEmail.setError("Email is required");
                etEmail.requestFocus();
                return;
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                etEmail.setError("Enter a valid email address");
                etEmail.requestFocus();
                return;
            }

            sendResetLink(email);
        });

        tvBackToLogin.setOnClickListener(v -> goToLogin());

        // The phone's back button also returns to Login
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                goToLogin();
            }
        });
    }

    // Firebase emails a secure link. The user sets the new password on that page.
    private void sendResetLink(String email) {
        setLoading(true);
        auth.sendPasswordResetEmail(email)
                .addOnSuccessListener(this, unused -> {
                    setLoading(false);
                    showCheckEmailDialog(email);
                })
                .addOnFailureListener(this, e -> {
                    setLoading(false);
                    String message;
                    if (e instanceof FirebaseNetworkException) {
                        message = "No internet connection. Please try again.";
                    } else if (e instanceof FirebaseTooManyRequestsException) {
                        message = "Too many requests. Please try again later.";
                    } else if (e instanceof FirebaseAuthInvalidUserException) {
                        message = "Can't reset the password for this account. Check the email address.";
                    } else {
                        message = "Couldn't send the link: " + e.getMessage();
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
    }

    private void setLoading(boolean loading) {
        btnSendResetLink.setEnabled(!loading);
        btnSendResetLink.setText(loading ? "Sending..." : "Send Reset Link");
    }

    private void showCheckEmailDialog(String email) {
        new AlertDialog.Builder(this)
                .setTitle("Check your email")
                .setMessage("If an account exists for " + email + ", a password reset link has been sent.\n\n"
                        + "Open the link, set a new password, then log in with it. "
                        + "Check the Spam folder too.")
                .setPositiveButton("Back to Login", (dialog, which) -> goToLogin())
                .setNegativeButton("Stay here", null)
                .show();
    }

    private void goToLogin() {
        startActivity(new Intent(this, Login.class));
        finish();
    }
}
