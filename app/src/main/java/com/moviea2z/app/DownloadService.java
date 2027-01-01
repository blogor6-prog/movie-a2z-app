package com.moviea2z.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.webkit.CookieManager;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class DownloadService extends Service {

    private static final String CHANNEL_ID = "ma2z_download_channel";
    private static final int NOTIF_ID = 1001;

    private static volatile String pauseRequestedId = "";
    private static volatile boolean isLoopRunning = false;

    private ExecutorService executor;
    private OkHttpClient client;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager notifManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static void requestPause(String itemId) {
        pauseRequestedId = itemId != null ? itemId : "";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        executor = Executors.newSingleThreadExecutor();
        client = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .dns(hostname -> {
                    List<InetAddress> list = Dns.SYSTEM.lookup(hostname);
                    List<InetAddress> out = new ArrayList<>(list.size());
                    for (InetAddress a : list) if (a instanceof Inet4Address) out.add(a);
                    for (InetAddress a : list) if (!(a instanceof Inet4Address)) out.add(a);
                    return out;
                })
                .build();
        notifManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startInForegroundSafe("Preparing download...", 0, true);
        if (!isLoopRunning) {
            isLoopRunning = true;
            executor.execute(this::processQueue);
        }
        return START_STICKY;
    }

    private void showToast(String msg) {
        mainHandler.post(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
    }

    private void processQueue() {
        acquireWakeLock();
        DownloadRepository repo = DownloadRepository.getInstance(this);

        try {
            while (true) {
                DownloadItem item = repo.getNextQueuedItem();
                if (item == null) break;

                pauseRequestedId = "";
                item.status = DownloadItem.STATUS_DOWNLOADING;
                repo.saveItems();
                repo.notifyListeners();

                boolean doneOrPaused = false;
                for (int attempt = 0; attempt < 3; attempt++) {
                    boolean sendReferer = (attempt == 0);
                    int result = downloadWithResume(repo, item, sendReferer);
                    if (result == 1 || result == 2 || result == 3) {
                        doneOrPaused = true;
                        break;
                    }
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                    }
                    if (item.id.equals(pauseRequestedId)) {
                        doneOrPaused = true;
                        break;
                    }
                }

                if (!doneOrPaused && !DownloadItem.STATUS_PAUSED.equals(item.status)) {
                    item.status = DownloadItem.STATUS_FAILED;
                    repo.saveItems();
                    repo.notifyListeners();
                }
            }
        } catch (Throwable t) {
            showToast("Download error: " + t.getMessage());
        } finally {
            isLoopRunning = false;
            releaseWakeLock();
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                } else {
                    stopForeground(true);
                }
            } catch (Throwable ignored) {
            }
            stopSelf();
        }
    }

    private int downloadWithResume(DownloadRepository repo, DownloadItem item, boolean sendReferer) {
        try {
            String fixedUrl = DownloadRepository.normalizeUrl(item.url);
            if (!fixedUrl.equals(item.url)) {
                item.url = fixedUrl;
                repo.saveItems();
            }

            if (!item.url.startsWith("http://") && !item.url.startsWith("https://")) {
                item.status = DownloadItem.STATUS_FAILED;
                repo.saveItems();
                repo.notifyListeners();
                showToast("Unsupported link: " + item.url);
                return 3;
            }

            File outFile = new File(item.filePath);
            if (outFile.getParentFile() != null && !outFile.getParentFile().exists()) {
                outFile.getParentFile().mkdirs();
            }

            long existingBytes = outFile.exists() ? outFile.length() : 0L;

            Request.Builder reqBuilder = new Request.Builder()
                    .url(item.url)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36");

            if (sendReferer) {
                reqBuilder.header("Referer", "https://movieboxhd.net/");
            }

            if (item.url.contains("moviea2z.infinityfreeapp.com")) {
                try {
                    String cookies = CookieManager.getInstance().getCookie(item.url);
                    if (cookies != null && !cookies.isEmpty()) {
                        reqBuilder.header("Cookie", cookies);
                    }
                } catch (Throwable ignored) {
                }
            }

            if (existingBytes > 0) {
                reqBuilder.header("Range", "bytes=" + existingBytes + "-");
            }

            try (Response response = client.newCall(reqBuilder.build()).execute()) {
                int code = response.code();

                if (code == 416 && existingBytes > 0) {
                    outFile.delete();
                    item.downloadedBytes = 0;
                    item.progress = 0;
                    return 0;
                }

                String ctype = response.header("Content-Type", "");
                if (!response.isSuccessful() || response.body() == null ||
                        (ctype != null && ctype.toLowerCase().contains("text/html"))) {
                    if (item.url.contains("proxy.php") && item.url.contains("url=")) {
                        String inner = Uri.parse(item.url).getQueryParameter("url");
                        if (inner != null && (inner.startsWith("http://") || inner.startsWith("https://"))) {
                            item.url = inner;
                            repo.saveItems();
                        }
                    }
                    return 0;
                }

                boolean isPartial = (code == 206);
                ResponseBody body = response.body();
                long bodyLen = body.contentLength();

                long startOffset = isPartial ? existingBytes : 0L;
                if (!isPartial && existingBytes > 0) {
                    outFile.delete();
                }

                long total = bodyLen > 0 ? (startOffset + bodyLen) : item.totalBytes;
                if (total > 0) item.totalBytes = total;

                try (InputStream is = body.byteStream();
                     BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile, isPartial), 64 * 1024)) {

                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    long downloaded = startOffset;
                    long lastUiUpdate = 0;

                    while ((read = is.read(buffer)) != -1) {
                        if (item.id.equals(pauseRequestedId) || !DownloadItem.STATUS_DOWNLOADING.equals(item.status)) {
                            bos.flush();
                            item.downloadedBytes = downloaded;
                            if (item.totalBytes > 0) {
                                item.progress = (int) ((downloaded * 100L) / item.totalBytes);
                            }
                            item.status = DownloadItem.STATUS_PAUSED;
                            repo.saveItems();
                            repo.notifyListeners();
                            return 2;
                        }

                        bos.write(buffer, 0, read);
                        downloaded += read;
                        item.downloadedBytes = downloaded;

                        if (item.totalBytes > 0) {
                            item.progress = (int) Math.min(100, (downloaded * 100L) / item.totalBytes);
                        }

                        long now = System.currentTimeMillis();
                        if (now - lastUiUpdate > 450) {
                            lastUiUpdate = now;
                            repo.notifyListeners();
                            updateNotification(item.getDisplayTitle(), item.progress, item.totalBytes <= 0);
                        }
                    }
                    bos.flush();
                }

                item.status = DownloadItem.STATUS_COMPLETED;
                item.progress = 100;
                item.downloadedBytes = outFile.length();
                if (item.totalBytes <= 0) item.totalBytes = outFile.length();
                repo.saveItems();
                repo.notifyListeners();
                return 1;
            }
        } catch (Throwable e) {
            File f = new File(item.filePath);
            item.downloadedBytes = f.exists() ? f.length() : 0L;
            repo.saveItems();
            repo.notifyListeners();
            return 0;
        }
    }

    private void createChannel() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "MOVIE A2Z Downloads",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setDescription("Background video downloads");
                if (notifManager != null) notifManager.createNotificationChannel(ch);
            }
        } catch (Throwable ignored) {
        }
    }

    private Notification buildNotification(String title, int progress, boolean indeterminate) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(indeterminate ? "Downloading..." : progress + "% completed")
                .setProgress(100, progress, indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
    }

    private void startInForegroundSafe(String title, int progress, boolean indeterminate) {
        try {
            Notification notif = buildNotification(title, progress, indeterminate);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Throwable t) {
            showToast("Service error: " + t.getMessage());
        }
    }

    private void updateNotification(String title, int progress, boolean indeterminate) {
        try {
            if (notifManager != null) {
                notifManager.notify(NOTIF_ID, buildNotification(title, progress, indeterminate));
            }
        } catch (Throwable ignored) {
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MovieA2Z::DownloadWakeLock");
                wakeLock.acquire(60 * 60 * 1000L);
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }
}
