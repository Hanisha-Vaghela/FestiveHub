package com.example.festivehub;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.List;

/** The photo grid of one event. */
public class GalleryAdapter extends RecyclerView.Adapter<GalleryAdapter.ViewHolder> {

    public interface Listener {
        void onImageClick(GalleryImage image);
    }

    private final List<GalleryImage> images;
    private final Listener listener;

    public GalleryAdapter(List<GalleryImage> images, Listener listener) {
        this.images = images;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_gallery_image, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        GalleryImage image = images.get(position);
        Glide.with(holder.photo)
                .load(image.imageUrl)
                .centerCrop()
                .placeholder(R.drawable.splashscreen_logo)
                .error(android.R.drawable.ic_menu_report_image)
                .into(holder.photo);
        holder.itemView.setOnClickListener(v -> listener.onImageClick(image));

        // Test caption (we will replace this with a real caption later)
        holder.tvCaption.setText("event Images");
    }

    @Override
    public int getItemCount() {
        return images.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView photo;
        final TextView tvCaption;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            photo = itemView.findViewById(R.id.gallery_item_image);
            tvCaption = itemView.findViewById(R.id.tvCaption);
        }
    }
}