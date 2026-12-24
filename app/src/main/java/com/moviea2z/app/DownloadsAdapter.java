package com.moviea2z.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DownloadsAdapter extends RecyclerView.Adapter<DownloadsAdapter.VH> {

    public interface ActionCallback {
        void onPlay(DownloadItem item);
        void onDelete(DownloadItem item);
    }

    private final List<DownloadItem> list = new ArrayList<>();
    private final ActionCallback callback;

    public DownloadsAdapter(ActionCallback callback) {
        this.callback = callback;
    }

    public void submitList(List<DownloadItem> newList) {
        list.clear();
        list.addAll(newList);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_download, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        DownloadItem item = list.get(position);
        holder.tvTitle.setText(item.title);

        if (item.posterUrl != null && !item.posterUrl.isEmpty()) {
            Glide.with(holder.itemView.getContext())
                    .load(item.posterUrl)
                    .centerCrop()
                    .into(holder.ivPoster);
        } else {
            holder.ivPoster.setImageDrawable(null);
        }

        if (DownloadItem.STATUS_COMPLETED.equals(item.status)) {
            holder.progressBar.setVisibility(View.GONE);
            holder.btnPlay.setVisibility(View.VISIBLE);
            holder.tvStatus.setText("Offline Ready • " + formatSize(item.totalBytes));
            holder.tvStatus.setTextColor(0xFF4CAF50);
        } else if (DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
            holder.progressBar.setVisibility(View.VISIBLE);
            holder.progressBar.setIndeterminate(item.totalBytes <= 0);
            holder.progressBar.setProgress(item.progress);
            holder.btnPlay.setVisibility(View.GONE);
            String sizeText = item.totalBytes > 0
                    ? item.progress + "% (" + formatSize(item.downloadedBytes) + " / " + formatSize(item.totalBytes) + ")"
                    : formatSize(item.downloadedBytes);
            holder.tvStatus.setText("Downloading... " + sizeText);
            holder.tvStatus.setTextColor(0xFFAAAAAA);
        } else {
            holder.progressBar.setVisibility(View.GONE);
            holder.btnPlay.setVisibility(View.GONE);
            holder.tvStatus.setText("Download Failed");
            holder.tvStatus.setTextColor(0xFFFF5252);
        }

        holder.btnPlay.setOnClickListener(v -> callback.onPlay(item));
        holder.btnDelete.setOnClickListener(v -> callback.onDelete(item));
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    private String formatSize(long bytes) {
        if (bytes <= 0) return "0 MB";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024) {
            return String.format(Locale.US, "%.2f GB", mb / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB", mb);
    }

    static class VH extends RecyclerView.ViewHolder {
        ImageView ivPoster;
        TextView tvTitle, tvStatus;
        ProgressBar progressBar;
        MaterialButton btnPlay;
        ImageButton btnDelete;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.ivPoster);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvStatus = itemView.findViewById(R.id.tvStatus);
            progressBar = itemView.findViewById(R.id.progressBar);
            btnPlay = itemView.findViewById(R.id.btnPlay);
            btnDelete = itemView.findViewById(R.id.btnDelete);
        }
    }
}
