package com.example.festivehub;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class RegisteredEventAdapter extends RecyclerView.Adapter<RegisteredEventAdapter.ViewHolder> {

    public interface Listener {
        void onEventClick(JoinedEvent event);

        void onViewQrClick(JoinedEvent event);
    }

    private final List<JoinedEvent> events;
    private final Listener listener;

    public RegisteredEventAdapter(List<JoinedEvent> events, Listener listener) {
        this.events = events;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_registered_event, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        JoinedEvent event = events.get(position);

        // ImageUtil works with EventList, so pass it the two image values
        EventList image = new EventList();
        image.setImageUrl(event.getImageUrl());
        image.setImageName(event.getImageName());
        ImageUtil.loadEventImage(holder.ivImage, image);

        // Cards are reused, so every view is set each time
        setOptional(holder.tvCategory, event.getCategory(), "");
        holder.tvTitle.setText(event.getTitle().isEmpty() ? "Event" : event.getTitle());
        setOptional(holder.tvDate, event.getDate(), "📅 ");
        setOptional(holder.tvLocation, event.getLocation(), "📍 ");
        setOptional(holder.tvPrice, event.getPrice(), "");
        holder.tvStatus.setText("Status: " + event.getStatus().label);

        boolean qrAvailable = event.getStatus().qrAvailable;
        holder.btnViewQr.setEnabled(qrAvailable);
        holder.btnViewQr.setAlpha(qrAvailable ? 1f : 0.5f);

        holder.itemView.setOnClickListener(v -> listener.onEventClick(event));
        // The event passed here is this card's own, so each button opens its own QR
        holder.btnViewQr.setOnClickListener(v -> listener.onViewQrClick(event));
    }

    private static void setOptional(TextView view, String value, String prefix) {
        view.setText(value.isEmpty() ? "" : prefix + value);
        view.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public int getItemCount() {
        return events.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivImage;
        final TextView tvCategory, tvTitle, tvDate, tvLocation, tvPrice, tvStatus;
        final Button btnViewQr;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivImage = itemView.findViewById(R.id.reg_image);
            tvCategory = itemView.findViewById(R.id.reg_category);
            tvTitle = itemView.findViewById(R.id.reg_title);
            tvDate = itemView.findViewById(R.id.reg_date);
            tvLocation = itemView.findViewById(R.id.reg_location);
            tvPrice = itemView.findViewById(R.id.reg_price);
            tvStatus = itemView.findViewById(R.id.reg_status);
            btnViewQr = itemView.findViewById(R.id.reg_btn_qr);
        }
    }
}
