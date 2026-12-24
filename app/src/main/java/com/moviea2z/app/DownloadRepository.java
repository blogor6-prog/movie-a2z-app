package com.moviea2z.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class DownloadRepository {

    public interface Listener {
        void onDownloadsUpdated();
    }

    private static final String PREFS_NAME = "ma2z_downloads_prefs";
    private static final String KEY_ITEMS = "download_items";
    private static DownloadRepository instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final List<DownloadItem> items = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final OkHttpClient client;

    private DownloadRepository(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.client = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build();
        loadItems();
    }

    public static synchronized DownloadRepository getInstance(Context context) {
        if (instance == null) {
            instance = new DownloadRepository(context);
        }
        return instance;
    }

    public synchronized List<DownloadItem> getItems() {
        return new ArrayList<>(items);
    }

    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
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
                if (DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
                    item.status = DownloadItem.STATUS_FAILED;
                }
                items.add(item);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void saveItems() {
        JSONArray arr = new JSONArray();
        for (DownloadItem item : items) {
            try {
                arr.put(item.toJson());
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply();
    }

    public void startDownload(String url, String title, String posterUrl, String slug) {
        if (url == null || url.trim().isEmpty()) return;

        String cleanTitle = (title == null || title.trim().isEmpty()) ? "Movie_" + System.currentTimeMillis() : title.trim();
        String safeName = cleanTitle.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (safeName.length() > 40) safeName = safeName.substring(0, 40);

        File dir = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (dir == null) dir = appContext.getFilesDir();
        if (!dir.exists()) dir.mkdirs();

        String fileName = safeName + "_" + System.currentTimeMillis() + ".mp4";
        File outFile = new File(dir, fileName);

        String id = String.valueOf(System.currentTimeMillis());
        DownloadItem item = new DownloadItem(id, cleanTitle, url, posterUrl, slug, outFile.getAbsolutePath());

        synchronized (this) {
            items.add(0, item);
            saveItems();
        }
        notifyListeners();

        String cookies = "";
        try {
            cookies = CookieManager.getInstance().getCookie(url);
        } catch (Exception ignored) {
        }
        final String finalCookies = cookies;

        executor.execute(() -> runDownload(item, outFile, finalCookies));
    }

    private void runDownload(DownloadItem item, File outFile, String cookies) {
        Request.Builder reqBuilder = new Request.Builder()
                .url(item.url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36")
                .header("Referer", "https://moviea2z.infinityfreeapp.com/");

        if (cookies != null && !cookies.isEmpty()) {
            reqBuilder.header("Cookie", cookies);
        }

        try (Response response = client.newCall(reqBuilder.build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                markFailed(item);
                return;
            }

            ResponseBody body = response.body();
            long total = body.contentLength();
            item.totalBytes = total;

            try (InputStream is = body.byteStream();
                 FileOutputStream fos = new FileOutputStream(outFile)) {

                byte[] buffer = new byte[16 * 1024];
                int read;
                long downloaded = 0;
                long lastUiUpdate = 0;

                while ((read = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, read);
                    downloaded += read;
                    item.downloadedBytes = downloaded;

                    if (total > 0) {
                        item.progress = (int) ((downloaded * 100L) / total);
                    }

                    long now = System.currentTimeMillis();
                    if (now - lastUiUpdate > 350) {
                        lastUiUpdate = now;
                        notifyListeners();
                    }
                }
                fos.flush();
            }

            item.status = DownloadItem.STATUS_COMPLETED;
            item.progress = 100;
            if (item.totalBytes <= 0) {
                item.totalBytes = outFile.length();
            }
            saveItems();
            notifyListeners();

        } catch (Exception e) {
            if (outFile.exists()) outFile.delete();
            markFailed(item);
        }
    }

    private void markFailed(DownloadItem item) {
        item.status = DownloadItem.STATUS_FAILED;
        saveItems();
        notifyListeners();
    }

    public synchronized void deleteItem(DownloadItem item) {
        if (item.filePath != null) {
            File f = new File(item.filePath);
            if (f.exists()) f.delete();
        }
        items.remove(item);
        saveItems();
        notifyListeners();
    }
}
