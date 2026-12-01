package com.example.festivehub;

import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Admin screen: choose an account that has already signed up, then set it to
 * Volunteer (with an event) or Normal User. No new email can be typed here.
 * "docId" extra = the volunteers record being edited.
 */
public class VolunteerForm extends AppCompatActivity {

    private static final int ROLE_VOLUNTEER = 0;

    private static class Account {
        final String uid, name, email, mobile, role;

        Account(DocumentSnapshot doc) {
            uid = doc.getId();
            name = UserProfile.text(doc, UserProfile.NAME);
            email = UserProfile.text(doc, UserProfile.EMAIL);
            mobile = UserProfile.contact(doc);
            role = UserProfile.text(doc, UserProfile.ROLE);
        }

        String label() {
            return (name.isEmpty() ? email : name + " (" + email + ")")
                    + (role.equalsIgnoreCase("volunteer") ? " - Volunteer" : " - Normal User");
        }
    }

    private Spinner spUser, spRole, spEvent;
    private TextView tvDetails, tvEventLabel;
    private Button btnSave;

    private final List<Account> accounts = new ArrayList<>();
    private final List<String> events = new ArrayList<>(); // position 0 = no event
    private String docId; // null = adding

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_volunteer_form);

        spUser = findViewById(R.id.volunteer_form_user);
        spRole = findViewById(R.id.volunteer_form_role);
        spEvent = findViewById(R.id.volunteer_form_event);
        tvDetails = findViewById(R.id.volunteer_form_details);
        tvEventLabel = findViewById(R.id.volunteer_form_event_label);
        btnSave = findViewById(R.id.volunteer_form_btn_save);

        docId = getIntent().getStringExtra("docId");
        ((TextView) findViewById(R.id.volunteer_form_title))
                .setText(docId == null ? "Add Volunteer" : "Edit Volunteer");
        findViewById(R.id.volunteer_form_back).setOnClickListener(v -> finish());
        findViewById(R.id.volunteer_form_btn_cancel).setOnClickListener(v -> finish());
        btnSave.setOnClickListener(v -> save());
        btnSave.setEnabled(false); // enabled when the lists are loaded

        setItems(spRole, java.util.Arrays.asList("Volunteer", "Normal User"));
        spRole.setOnItemSelectedListener(new SimpleSelect(position -> {
            int visibility = position == ROLE_VOLUNTEER ? View.VISIBLE : View.GONE;
            tvEventLabel.setVisibility(visibility);
            spEvent.setVisibility(visibility);
        }));
        spUser.setOnItemSelectedListener(new SimpleSelect(this::showDetails));

        load();
    }

    private void load() {
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        Task<QuerySnapshot> usersTask = db.collection(UserProfile.COLLECTION).get();
        Task<QuerySnapshot> eventsTask = db.collection("events").get();
        Task<DocumentSnapshot> recordTask = docId == null
                ? Tasks.forResult(null)
                : db.collection("volunteers").document(docId).get();

        Tasks.whenAll(usersTask, eventsTask, recordTask)
                .addOnSuccessListener(this, unused ->
                        show(usersTask.getResult(), eventsTask.getResult(), recordTask.getResult()))
                .addOnFailureListener(this, e -> {
                    toast("Couldn't load: " + e.getMessage());
                    finish();
                });
    }

    private void show(QuerySnapshot users, QuerySnapshot eventDocs, DocumentSnapshot record) {
        if (docId != null && (record == null || !record.exists())) {
            toast("This record no longer exists");
            finish();
            return;
        }
        String recordEmail = record == null ? "" : UserProfile.text(record, "email");
        String recordEvent = record == null ? "" : UserProfile.text(record, "assignedEvent");

        accounts.clear();
        for (DocumentSnapshot doc : users.getDocuments()) {
            Account account = new Account(doc);
            // Admin accounts can't be changed here
            if (account.email.isEmpty() || account.role.equalsIgnoreCase("admin")) continue;
            // When editing, only the account of this record can be selected
            if (docId != null && !account.email.equalsIgnoreCase(recordEmail)) continue;
            accounts.add(account);
        }
        Collections.sort(accounts, (a, b) -> a.label().compareToIgnoreCase(b.label()));

        if (accounts.isEmpty()) {
            tvDetails.setText(docId == null
                    ? "No registered users yet. The person must sign up in the app first."
                    : "\"" + recordEmail + "\" has no account that can be changed. "
                    + "Go back and remove this record.");
            return;
        }

        List<String> userLabels = new ArrayList<>();
        if (docId == null) userLabels.add("Select a registered user");
        for (Account account : accounts) userLabels.add(account.label());
        setItems(spUser, userLabels);
        spUser.setEnabled(docId == null);

        events.clear();
        for (DocumentSnapshot doc : eventDocs.getDocuments()) {
            String title = UserProfile.text(doc, "title");
            if (!title.isEmpty()) events.add(title);
        }
        Collections.sort(events, String::compareToIgnoreCase);
        events.add(0, "");
        int selected = 0;
        for (int i = 1; i < events.size(); i++) {
            if (events.get(i).equalsIgnoreCase(recordEvent)) selected = i;
        }
        if (selected == 0 && !recordEvent.isEmpty()) { // keep a saved name that isn't listed
            events.add(recordEvent);
            selected = events.size() - 1;
        }
        List<String> eventLabels = new ArrayList<>(events);
        eventLabels.set(0, "No event yet");
        setItems(spEvent, eventLabels);
        spEvent.setSelection(selected);

        btnSave.setEnabled(true);
    }

    private Account selectedAccount() {
        // When adding, position 0 is the "Select a registered user" line
        int index = spUser.getSelectedItemPosition() - (docId == null ? 1 : 0);
        return index >= 0 && index < accounts.size() ? accounts.get(index) : null;
    }

    private void showDetails(int position) {
        Account account = selectedAccount();
        if (account == null) {
            tvDetails.setText("Only people who have signed up are listed.");
        } else {
            tvDetails.setText("Name: " + (account.name.isEmpty() ? "Not added" : account.name)
                    + "\nEmail: " + account.email
                    + "\nMobile: " + (account.mobile.isEmpty() ? "Not added" : account.mobile));
        }
    }

    private void save() {
        Account account = selectedAccount();
        if (account == null) {
            toast("Please select a registered user");
            return;
        }
        btnSave.setEnabled(false);

        boolean volunteer = spRole.getSelectedItemPosition() == ROLE_VOLUNTEER;
        Task<Void> change = volunteer
                ? VolunteerRoles.makeVolunteer(account.uid, account.name, account.mobile,
                account.email, events.get(spEvent.getSelectedItemPosition()), docId)
                : VolunteerRoles.makeNormalUser(account.uid, account.email);

        change.addOnSuccessListener(this, unused -> {
                    toast(volunteer ? "Saved as Volunteer" : "Saved as Normal User");
                    finish();
                })
                .addOnFailureListener(this, e -> {
                    btnSave.setEnabled(true);
                    toast("Failed: " + e.getMessage());
                });
    }

    private void setItems(Spinner spinner, List<String> items) {
        ArrayAdapter<String> adapter =
                new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    /** Short form of the spinner listener. */
    private static class SimpleSelect implements AdapterView.OnItemSelectedListener {
        interface Action {
            void onSelected(int position);
        }

        private final Action action;

        SimpleSelect(Action action) {
            this.action = action;
        }

        @Override
        public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
            action.onSelected(position);
        }

        @Override
        public void onNothingSelected(AdapterView<?> parent) {
        }
    }
}
