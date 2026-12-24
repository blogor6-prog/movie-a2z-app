package com.moviea2z.app;

import org.json.JSONException;
import org.json.JSONObject;

public class DownloadItem {
    public static final String STATUS_DOWNLOADING = "DOWNLOADING";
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

    public DownloadItem() {}

    public DownloadItem(String id, String title, String url, String posterUrl, String slug, String filePath) {
        this.id = id;
        this.title = title;
        this.url = url;
        this.posterUrl = posterUrl;
        this.slug = slug;
        this.filePath = filePath;
        this.progress = 0;
        this.downloadedBytes = 0;
        this.totalBytes = 0;
        this.status = STATUS_DOWNLOADING;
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
        item.status = obj.optString("status", STATUS_FAILED);
        return item;
    }
}
