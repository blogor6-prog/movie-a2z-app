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
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class DownloadsAdapter extends RecyclerView.Adapter<DownloadsAdapter.VH> {

    public interface ActionCallback {
        void onPlay(DownloadItem item);
        void onPause(DownloadItem item);
        void onResume(DownloadItem item);
        void onDeleteItem(DownloadItem item);
        void onOpenSeries(DownloadRepository.DisplayRow seriesRow);
        void onResumeSeries(DownloadRepository.DisplayRow seriesRow);
        void onDeleteSeries(DownloadRepository.DisplayRow seriesRow);
    }

    private final List<DownloadRepository.DisplayRow> rows = new ArrayList<>();
    private final ActionCallback callback;

    public DownloadsAdapter(ActionCallback callback) {
        this.callback = callback;
    }

    public void submitMainRows(List<DownloadRepository.DisplayRow> newRows) {
        rows.clear();
        rows.addAll(newRows);
        notifyDataSetChanged();
    }

    public void submitEpisodes(List<DownloadItem> episodes) {
        rows.clear();
        for (DownloadItem ep : episodes) {
            DownloadRepository.DisplayRow r = new DownloadRepository.DisplayRow();
            r.type = DownloadRepository.DisplayRow.TYPE_SINGLE;
            r.singleItem = ep;
            rows.add(r);
        }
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
        DownloadRepository.DisplayRow row = rows.get(position);
        if (row.type == DownloadRepository.DisplayRow.TYPE_SERIES) {
            bindSeries(holder, row);
        } else {
            bindSingle(holder, row.singleItem);
        }
    }

    private void bindSeries(VH h, DownloadRepository.DisplayRow row) {
        int totalEps = row.episodes.size();
        Set<Integer> seasons = new LinkedHashSet<>();
        for (DownloadItem ep : row.episodes) seasons.add(ep.season > 0 ? ep.season : 1);
        List<Integer> sList = new ArrayList<>(seasons);
        Collections.sort(sList);

        StringBuilder sLabel = new StringBuilder();
        for (int i = 0; i < sList.size(); i++) {
            if (i > 0) sLabel.append(", ");
            sLabel.append("S").append(sList.get(i));
        }

        h.tvBadge.setVisibility(View.VISIBLE);
        h.tvBadge.setText(totalEps + " EP");
        h.tvTitle.setText(row.seriesTitle);

        loadPoster(h.ivPoster, row.posterUrl);

        if (row.activeCount > 0) {
            h.tvStatus.setText(row.completedCount + "/" + totalEps + " Episodes (" + sLabel + ") • Downloading...");
            h.tvStatus.setTextColor(0xFFFFD54F);
            h.progressBar.setVisibility(View.VISIBLE);
            int overall = totalEps > 0 ? (row.completedCount * 100) / totalEps : 0;
            h.progressBar.setIndeterminate(false);
            h.progressBar.setProgress(overall);
        } else {
            h.progressBar.setVisibility(View.GONE);
            h.tvStatus.setText(totalEps + " Episodes (" + sLabel + ") • " + formatSize(row.downloadedBytes));
            h.tvStatus.setTextColor(row.completedCount == totalEps ? 0xFF4CAF50 : 0xFFAAAAAA);
        }

        h.btnAction.setVisibility(View.VISIBLE);
        h.btnAction.setText("Open (" + totalEps + ")");
        h.btnAction.setIconResource(R.drawable.ic_play);
        h.btnAction.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFE50914));

        h.itemView.setOnClickListener(v -> callback.onOpenSeries(row));
        h.btnAction.setOnClickListener(v -> callback.onOpenSeries(row));
        h.btnDelete.setOnClickListener(v -> callback.onDeleteSeries(row));
    }

    private void bindSingle(VH h, DownloadItem item) {
        h.tvBadge.setVisibility(View.GONE);
        h.tvTitle.setText(item.getDisplayTitle());
        loadPoster(h.ivPoster, item.posterUrl);
        h.itemView.setOnClickListener(null);

        if (DownloadItem.STATUS_COMPLETED.equals(item.status)) {
            h.progressBar.setVisibility(View.GONE);
            h.tvStatus.setText("Offline Ready • " + formatSize(item.totalBytes));
            h.tvStatus.setTextColor(0xFF4CAF50);

            h.btnAction.setVisibility(View.VISIBLE);
            h.btnAction.setText("Play");
            h.btnAction.setIconResource(R.drawable.ic_play);
            h.btnAction.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFE50914));
            h.btnAction.setOnClickListener(v -> callback.onPlay(item));

        } else if (DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
            h.progressBar.setVisibility(View.VISIBLE);
            h.progressBar.setIndeterminate(item.totalBytes <= 0);
            h.progressBar.setProgress(item.progress);

            String sizeText = item.totalBytes > 0
                    ? item.progress + "% (" + formatSize(item.downloadedBytes) + " / " + formatSize(item.totalBytes) + ")"
                    : formatSize(item.downloadedBytes);
            h.tvStatus.setText("Downloading... " + sizeText);
            h.tvStatus.setTextColor(0xFFAAAAAA);

            h.btnAction.setVisibility(View.VISIBLE);
            h.btnAction.setText("Pause");
            h.btnAction.setIconResource(R.drawable.ic_pause);
            h.btnAction.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A48));
            h.btnAction.setOnClickListener(v -> callback.onPause(item));

        } else if (DownloadItem.STATUS_QUEUED.equals(item.status)) {
            h.progressBar.setVisibility(View.VISIBLE);
            h.progressBar.setIndeterminate(true);
            h.tvStatus.setText("Queued (Auto-starts next)...");
            h.tvStatus.setTextColor(0xFFFFD54F);

            h.btnAction.setVisibility(View.VISIBLE);
            h.btnAction.setText("Pause");
            h.btnAction.setIconResource(R.drawable.ic_pause);
            h.btnAction.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A48));
            h.btnAction.setOnClickListener(v -> callback.onPause(item));

        } else if (DownloadItem.STATUS_PAUSED.equals(item.status)) {
            h.progressBar.setVisibility(View.VISIBLE);
            h.progressBar.setIndeterminate(false);
            h.progressBar.setProgress(item.progress);
            h.tvStatus.setText("Paused at " + item.progress + "% (" + formatSize(item.downloadedBytes) + ")");
            h.tvStatus.setTextColor(0xFFFFB74D);

            h.btnAction.setVisibility(View.VISIBLE);
            h.btnAction.setText("Resume");
            h.btnAction.setIconResource(R.drawable.ic_refresh);
            h.btnAction.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF1976D2));
            h.btnAction.setOnClickListener(v -> callback.onResume(item));

        } else {
            h.progressBar.setVisibility(item.downloadedBytes > 0 ? View.VISIBLE : View.GONE);
            h.progressBar.setIndeterminate(false);
            h.progressBar.setProgress(item.progress);
            h.tvStatus.setText("Failed at " + item.progress + "% (" + formatSize(item.downloadedBytes) + ")");
            h.tvStatus.setTextColor(0xFFFF5252);

            h.btnAction.setVisibility(View.VISIBLE);
            h.btnAction.setText("Try Again");
            h.btnAction.setIconResource(R.drawable.ic_refresh);
            h.btnAction.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFFE50914));
            h.btnAction.setOnClickListener(v -> callback.onResume(item));
        }

        h.btnDelete.setOnClickListener(v -> callback.onDeleteItem(item));
    }

    private void loadPoster(ImageView iv, String url) {
        if (url != null && !url.isEmpty()) {
            Glide.with(iv.getContext()).load(url).centerCrop().into(iv);
        } else {
            Glide.with(iv.getContext()).clear(iv);
            iv.setImageDrawable(null);
        }
    }

    @Override
    public int getItemCount() {
        return rows.size();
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
        TextView tvTitle, tvStatus, tvBadge;
        ProgressBar progressBar;
        MaterialButton btnAction;
        ImageButton btnDelete;

        VH(@NonNull View itemView) {
            super(itemView);
            ivPoster = itemView.findViewById(R.id.ivPoster);
            tvTitle = itemView.findViewById(R.id.tvTitle);
            tvStatus = itemView.findViewById(R.id.tvStatus);
            tvBadge = itemView.findViewById(R.id.tvBadge);
            progressBar = itemView.findViewById(R.id.progressBar);
            btnAction = itemView.findViewById(R.id.btnAction);
            btnDelete = itemView.findViewById(R.id.btnDelete);
        }
    }
}
