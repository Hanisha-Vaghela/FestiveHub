package com.example.festivehub;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Set;

public class ScheduleAdapter extends RecyclerView.Adapter<ScheduleAdapter.ViewHolder> {

    public interface Listener {
        void onToggleClick(ScheduleItem item, boolean isAlreadyAdded);
    }

    private final List<ScheduleItem> items;
    private final Set<String> savedIds; // ids already in My Schedule
    private final Listener listener;

    public ScheduleAdapter(List<ScheduleItem> items, Set<String> savedIds, Listener listener) {
        this.items = items;
        this.savedIds = savedIds;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_schedule, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ScheduleItem item = items.get(position);
        holder.tvTime.setText(item.time);
        holder.tvTitle.setText(item.title);
        holder.tvVenue.setText(item.venue);
        holder.tvDescription.setText(item.description);

        boolean added = savedIds.contains(item.id);
        holder.btnAdd.setText(added ? "Added ✓" : "Add to My Schedule");

        holder.btnAdd.setOnClickListener(v -> listener.onToggleClick(item, added));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvTime, tvTitle, tvVenue, tvDescription;
        final Button btnAdd;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvTime = itemView.findViewById(R.id.tvTime);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvVenue = itemView.findViewById(R.id.tvVenue);
            tvDescription = itemView.findViewById(R.id.tvDescription);
            btnAdd = itemView.findViewById(R.id.btnAddToSchedule);
        }
    }
}