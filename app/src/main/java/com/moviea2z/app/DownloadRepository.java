package com.moviea2z.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DownloadRepository {

    public interface Listener {
        void onDownloadsUpdated();
    }

    public static class DisplayRow {
        public static final int TYPE_SINGLE = 0;
        public static final int TYPE_SERIES = 1;

        public int type;
        public DownloadItem singleItem;
        public String seriesId;
        public String seriesTitle;
        public String posterUrl;
        public List<DownloadItem> episodes = new ArrayList<>();
        public int completedCount;
        public int activeCount;
        public long downloadedBytes;
        public long totalBytes;
    }

    private static final String BASE_URL = "https://moviea2z.infinityfreeapp.com";
    private static final String PREFS_NAME = "ma2z_downloads_prefs";
    private static final String KEY_ITEMS = "download_items";
    private static DownloadRepository instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final List<DownloadItem> items = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private DownloadRepository(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        loadItems();
    }

    public static synchronized DownloadRepository getInstance(Context context) {
        if (instance == null) {
            instance = new DownloadRepository(context);
        }
        return instance;
    }

    public static String normalizeUrl(String url) {
        if (url == null) return "";
        String u = url.trim();
        if (u.startsWith("http://") || u.startsWith("https://")) return u;
        if (u.startsWith("//")) return "https:" + u;
        if (u.startsWith("/")) return BASE_URL + u;
        if (!u.contains("://")) return BASE_URL + "/" + u;
        return u;
    }

    private static String cleanSeriesBaseTitle(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("(?i)\\s*by\\s+cine-pulse\\.cyou\\b", "")
                .replaceAll("(?i)\\s*[\\[(](?:hindi|english|bengali|tamil|telugu|dubbed|sub|dual\\s*audio|cam|hd|4k)[^\\])]*[\\])]", "")
                .replaceAll("(?i)\\s*[-:|\\u2013]?\\s*(?:Season|Se|S)\\s*0*\\d+\\b", "")
                .replaceAll("(?i)\\s*[-:|\\u2013]?\\s*(?:Episode|Ep|E)\\s*0*\\d+\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
        return s.isEmpty() ? raw.trim() : s;
    }

    private static int detectSeasonNumber(String text, int fallback) {
        if (text != null) {
            Matcher m = Pattern.compile("(?i)\\b(?:Season|Se|S)\\s*0*(\\d+)\\b").matcher(text);
            if (m.find()) {
                try {
                    int val = Integer.parseInt(m.group(1));
                    if (val > 0) return val;
                } catch (Exception ignored) {
                }
            }
        }
        return fallback > 0 ? fallback : 1;
    }

    public synchronized List<DownloadItem> getItems() {
        return new ArrayList<>(items);
    }

    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public void notifyListeners() {
        mainHandler.post(() -> {
            for (Listener l : new ArrayList<>(listeners)) {
                l.onDownloadsUpdated();
            }
        });
    }

    private synchronized void loadItems() {
        items.clear();
        String raw = prefs.getString(KEY_ITEMS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                DownloadItem item = DownloadItem.fromJson(arr.getJSONObject(i));
                if (DownloadItem.STATUS_DOWNLOADING.equals(item.status) ||
                        DownloadItem.STATUS_QUEUED.equals(item.status)) {
                    item.status = DownloadItem.STATUS_PAUSED;
                }
                items.add(item);
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void saveItems() {
        JSONArray arr = new JSONArray();
        for (DownloadItem item : items) {
            try {
                arr.put(item.toJson());
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply();
    }

    private File createTargetFile(String title) {
        String cleanTitle = (title == null || title.trim().isEmpty()) ? "Movie_" + System.currentTimeMillis() : title.trim();
        String safeName = cleanTitle.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (safeName.length() > 40) safeName = safeName.substring(0, 40);

        File dir = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (dir == null) dir = appContext.getFilesDir();
        if (!dir.exists()) dir.mkdirs();

        return new File(dir, safeName + "_" + System.currentTimeMillis() + ".mp4");
    }

    public void enqueueSingle(String url, String title, String posterUrl, String slug) {
        enqueueEpisode(url, title, posterUrl, slug, "", "", 1, 0);
    }

    public void enqueueEpisode(String rawUrl, String title, String posterUrl, String slug,
                               String seriesId, String seriesTitle, int season, int episode) {
        String url = normalizeUrl(rawUrl);
        if (url.isEmpty()) return;
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            mainHandler.post(() -> Toast.makeText(appContext, "Unsupported link: " + url, Toast.LENGTH_LONG).show());
            return;
        }

        String rawCleanTitle = (title == null ? "" : title.replaceAll("(?i)\\s*by\\s+cine-pulse\\.cyou\\b", "").trim());
        String rawCleanSeries = (seriesTitle == null ? "" : seriesTitle.replaceAll("(?i)\\s*by\\s+cine-pulse\\.cyou\\b", "").trim());

        boolean hasSeasonTag = Pattern.compile("(?i)\\b(?:Season|Se|S)\\s*0*\\d+\\b").matcher(rawCleanTitle + " " + rawCleanSeries).find();
        int finalSeason = detectSeasonNumber(rawCleanSeries + " " + rawCleanTitle, season);
        int finalEp = episode;

        if ((seriesId != null && !seriesId.trim().isEmpty()) || finalEp > 0 || hasSeasonTag) {
            if (finalEp <= 0) finalEp = 1;
            String baseName = cleanSeriesBaseTitle(!rawCleanSeries.isEmpty() ? rawCleanSeries : rawCleanTitle);
            seriesTitle = baseName;
            seriesId = baseName.toLowerCase().replaceAll("[^a-z0-9]", "");
            if (rawCleanTitle.isEmpty() || !rawCleanTitle.toLowerCase().contains("episode")) {
                rawCleanTitle = "Episode " + finalEp;
            }
        } else {
            seriesId = "";
            seriesTitle = "";
        }

        synchronized (this) {
            for (DownloadItem existing : items) {
                if (url.equals(existing.url)) {
                    if (DownloadItem.STATUS_FAILED.equals(existing.status) ||
                            DownloadItem.STATUS_PAUSED.equals(existing.status)) {
                        existing.status = DownloadItem.STATUS_QUEUED;
                        saveItems();
                        notifyListeners();
                        startService();
                    }
                    return;
                }
            }

            String cleanTitle = rawCleanTitle.isEmpty()
                    ? "Video_" + System.currentTimeMillis()
                    : rawCleanTitle;
            File outFile = createTargetFile(seriesId.isEmpty() ? cleanTitle : (seriesTitle + "_S" + finalSeason + "E" + finalEp));
            String id = System.currentTimeMillis() + "_" + (int) (Math.random() * 1000);

            DownloadItem item = new DownloadItem(id, cleanTitle, url, posterUrl, slug,
                    outFile.getAbsolutePath(), seriesId, seriesTitle, finalSeason, finalEp);

            if (!seriesId.isEmpty()) {
                items.add(item);
            } else {
                items.add(0, item);
            }
            saveItems();
        }
        notifyListeners();
        startService();
    }

    public void enqueueBatch(String jsonArrayStr) {
        if (jsonArrayStr == null || jsonArrayStr.trim().isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(jsonArrayStr);
            synchronized (this) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String url = normalizeUrl(o.optString("url", ""));
                    if (!url.startsWith("http://") && !url.startsWith("https://")) continue;

                    boolean exists = false;
                    for (DownloadItem ex : items) {
                        if (url.equals(ex.url)) {
                            exists = true;
                            if (DownloadItem.STATUS_FAILED.equals(ex.status) ||
                                    DownloadItem.STATUS_PAUSED.equals(ex.status)) {
                                ex.status = DownloadItem.STATUS_QUEUED;
                            }
                            break;
                        }
                    }
                    if (exists) continue;

                    String title = o.optString("title", "Episode " + (i + 1));
                    String poster = o.optString("posterUrl", "");
                    String slug = o.optString("slug", "");
                    String rawSeriesTitle = o.optString("seriesTitle", "");
                    String baseTitle = cleanSeriesBaseTitle(rawSeriesTitle.isEmpty() ? title : rawSeriesTitle);
                    String seriesId = baseTitle.toLowerCase().replaceAll("[^a-z0-9]", "");
                    int season = detectSeasonNumber(rawSeriesTitle + " " + title, o.optInt("season", 1));
                    int episode = o.optInt("episode", i + 1);

                    File outFile = createTargetFile(baseTitle + "_S" + season + "E" + episode);
                    String id = System.currentTimeMillis() + "_" + i;
                    DownloadItem item = new DownloadItem(id, title, url, poster, slug,
                            outFile.getAbsolutePath(), seriesId, baseTitle, season, episode);
                    items.add(item);
                }
                saveItems();
            }
            notifyListeners();
            startService();
        } catch (Exception ignored) {
        }
    }

    public synchronized DownloadItem getNextQueuedItem() {
        for (DownloadItem item : items) {
            if (DownloadItem.STATUS_QUEUED.equals(item.status)) {
                return item;
            }
        }
        return null;
    }

    public synchronized DownloadItem findById(String id) {
        if (id == null) return null;
        for (DownloadItem item : items) {
            if (id.equals(item.id)) return item;
        }
        return null;
    }

    public void pauseItem(DownloadItem item) {
        synchronized (this) {
            if (DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
                DownloadService.requestPause(item.id);
            }
            item.status = DownloadItem.STATUS_PAUSED;
            saveItems();
        }
        notifyListeners();
    }

    public void resumeItem(DownloadItem item) {
        synchronized (this) {
            item.status = DownloadItem.STATUS_QUEUED;
            saveItems();
        }
        notifyListeners();
        startService();
    }

    public void resumeSeries(String seriesId) {
        boolean anyQueued = false;
        synchronized (this) {
            for (DownloadItem item : items) {
                if (seriesId.equals(item.seriesId) &&
                        (DownloadItem.STATUS_FAILED.equals(item.status) ||
                                DownloadItem.STATUS_PAUSED.equals(item.status))) {
                    item.status = DownloadItem.STATUS_QUEUED;
                    anyQueued = true;
                }
            }
            if (anyQueued) saveItems();
        }
        notifyListeners();
        if (anyQueued) startService();
    }

    public void deleteItem(DownloadItem item) {
        synchronized (this) {
            if (DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
                DownloadService.requestPause(item.id);
            }
            if (item.filePath != null) {
                File f = new File(item.filePath);
                if (f.exists()) f.delete();
            }
            items.remove(item);
            saveItems();
        }
        notifyListeners();
    }

    public void deleteSeries(String seriesId) {
        synchronized (this) {
            List<DownloadItem> toRemove = new ArrayList<>();
            for (DownloadItem item : items) {
                if (seriesId.equals(item.seriesId)) {
                    if (DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
                        DownloadService.requestPause(item.id);
                    }
                    if (item.filePath != null) {
                        File f = new File(item.filePath);
                        if (f.exists()) f.delete();
                    }
                    toRemove.add(item);
                }
            }
            items.removeAll(toRemove);
            saveItems();
        }
        notifyListeners();
    }

    public synchronized List<DisplayRow> getMainDisplayRows() {
        List<DisplayRow> rows = new ArrayList<>();
        Map<String, DisplayRow> seriesMap = new LinkedHashMap<>();

        for (DownloadItem item : items) {
            if (!item.isSeriesEpisode()) {
                DisplayRow row = new DisplayRow();
                row.type = DisplayRow.TYPE_SINGLE;
                row.singleItem = item;
                rows.add(row);
            } else {
                DisplayRow group = seriesMap.get(item.seriesId);
                if (group == null) {
                    group = new DisplayRow();
                    group.type = DisplayRow.TYPE_SERIES;
                    group.seriesId = item.seriesId;
                    group.seriesTitle = !item.seriesTitle.isEmpty() ? item.seriesTitle : item.title;
                    group.posterUrl = item.posterUrl;
                    seriesMap.put(item.seriesId, group);
                    rows.add(group);
                }
                if ((group.posterUrl == null || group.posterUrl.isEmpty()) && item.posterUrl != null) {
                    group.posterUrl = item.posterUrl;
                }
                group.episodes.add(item);
                if (DownloadItem.STATUS_COMPLETED.equals(item.status)) group.completedCount++;
                if (DownloadItem.STATUS_DOWNLOADING.equals(item.status) ||
                        DownloadItem.STATUS_QUEUED.equals(item.status)) group.activeCount++;
                group.downloadedBytes += item.downloadedBytes;
                if (item.totalBytes > 0) group.totalBytes += item.totalBytes;
            }
        }
        return rows;
    }

    public synchronized List<DownloadItem> getEpisodesForSeries(String seriesId) {
        List<DownloadItem> eps = new ArrayList<>();
        for (DownloadItem item : items) {
            if (seriesId.equals(item.seriesId)) {
                eps.add(item);
            }
        }
        Collections.sort(eps, (a, b) -> {
            if (a.season != b.season) return Integer.compare(a.season, b.season);
            return Integer.compare(a.episode, b.episode);
        });
        return eps;
    }

    public synchronized DownloadItem getNextCompletedEpisode(String currentItemId) {
        DownloadItem current = findById(currentItemId);
        if (current == null || !current.isSeriesEpisode()) return null;
        List<DownloadItem> eps = getEpisodesForSeries(current.seriesId);
        for (int i = 0; i < eps.size() - 1; i++) {
            if (eps.get(i).id.equals(current.id)) {
                for (int j = i + 1; j < eps.size(); j++) {
                    DownloadItem next = eps.get(j);
                    if (DownloadItem.STATUS_COMPLETED.equals(next.status) && new File(next.filePath).exists()) {
                        return next;
                    }
                }
                break;
            }
        }
        return null;
    }

    private void startService() {
        try {
            Intent intent = new Intent(appContext, DownloadService.class);
            ContextCompat.startForegroundService(appContext, intent);
        } catch (Throwable t) {
            try {
                appContext.startService(new Intent(appContext, DownloadService.class));
            } catch (Throwable e) {
                mainHandler.post(() -> Toast.makeText(appContext, "Service start error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }
    }
}
