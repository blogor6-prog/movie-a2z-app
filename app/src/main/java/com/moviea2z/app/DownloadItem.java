package com.moviea2z.app;

import org.json.JSONException;
import org.json.JSONObject;

public class DownloadItem {
    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_DOWNLOADING = "DOWNLOADING";
    public static final String STATUS_PAUSED = "PAUSED";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_FAILED = "FAILED";

    public String id;
    public String title;
    public String url;
    public String posterUrl;
    public String slug;
    public String filePath;
    public int progress;
    public long downloadedBytes;
    public long totalBytes;
    public String status;

    public String seriesId;
    public String seriesTitle;
    public int season;
    public int episode;

    public DownloadItem() {}

    public DownloadItem(String id, String title, String url, String posterUrl, String slug,
                        String filePath, String seriesId, String seriesTitle, int season, int episode) {
        this.id = id;
        this.title = title;
        this.url = url;
        this.posterUrl = posterUrl != null ? posterUrl : "";
        this.slug = slug != null ? slug : "";
        this.filePath = filePath;
        this.progress = 0;
        this.downloadedBytes = 0;
        this.totalBytes = 0;
        this.status = STATUS_QUEUED;
        this.seriesId = seriesId != null ? seriesId : "";
        this.seriesTitle = seriesTitle != null ? seriesTitle : "";
        this.season = season > 0 ? season : 1;
        this.episode = episode;
    }

    public boolean isSeriesEpisode() {
        return seriesId != null && !seriesId.trim().isEmpty();
    }

    public String getDisplayTitle() {
        if (isSeriesEpisode() && episode > 0) {
            return "S" + season + " • E" + episode + " - " + title;
        }
        return title;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("title", title);
        obj.put("url", url);
        obj.put("posterUrl", posterUrl != null ? posterUrl : "");
        obj.put("slug", slug != null ? slug : "");
        obj.put("filePath", filePath);
        obj.put("progress", progress);
        obj.put("downloadedBytes", downloadedBytes);
        obj.put("totalBytes", totalBytes);
        obj.put("status", status);
        obj.put("seriesId", seriesId != null ? seriesId : "");
        obj.put("seriesTitle", seriesTitle != null ? seriesTitle : "");
        obj.put("season", season);
        obj.put("episode", episode);
        return obj;
    }

    public static DownloadItem fromJson(JSONObject obj) {
        DownloadItem item = new DownloadItem();
        item.id = obj.optString("id");
        item.title = obj.optString("title", "Untitled Movie");
        item.url = obj.optString("url");
        item.posterUrl = obj.optString("posterUrl", "");
        item.slug = obj.optString("slug", "");
        item.filePath = obj.optString("filePath");
        item.progress = obj.optInt("progress", 0);
        item.downloadedBytes = obj.optLong("downloadedBytes", 0);
        item.totalBytes = obj.optLong("totalBytes", 0);
        item.status = obj.optString("status", STATUS_PAUSED);
        item.seriesId = obj.optString("seriesId", "");
        item.seriesTitle = obj.optString("seriesTitle", "");
        item.season = obj.optInt("season", 1);
        item.episode = obj.optInt("episode", 0);
        return item;
    }
}
