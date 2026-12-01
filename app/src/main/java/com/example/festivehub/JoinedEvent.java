package com.example.festivehub;

/** One card in "My Events": the event details plus this user's registration status. */
public class JoinedEvent {

    public enum Status {
        CHECKING("Checking status...", false),
        REGISTERED("Registered", true),
        ATTENDED("Attended (Checked In)", true),
        UNKNOWN("Status unavailable", true),          // the QR screen checks again
        NOT_FOUND("Registration not found", false),
        EVENT_REMOVED("Event no longer available", false);

        public final String label;
        public final boolean qrAvailable;

        Status(String label, boolean qrAvailable) {
            this.label = label;
            this.qrAvailable = qrAvailable;
        }
    }

    private final String eventId;
    private final String title, category, date, location, price, imageUrl, imageName;
    private final long registeredAt;
    private final Status status;

    public JoinedEvent(String eventId, String title, String category, String dateAndLocation,
                       String price, String imageUrl, String imageName,
                       long registeredAt, Status status) {
        this.eventId = eventId;
        this.title = title;
        this.category = category;
        // Events store one text, for example "Oct 15, 2026 • SG Highway, Ahmedabad"
        int split = dateAndLocation.indexOf('•');
        this.date = split < 0 ? dateAndLocation.trim() : dateAndLocation.substring(0, split).trim();
        this.location = split < 0 ? "" : dateAndLocation.substring(split + 1).trim();
        this.price = price;
        this.imageUrl = imageUrl;
        this.imageName = imageName;
        this.registeredAt = registeredAt;
        this.status = status;
    }

    public String getEventId() { return eventId; }
    public String getTitle() { return title; }
    public String getCategory() { return category; }
    public String getDate() { return date; }
    public String getLocation() { return location; }
    public String getPrice() { return price; }
    public String getImageUrl() { return imageUrl; }
    public String getImageName() { return imageName; }
    public long getRegisteredAt() { return registeredAt; }
    public Status getStatus() { return status; }
}
