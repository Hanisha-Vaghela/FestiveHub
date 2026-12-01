package com.example.festivehub;

import com.google.firebase.firestore.DocumentSnapshot;

/** One photo: events/{eventId}/gallery/{imageId} */
public class GalleryImage {

    public final String id;
    public final String imageUrl;
    public final String uploadedBy;

    public GalleryImage(String id, String imageUrl, String uploadedBy) {
        this.id = id;
        this.imageUrl = imageUrl;
        this.uploadedBy = uploadedBy;
    }

    static GalleryImage from(DocumentSnapshot doc) {
        return new GalleryImage(doc.getId(),
                UserProfile.text(doc, "imageUrl"),
                UserProfile.text(doc, "uploadedBy"));
    }
}
