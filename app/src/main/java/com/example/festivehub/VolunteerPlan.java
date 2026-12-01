package com.example.festivehub;

import java.util.Map;

/** Decides which volunteers record to write, so one person never gets the same event twice. */
final class VolunteerPlan {

    static final String NEW_RECORD = "new";       // create a record
    static final String NO_RECORD = "none";       // nothing to write, only the role
    static final String DUPLICATE = "duplicate";  // another record already has this event

    private VolunteerPlan() {
    }

    /**
     * @param records   this person's records: record ID -> assigned event ("" = no event yet)
     * @param editingId the record being edited, or null when adding
     * @param event     the chosen event, or ""
     * @return the ID of the record to update, or one of the constants above
     */
    static String target(Map<String, String> records, String editingId, String event) {
        if (!event.isEmpty()) {
            for (Map.Entry<String, String> record : records.entrySet()) {
                if (!record.getKey().equals(editingId)
                        && record.getValue().trim().equalsIgnoreCase(event.trim())) {
                    return editingId == null ? record.getKey() : DUPLICATE;
                }
            }
        }
        if (editingId != null) return editingId;

        // Reuse a record that has no event yet
        for (Map.Entry<String, String> record : records.entrySet()) {
            if (record.getValue().trim().isEmpty()) return record.getKey();
        }
        if (event.isEmpty() && !records.isEmpty()) return NO_RECORD;
        return NEW_RECORD;
    }
}
