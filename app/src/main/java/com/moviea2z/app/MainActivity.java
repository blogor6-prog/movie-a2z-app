package com.moviea2z.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends AppCompatActivity implements DownloadRepository.Listener {

    private static final String APP_PATCHES_URL = "https://ss-viral-zone-default-rtdb.firebaseio.com/ma2z_app_patches.json";
    private static final String PREF_PATCHES = "ma2z_app_patches_cache";
    private static final long AUTO_SYNC_MS = 30000L;

    private WebView webView;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar webProgressBar;
    private View webContainer;
    private View downloadsContainer;
    private TextView tvEmptyDownloads;
    private TextView tvStorageInfo;
    private TextView tvDownloadsHeader;
    private ImageButton btnSeriesBack;
    private HorizontalScrollView seasonTabsScroll;
    private LinearLayout seasonTabsContainer;
    private BottomNavigationView bottomNav;

    private DownloadRepository repo;
    private DownloadsAdapter adapter;
    private String currentSeriesId = null;
    private String currentSeriesTitle = "";
    private int selectedSeason = 1;
    private String currentSiteUrl = "";
    private boolean noticeShown = false;
    private int lastPromptedUpdateVer = 0;
    private boolean offlineDialogShown = false;
    private volatile boolean blockSwipeRefresh = false;
    private volatile boolean touchInPlayerZone = false;

    private View customView = null;
    private WebChromeClient.CustomViewCallback customViewCallback = null;
    private FrameLayout fullscreenContainer = null;

    // Inline YouTube-style Native ExoPlayer
    private FrameLayout inlinePlayerBox;
    private PlayerView inlinePlayerView;
    private ProgressBar inlineSpinner;
    private ExoPlayer inlineExo;
    private DefaultHttpDataSource.Factory inlineHttpFactory;
    private TextView btnInlineSpeed;
    private TextView btnInlineFit;
    private TextView btnInlineFs;
    private boolean isInlineFullscreen = false;
    private String currentInlineUrl = "";
    private String currentInlineSub = "";
    private String currentInlineFallback = "";
    private int inlineAttempt = 0;
    private final float[] inlineSpeeds = {1.0f, 1.25f, 1.5f, 2.0f, 0.75f};
    private int inlineSpeedIdx = 0;
    private final int[] inlineFits = {
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    };
    private final String[] inlineFitNames = {"Fit", "Fill", "Zoom"};
    private int inlineFitIdx = 0;

    private ServerSocket localProxyServer;
    private volatile int localProxyPort = 18456;
    private volatile boolean proxyRunning = false;
    private volatile String lastProxyError = "";
    private ExecutorService proxyExecutor;
    private OkHttpClient streamClient;
    private byte[] cachedIndexBytes = null;

    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private final OkHttpClient syncClient = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .dns(hostname -> {
                List<InetAddress> list = Dns.SYSTEM.lookup(hostname);
                List<InetAddress> out = new ArrayList<>(list.size());
                for (InetAddress a : list) if (a instanceof Inet4Address) out.add(a);
                for (InetAddress a : list) if (!(a instanceof Inet4Address)) out.add(a);
                return out;
            })
            .build();
    private final Handler syncHandler = new Handler(Looper.getMainLooper());
    private volatile String lastPatchesRaw = "";

    private final Runnable autoSyncRunnable = new Runnable() {
        @Override
        public void run() {
            fetchRemoteAppPatches(false);
            syncHandler.postDelayed(this, AUTO_SYNC_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setupCrashCatcher();
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        setContentView(R.layout.activity_main);

        showLastCrashIfAny();
        requestNotifPermissionIfNeeded();
        repo = DownloadRepository.getInstance(this);
        loadAssetHtmlCache();
        startLocalProxy();

        String localBaseUrl = "http://127.0.0.1:" + localProxyPort + "/assets/index.html";
        SharedPreferences sp = getSharedPreferences(PREF_PATCHES, MODE_PRIVATE);
        currentSiteUrl = sp.getString("site_url", localBaseUrl);
        if (currentSiteUrl.isEmpty()
                || currentSiteUrl.contains("infinityfreeapp.com")
                || currentSiteUrl.contains("appassets.androidplatform.net")
                || currentSiteUrl.startsWith("http://127.0.0.1")) {
            currentSiteUrl = localBaseUrl;
            sp.edit().putString("site_url", localBaseUrl).apply();
        }
        lastPatchesRaw = sp.getString("raw_json", "");

        webContainer = findViewById(R.id.webContainer);
        downloadsContainer = findViewById(R.id.downloadsContainer);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        webView = findViewById(R.id.webView);
        webProgressBar = findViewById(R.id.webProgressBar);
        tvEmptyDownloads = findViewById(R.id.tvEmptyDownloads);
        tvStorageInfo = findViewById(R.id.tvStorageInfo);
        tvDownloadsHeader = findViewById(R.id.tvDownloadsHeader);
        btnSeriesBack = findViewById(R.id.btnSeriesBack);
        seasonTabsScroll = findViewById(R.id.seasonTabsScroll);
        seasonTabsContainer = findViewById(R.id.seasonTabsContainer);
        bottomNav = findViewById(R.id.bottomNav);
        bottomNav.setVisibility(View.GONE);

        btnSeriesBack.setOnClickListener(v -> {
            currentSeriesId = null;
            currentSeriesTitle = "";
            refreshDownloadsUI();
        });

        setupInlinePlayer();
        setupSwipeRefresh();
        setupDownloadsList();
        setupWebView();
        setupNavigation();
        setupBackButton();

        repo.addListener(this);
        refreshDownloadsUI();
        webView.loadUrl(currentSiteUrl);
        fetchRemoteAppPatches(true);
        handleExtraIntent(getIntent());
    }

    private void setupInlinePlayer() {
        FrameLayout contentRoot = findViewById(android.R.id.content);
        int width = getResources().getDisplayMetrics().widthPixels;
        int playerH = Math.round(width * 9f / 16f);
        float d = getResources().getDisplayMetrics().density;

        inlinePlayerBox = new FrameLayout(this);
        inlinePlayerBox.setBackgroundColor(Color.BLACK);
        inlinePlayerBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, playerH, Gravity.TOP);
        inlinePlayerBox.setLayoutParams(boxLp);

        inlinePlayerView = new PlayerView(this);
        inlinePlayerView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        inlinePlayerView.setUseController(true);
        inlinePlayerView.setControllerShowTimeoutMs(2200);
        inlinePlayerView.setControllerHideOnTouch(true);
        inlinePlayerView.setShowPreviousButton(false);
        inlinePlayerView.setShowNextButton(false);
        inlinePlayerView.setShowRewindButton(true);
        inlinePlayerView.setShowFastForwardButton(true);
        inlinePlayerBox.addView(inlinePlayerView);

        inlineSpinner = new ProgressBar(this);
        FrameLayout.LayoutParams spLp = new FrameLayout.LayoutParams(
                Math.round(42 * d), Math.round(42 * d), Gravity.CENTER);
        inlineSpinner.setLayoutParams(spLp);
        inlineSpinner.setVisibility(View.GONE);
        inlinePlayerBox.addView(inlineSpinner);

        TextView btnBack = makeOverlayBtn("‹", d);
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Math.round(36 * d), Math.round(36 * d), Gravity.TOP | Gravity.START);
        backLp.setMargins(Math.round(10 * d), Math.round(10 * d), 0, 0);
        btnBack.setLayoutParams(backLp);
        btnBack.setTextSize(22f);
        btnBack.setOnClickListener(v -> {
            if (isInlineFullscreen) {
                toggleInlineFullscreen();
            } else {
                stopInlinePlayer();
                if (webView.canGoBack()) webView.goBack();
            }
        });
        inlinePlayerBox.addView(btnBack);

        LinearLayout topRight = new LinearLayout(this);
        topRight.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        trLp.setMargins(0, Math.round(10 * d), Math.round(10 * d), 0);
        topRight.setLayoutParams(trLp);

        btnInlineSpeed = makeOverlayBtn("1.0x", d);
        btnInlineSpeed.setOnClickListener(v -> {
            if (inlineExo == null) return;
            inlineSpeedIdx = (inlineSpeedIdx + 1) % inlineSpeeds.length;
            float sp = inlineSpeeds[inlineSpeedIdx];
            inlineExo.setPlaybackSpeed(sp);
            btnInlineSpeed.setText(sp + "x");
        });

        btnInlineFit = makeOverlayBtn("Fit", d);
        LinearLayout.LayoutParams fitLp = (LinearLayout.LayoutParams) btnInlineFit.getLayoutParams();
        fitLp.setMargins(Math.round(6 * d), 0, Math.round(6 * d), 0);
        btnInlineFit.setOnClickListener(v -> {
            inlineFitIdx = (inlineFitIdx + 1) % inlineFits.length;
            inlinePlayerView.setResizeMode(inlineFits[inlineFitIdx]);
            btnInlineFit.setText(inlineFitNames[inlineFitIdx]);
        });

        btnInlineFs = makeOverlayBtn("⛶", d);
        btnInlineFs.setOnClickListener(v -> toggleInlineFullscreen());

        topRight.addView(btnInlineSpeed);
        topRight.addView(btnInlineFit);
        topRight.addView(btnInlineFs);
        inlinePlayerBox.addView(topRight);

        inlinePlayerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) vis -> {
            btnBack.setVisibility(vis);
            topRight.setVisibility(vis);
        });

        contentRoot.addView(inlinePlayerBox);
    }

    private TextView makeOverlayBtn(String text, float d) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Math.round(10 * d), Math.round(6 * d), Math.round(10 * d), Math.round(6 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(18 * d);
        bg.setColor(0x990D0E14);
        bg.setStroke(Math.round(1 * d), 0x33FFFFFF);
        tv.setBackground(bg);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    private void applyInlineHeaders(boolean withReferer) {
        if (inlineHttpFactory == null) return;
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36");
        if (withReferer) {
            headers.put("Referer", "https://movieboxhd.net/");
        }
        inlineHttpFactory.setDefaultRequestProperties(headers);
    }

    private void ensureInlineExo() {
        if (inlineExo != null) return;
        inlineHttpFactory = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(20000)
                .setAllowCrossProtocolRedirects(true);
        applyInlineHeaders(false);

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(8000, 25000, 700, 1500)
                .build();

        inlineExo = new ExoPlayer.Builder(this)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, inlineHttpFactory)))
                .build();

        inlinePlayerView.setPlayer(inlineExo);
        inlineExo.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    inlineSpinner.setVisibility(View.VISIBLE);
                } else {
                    inlineSpinner.setVisibility(View.GONE);
                }
                if (state == Player.STATE_ENDED) {
                    webView.evaluateJavascript("if(window.__onInlineEnded) window.__onInlineEnded();", null);
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                inlineAttempt++;
                if (inlineAttempt == 1 && !currentInlineUrl.isEmpty()) {
                    applyInlineHeaders(true);
                    startInlineMedia(currentInlineUrl, currentInlineSub);
                } else if (inlineAttempt == 2 && !currentInlineUrl.isEmpty()) {
                    String proxied = "http://127.0.0.1:" + localProxyPort + "/?url=" + Uri.encode(currentInlineUrl);
                    startInlineMedia(proxied, currentInlineSub);
                } else if (inlineAttempt == 3 && !currentInlineFallback.isEmpty()) {
                    applyInlineHeaders(true);
                    startInlineMedia(currentInlineFallback, currentInlineSub);
                } else {
                    inlineSpinner.setVisibility(View.GONE);
                    Toast.makeText(MainActivity.this, "Video error: " + error.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void startInlineMedia(String url, String subUrl) {
        ensureInlineExo();
        inlinePlayerBox.setVisibility(View.VISIBLE);
        inlineSpinner.setVisibility(View.VISIBLE);

        MediaItem.Builder mb = new MediaItem.Builder().setUri(Uri.parse(url));
        if (subUrl != null && !subUrl.isEmpty()) {
            String mime = subUrl.toLowerCase(Locale.US).contains("vtt") ? MimeTypes.TEXT_VTT : MimeTypes.APPLICATION_SUBRIP;
            MediaItem.SubtitleConfiguration sub = new MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(mime)
                    .setLanguage("en")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build();
            mb.setSubtitleConfigurations(Collections.singletonList(sub));
        }

        inlineExo.setMediaItem(mb.build());
        inlineExo.prepare();
        inlineExo.setPlayWhenReady(true);
    }

    private void stopInlinePlayer() {
        if (isInlineFullscreen) toggleInlineFullscreen();
        if (inlineExo != null) {
            inlineExo.stop();
            inlineExo.clearMediaItems();
        }
        inlineSpinner.setVisibility(View.GONE);
        inlinePlayerBox.setVisibility(View.GONE);
    }

    private void toggleInlineFullscreen() {
        isInlineFullscreen = !isInlineFullscreen;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) inlinePlayerBox.getLayoutParams();
        if (isInlineFullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            inlinePlayerBox.setLayoutParams(lp);
            WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            WindowInsetsControllerCompat c = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
            c.hide(WindowInsetsCompat.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            int w = Math.min(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = Math.round(w * 9f / 16f);
            inlinePlayerBox.setLayoutParams(lp);
            WindowCompat.setDecorFitsSystemWindows(getWindow(), true);
            WindowInsetsControllerCompat c = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
            c.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    private void loadAssetHtmlCache() {
        try (InputStream is = getAssets().open("index.html");
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            cachedIndexBytes = bos.toByteArray();
        } catch (Throwable ignored) {
        }
    }

    private void startLocalProxy() {
        try {
            streamClient = new OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(45, TimeUnit.SECONDS)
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
            proxyExecutor = Executors.newCachedThreadPool();
            InetAddress loop = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
            int[] ports = {18456, 18457, 18458, 0};
            for (int p : ports) {
                try {
                    localProxyServer = new ServerSocket(p, 50, loop);
                    localProxyPort = localProxyServer.getLocalPort();
                    break;
                } catch (Throwable ignored) {
                }
            }
            if (localProxyServer == null) return;
            proxyRunning = true;
            proxyExecutor.execute(() -> {
                while (proxyRunning && localProxyServer != null && !localProxyServer.isClosed()) {
                    try {
                        Socket client = localProxyServer.accept();
                        proxyExecutor.execute(() -> handleProxyClient(client));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void handleProxyClient(Socket client) {
        try {
            client.setSoTimeout(30000);
            BufferedReader br = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
            String reqLine = br.readLine();
            if (reqLine == null || reqLine.isEmpty()) return;

            String rangeHeader = null;
            String line;
            while ((line = br.readLine()) != null && !line.isEmpty()) {
                if (line.toLowerCase(Locale.US).startsWith("range:")) {
                    rangeHeader = line.substring(6).trim();
                }
            }

            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String path = parts[1];

            OutputStream out = client.getOutputStream();
            if ("OPTIONS".equalsIgnoreCase(method)) {
                String opt = "HTTP/1.1 204 No Content\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                        "Access-Control-Allow-Headers: Range, Content-Type\r\n" +
                        "Connection: close\r\n\r\n";
                out.write(opt.getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return;
            }

            String cleanPath = path.contains("?") ? path.substring(0, path.indexOf("?")) : path;
            String targetUrl = Uri.parse("http://127.0.0.1" + path).getQueryParameter("url");

            if ((cleanPath.equals("/assets/index.html") || cleanPath.equals("/")) && targetUrl == null) {
                if (cachedIndexBytes == null) loadAssetHtmlCache();
                byte[] html = cachedIndexBytes != null ? cachedIndexBytes : "<h1>Missing index.html</h1>".getBytes(StandardCharsets.UTF_8);
                String hdr = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: text/html; charset=utf-8\r\n" +
                        "Content-Length: " + html.length + "\r\n" +
                        "Cache-Control: no-cache\r\n" +
                        "Connection: close\r\n\r\n";
                out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                if (!"HEAD".equalsIgnoreCase(method)) out.write(html);
                out.flush();
                return;
            }

            if (targetUrl == null || (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://"))) {
                out.write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return;
            }

            Request.Builder rb = new Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                    .header("Referer", "https://movieboxhd.net/");

            if (rangeHeader != null && !rangeHeader.isEmpty()) {
                rb.header("Range", rangeHeader);
            }
            if ("HEAD".equalsIgnoreCase(method)) {
                rb.head();
            }

            try (Response res = streamClient.newCall(rb.build()).execute()) {
                int code = res.code();
                if (code >= 400) lastProxyError = "HTTP " + code;
                else lastProxyError = "";

                String msg = (code == 206) ? "Partial Content" : (code == 200 ? "OK" : res.message());
                if (msg == null || msg.isEmpty()) msg = "OK";

                String ct = res.header("Content-Type");
                if (ct == null || ct.isEmpty() || ct.toLowerCase(Locale.US).contains("octet-stream")) {
                    ct = "video/mp4";
                }

                StringBuilder hdr = new StringBuilder();
                hdr.append("HTTP/1.1 ").append(code).append(" ").append(msg).append("\r\n");
                hdr.append("Access-Control-Allow-Origin: *\r\n");
                hdr.append("Accept-Ranges: bytes\r\n");
                hdr.append("Connection: close\r\n");
                hdr.append("Content-Type: ").append(ct).append("\r\n");

                String cl = res.header("Content-Length");
                if (cl != null) hdr.append("Content-Length: ").append(cl).append("\r\n");
                String cr = res.header("Content-Range");
                if (cr != null) hdr.append("Content-Range: ").append(cr).append("\r\n");
                hdr.append("\r\n");

                out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));

                if (!"HEAD".equalsIgnoreCase(method) && res.body() != null) {
                    InputStream is = res.body().byteStream();
                    byte[] buf = new byte[32 * 1024];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                }
                out.flush();
            }
        } catch (Throwable e) {
            lastProxyError = e.getClass().getSimpleName();
        } finally {
            try {
                client.close();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleExtraIntent(intent);
    }

    private void handleExtraIntent(Intent intent) {
        if (intent == null) return;
        String openSlug = intent.getStringExtra("open_watch_slug");
        if (openSlug != null && !openSlug.isEmpty()) {
            stopInlinePlayer();
            bottomNav.setVisibility(View.GONE);
            bottomNav.setSelectedItemId(R.id.nav_home);
            webContainer.setVisibility(View.VISIBLE);
            downloadsContainer.setVisibility(View.GONE);
            String sep = currentSiteUrl.contains("?") ? "&" : "?";
            webView.loadUrl(currentSiteUrl + sep + "watch=" + Uri.encode(openSlug));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncHandler.removeCallbacks(autoSyncRunnable);
        syncHandler.postDelayed(autoSyncRunnable, AUTO_SYNC_MS);
    }

    @Override
    protected void onPause() {
        syncHandler.removeCallbacks(autoSyncRunnable);
        if (inlineExo != null && inlineExo.isPlaying()) inlineExo.pause();
        super.onPause();
    }

    private void setupSwipeRefresh() {
        swipeRefresh.setColorSchemeColors(0xFFE50914);
        swipeRefresh.setProgressBackgroundColorSchemeColor(0xFF181820);
        swipeRefresh.setOnChildScrollUpCallback((parent, child) ->
                (inlinePlayerBox != null && inlinePlayerBox.getVisibility() == View.VISIBLE)
                        || touchInPlayerZone || blockSwipeRefresh || webView.canScrollVertically(-1));
        swipeRefresh.setOnRefreshListener(() -> {
            offlineDialogShown = false;
            fetchRemoteAppPatches(true);
            webView.reload();
            swipeRefresh.postDelayed(() -> {
                if (swipeRefresh.isRefreshing()) swipeRefresh.setRefreshing(false);
            }, 450);
        });
    }

    private void fetchRemoteAppPatches(boolean forceApply) {
        netExecutor.execute(() -> {
            try {
                Request req = new Request.Builder()
                        .url(APP_PATCHES_URL + "?t=" + System.currentTimeMillis())
                        .build();
                try (Response res = syncClient.newCall(req).execute()) {
                    if (!res.isSuccessful() || res.body() == null) return;
                    String body = res.body().string();
                    if (body == null || body.equals("null") || body.trim().isEmpty()) return;
                    if (!forceApply && body.equals(lastPatchesRaw)) return;

                    lastPatchesRaw = body;
                    JSONObject root = new JSONObject(body);
                    SharedPreferences sp = getSharedPreferences(PREF_PATCHES, MODE_PRIVATE);
                    sp.edit().putString("raw_json", body).apply();

                    JSONObject cfg = root.optJSONObject("config");
                    if (cfg != null) {
                        runOnUiThread(() -> handleRemoteConfig(cfg));
                    }
                    runOnUiThread(this::injectCachedAppPatches);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private void handleRemoteConfig(JSONObject cfg) {
        int remoteVer = cfg.optInt("min_version_code", 0);
        String apkUrl = cfg.optString("apk_url", "").trim();
        String notice = cfg.optString("notice", "").trim();
        boolean forceUpdate = cfg.optBoolean("force_update", false);

        int localVer = 1;
        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            localVer = pInfo.versionCode;
        } catch (Exception ignored) {
        }

        if (remoteVer > localVer && !apkUrl.isEmpty()) {
            if (remoteVer > lastPromptedUpdateVer) {
                lastPromptedUpdateVer = remoteVer;
                AlertDialog.Builder builder = new AlertDialog.Builder(this)
                        .setTitle("🚀 নতুন অ্যাপ আপডেট এসেছে!")
                        .setMessage(notice.isEmpty() ? "অ্যাপের নতুন ভার্সন পাওয়া গেছে। আরও ফাস্ট ও স্মুথ অভিজ্ঞতার জন্য এখনই আপডেট করুন।" : notice)
                        .setPositiveButton("এখনই আপডেট করুন", (d, w) -> {
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)));
                            } catch (Exception ignored) {
                            }
                        });
                if (forceUpdate) {
                    builder.setCancelable(false);
                } else {
                    builder.setNegativeButton("পরে", null);
                }
                builder.show();
            }
        } else if (!noticeShown && !notice.isEmpty()) {
            SharedPreferences sp = getSharedPreferences(PREF_PATCHES, MODE_PRIVATE);
            String lastNotice = sp.getString("last_notice", "");
            if (!notice.equals(lastNotice)) {
                sp.edit().putString("last_notice", notice).apply();
                noticeShown = true;
                new AlertDialog.Builder(this)
                        .setTitle("MOVIE A2Z Notice")
                        .setMessage(notice)
                        .setPositiveButton("OK", null)
                        .show();
            }
        }
    }

    private void injectSmartHelper() {
        String helper = "(function(){if(window.__ma2zSmartHelp)return;window.__ma2zSmartHelp=true;" +
                "document.addEventListener('touchstart',function(e){" +
                "  var inP=e.target&&e.target.closest&&e.target.closest('#custom-player,#stage-box,#vid-gesture-layer,#vid-bottom-bar,#v-seek');" +
                "  if(window.MA2ZApp&&window.MA2ZApp.setSwipeLock)window.MA2ZApp.setSwipeLock(!!inP);" +
                "},{passive:true});" +
                "document.addEventListener('touchend',function(){" +
                "  if(window.MA2ZApp&&window.MA2ZApp.setSwipeLock)window.MA2ZApp.setSwipeLock(false);" +
                "},{passive:true});" +
                "})();";
        webView.evaluateJavascript(helper, null);
    }

    private void injectCachedAppPatches() {
        injectSmartHelper();
        try {
            SharedPreferences sp = getSharedPreferences(PREF_PATCHES, MODE_PRIVATE);
            String raw = sp.getString("raw_json", "");
            if (raw.isEmpty()) return;

            JSONObject root = new JSONObject(raw);
            Object patchesObj = root.opt("patches");
            if (patchesObj == null) return;

            StringBuilder combined = new StringBuilder();
            if (patchesObj instanceof JSONArray) {
                JSONArray arr = (JSONArray) patchesObj;
                for (int i = 0; i < arr.length(); i++) {
                    appendPatchIfEnabled(combined, arr.optJSONObject(i));
                }
            } else if (patchesObj instanceof JSONObject) {
                JSONObject map = (JSONObject) patchesObj;
                Iterator<String> keys = map.keys();
                while (keys.hasNext()) {
                    appendPatchIfEnabled(combined, map.optJSONObject(keys.next()));
                }
            }

            if (combined.length() > 0) {
                webView.evaluateJavascript(combined.toString(), null);
            }
        } catch (Throwable ignored) {
        }
    }

    private void appendPatchIfEnabled(StringBuilder sb, JSONObject patch) {
        if (patch == null) return;
        boolean enabled = patch.optBoolean("enabled", true);
        String code = patch.optString("code", "");
        String id = patch.optString("id", "patch_" + Math.abs(code.hashCode())).replaceAll("[^a-zA-Z0-9_]", "_");
        if (!enabled || code.trim().isEmpty()) return;
        int verHash = Math.abs(code.hashCode());

        sb.append("try{if(!window.__ma2z_p_").append(id).append("_").append(verHash).append("){")
          .append("window.__ma2z_p_").append(id).append("_").append(verHash).append("=true;\n")
          .append(code)
          .append("\n}}catch(e){console.log('PatchErr',e);}\n");
    }

    private void setupCrashCatcher() {
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                SharedPreferences sp = getSharedPreferences("ma2z_crash", MODE_PRIVATE);
                sp.edit().putString("trace", Log.getStackTraceString(e)).apply();
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private void showLastCrashIfAny() {
        SharedPreferences sp = getSharedPreferences("ma2z_crash", MODE_PRIVATE);
        String trace = sp.getString("trace", "");
        if (trace != null && !trace.isEmpty()) {
            sp.edit().remove("trace").apply();
            String shortTrace = trace.length() > 900 ? trace.substring(0, 900) : trace;
            new AlertDialog.Builder(this)
                    .setTitle("Last Error Info")
                    .setMessage(shortTrace)
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }

    private void setupDownloadsList() {
        RecyclerView rvDownloads = findViewById(R.id.rvDownloads);
        rvDownloads.setLayoutManager(new LinearLayoutManager(this));
        adapter = new DownloadsAdapter(new DownloadsAdapter.ActionCallback() {
            @Override
            public void onPlay(DownloadItem item) {
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_URL, item.filePath);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, item.getDisplayTitle());
                intent.putExtra(PlayerActivity.EXTRA_IS_OFFLINE, true);
                intent.putExtra(PlayerActivity.EXTRA_ITEM_ID, item.id);
                startActivity(intent);
            }

            @Override
            public void onPause(DownloadItem item) { repo.pauseItem(item); }

            @Override
            public void onResume(DownloadItem item) { repo.resumeItem(item); }

            @Override
            public void onDeleteItem(DownloadItem item) {
                repo.deleteItem(item);
                Toast.makeText(MainActivity.this, "Deleted", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onOpenSeries(DownloadRepository.DisplayRow seriesRow) {
                currentSeriesId = seriesRow.seriesId;
                currentSeriesTitle = seriesRow.seriesTitle;
                selectedSeason = 1;
                refreshDownloadsUI();
            }

            @Override
            public void onResumeSeries(DownloadRepository.DisplayRow seriesRow) { repo.resumeSeries(seriesRow.seriesId); }

            @Override
            public void onDeleteSeries(DownloadRepository.DisplayRow seriesRow) {
                repo.deleteSeries(seriesRow.seriesId);
                Toast.makeText(MainActivity.this, "Series deleted", Toast.LENGTH_SHORT).show();
            }
        });
        rvDownloads.setAdapter(adapter);
    }

    private boolean isDirectDownloadUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        return u.contains(".mp4") || u.contains(".mkv") || u.contains("hakunaymatata")
                || u.contains("/api/media/") || u.contains("proxy.php") || u.contains("download=");
    }

    private void grabPageMetaAndDownload(String url) {
        repo.enqueueSingle(url, "MOVIE A2Z Video", "", "");
        Toast.makeText(this, "Added to Downloads", Toast.LENGTH_SHORT).show();
    }

    private void hideFullscreenView() {
        if (customView == null) return;
        FrameLayout decor = (FrameLayout) getWindow().getDecorView();
        if (fullscreenContainer != null) {
            decor.removeView(fullscreenContainer);
            fullscreenContainer = null;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        customView = null;
        if (customViewCallback != null) {
            try { customViewCallback.onCustomViewHidden(); } catch (Exception ignored) {}
            customViewCallback = null;
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface", "ClickableViewAccessibility"})
    private void setupWebView() {
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        final float playerTouchZonePx = 280f * getResources().getDisplayMetrics().density;
        webView.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                String curUrl = webView.getUrl();
                touchInPlayerZone = (curUrl != null && curUrl.contains("watch=") && event.getY() <= playerTouchZonePx);
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                touchInPlayerZone = false;
                blockSwipeRefresh = false;
            }
            return false;
        });

        webView.addJavascriptInterface(new WebAppBridge(), "MA2ZApp");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress < 100) {
                    webProgressBar.setVisibility(View.VISIBLE);
                    webProgressBar.setProgress(newProgress);
                } else {
                    webProgressBar.setVisibility(View.GONE);
                }
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) { hideFullscreenView(); return; }
                customView = view;
                customViewCallback = callback;
                fullscreenContainer = new FrameLayout(MainActivity.this);
                fullscreenContainer.setBackgroundColor(Color.BLACK);
                fullscreenContainer.addView(customView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                FrameLayout decor = (FrameLayout) getWindow().getDecorView();
                decor.addView(fullscreenContainer, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            }

            @Override
            public void onHideCustomView() { hideFullscreenView(); }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                webProgressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (swipeRefresh.isRefreshing()) swipeRefresh.setRefreshing(false);
                injectCachedAppPatches();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                injectCachedAppPatches();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame() && !offlineDialogShown) {
                    offlineDialogShown = true;
                    runOnUiThread(() -> new AlertDialog.Builder(MainActivity.this)
                            .setTitle("ইন্টারনেট সংযোগ নেই")
                            .setMessage("আপনি চাইলে এখনই ডাউনলোড করা ভিডিওগুলো অফলাইনে দেখতে পারেন।")
                            .setPositiveButton("Downloads দেখুন", (d, w) -> {
                                stopInlinePlayer();
                                webContainer.setVisibility(View.GONE);
                                downloadsContainer.setVisibility(View.VISIBLE);
                                bottomNav.setVisibility(View.VISIBLE);
                                bottomNav.setSelectedItemId(R.id.nav_downloads);
                                refreshDownloadsUI();
                            })
                            .setNegativeButton("আবার চেষ্টা করুন", (d, w) -> {
                                offlineDialogShown = false;
                                webView.reload();
                            })
                            .show());
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith("http://127.0.0.1") || url.contains("chitrobox.xviberx.workers.dev")) {
                    return false;
                }
                if (isDirectDownloadUrl(url)) {
                    grabPageMetaAndDownload(url);
                    return true;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                }
                return true;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) ->
                grabPageMetaAndDownload(url));
    }

    private void setupNavigation() {
        bottomNav.setOnItemSelectedListener(item -> {
            if (item.getItemId() == R.id.nav_home) {
                bottomNav.setVisibility(View.GONE);
                webContainer.setVisibility(View.VISIBLE);
                downloadsContainer.setVisibility(View.GONE);
                return true;
            } else if (item.getItemId() == R.id.nav_downloads) {
                stopInlinePlayer();
                webContainer.setVisibility(View.GONE);
                downloadsContainer.setVisibility(View.VISIBLE);
                bottomNav.setVisibility(View.VISIBLE);
                refreshDownloadsUI();
                return true;
            }
            return false;
        });
    }

    private void setupBackButton() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (isInlineFullscreen) {
                    toggleInlineFullscreen();
                } else if (customView != null) {
                    hideFullscreenView();
                } else if (downloadsContainer.getVisibility() == View.VISIBLE) {
                    if (currentSeriesId != null) {
                        currentSeriesId = null;
                        currentSeriesTitle = "";
                        refreshDownloadsUI();
                    } else {
                        bottomNav.setVisibility(View.GONE);
                        webContainer.setVisibility(View.VISIBLE);
                        downloadsContainer.setVisibility(View.GONE);
                    }
                } else {
                    if (inlinePlayerBox.getVisibility() == View.VISIBLE) {
                        stopInlinePlayer();
                    }
                    if (webView.canGoBack()) {
                        webView.goBack();
                    } else {
                        finish();
                    }
                }
            }
        });
    }

    private void renderSeasonTabs(List<DownloadItem> allEpisodes) {
        Set<Integer> seasonSet = new LinkedHashSet<>();
        for (DownloadItem ep : allEpisodes) seasonSet.add(ep.season > 0 ? ep.season : 1);
        List<Integer> seasons = new ArrayList<>(seasonSet);
        Collections.sort(seasons);

        if (seasons.isEmpty()) { seasonTabsScroll.setVisibility(View.GONE); return; }
        if (!seasons.contains(selectedSeason)) selectedSeason = seasons.get(0);

        seasonTabsScroll.setVisibility(View.VISIBLE);
        seasonTabsContainer.removeAllViews();

        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(14 * density), padV = Math.round(7 * density), marginR = Math.round(8 * density);

        for (int s : seasons) {
            TextView pill = new TextView(this);
            pill.setText("Season " + s);
            pill.setTextSize(13f);
            pill.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, marginR, 0);
            pill.setLayoutParams(lp);

            boolean active = (s == selectedSeason);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(20 * density);
            bg.setColor(active ? 0xFFE50914 : 0xFF1F1F2B);
            pill.setBackground(bg);
            pill.setTextColor(active ? 0xFFFFFFFF : 0xFFAAAAAA);
            pill.setOnClickListener(v -> { selectedSeason = s; refreshDownloadsUI(); });
            seasonTabsContainer.addView(pill);
        }
    }

    private void refreshDownloadsUI() {
        if (currentSeriesId != null) {
            List<DownloadItem> allEps = repo.getEpisodesForSeries(currentSeriesId);
            if (allEps.isEmpty()) {
                currentSeriesId = null; currentSeriesTitle = "";
            } else {
                btnSeriesBack.setVisibility(View.VISIBLE);
                tvDownloadsHeader.setText(currentSeriesTitle);
                renderSeasonTabs(allEps);

                List<DownloadItem> seasonEps = new ArrayList<>();
                for (DownloadItem ep : allEps) {
                    if ((ep.season > 0 ? ep.season : 1) == selectedSeason) seasonEps.add(ep);
                }
                adapter.submitEpisodes(seasonEps);
                tvStorageInfo.setText("S" + selectedSeason + " • " + seasonEps.size() + " eps");
                tvEmptyDownloads.setVisibility(View.GONE);
                return;
            }
        }

        seasonTabsScroll.setVisibility(View.GONE);
        btnSeriesBack.setVisibility(View.GONE);
        tvDownloadsHeader.setText("Downloads");
        List<DownloadRepository.DisplayRow> rows = repo.getMainDisplayRows();
        adapter.submitMainRows(rows);
        tvStorageInfo.setText(rows.size() + " items");
        tvEmptyDownloads.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onDownloadsUpdated() { refreshDownloadsUI(); }

    @Override
    protected void onDestroy() {
        if (inlineExo != null) {
            inlineExo.release();
            inlineExo = null;
        }
        proxyRunning = false;
        if (localProxyServer != null) {
            try { localProxyServer.close(); } catch (Throwable ignored) {}
        }
        if (proxyExecutor != null) proxyExecutor.shutdownNow();
        syncHandler.removeCallbacksAndMessages(null);
        netExecutor.shutdownNow();
        repo.removeListener(this);
        super.onDestroy();
    }

    public class WebAppBridge {
        @JavascriptInterface public boolean isApp() { return true; }
        @JavascriptInterface public String getAppVersion() { return "5.0"; }
        @JavascriptInterface public int getProxyPort() { return localProxyPort; }
        @JavascriptInterface public String getLastProxyError() { return lastProxyError; }
        @JavascriptInterface public void setSwipeLock(boolean lock) { blockSwipeRefresh = lock; }

        @JavascriptInterface
        public void playInline(String url, String title, String subUrl, String fallbackUrl) {
            runOnUiThread(() -> {
                currentInlineUrl = DownloadRepository.normalizeUrl(url);
                currentInlineSub = subUrl != null ? subUrl : "";
                currentInlineFallback = fallbackUrl != null ? fallbackUrl : "";
                inlineAttempt = 0;
                ensureInlineExo();
                applyInlineHeaders(false);
                startInlineMedia(currentInlineUrl, currentInlineSub);
            });
        }

        @JavascriptInterface
        public void setInlineSub(String subUrl) {
            runOnUiThread(() -> {
                currentInlineSub = subUrl != null ? subUrl : "";
                if (inlineExo != null && !currentInlineUrl.isEmpty()) {
                    long pos = inlineExo.getCurrentPosition();
                    startInlineMedia(currentInlineUrl, currentInlineSub);
                    if (pos > 0) inlineExo.seekTo(pos);
                }
            });
        }

        @JavascriptInterface
        public void stopInline() {
            runOnUiThread(() -> stopInlinePlayer());
        }

        @JavascriptInterface
        public void playVideo(String url, String title, String posterUrl, String slug) {
            runOnUiThread(() -> {
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_URL, DownloadRepository.normalizeUrl(url));
                intent.putExtra(PlayerActivity.EXTRA_TITLE, title);
                intent.putExtra(PlayerActivity.EXTRA_IS_OFFLINE, false);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public void downloadVideo(String url, String title, String posterUrl, String slug) {
            runOnUiThread(() -> {
                repo.enqueueSingle(url, title, posterUrl, slug);
                Toast.makeText(MainActivity.this, "Added to Downloads: " + title, Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void downloadEpisode(String url, String title, String posterUrl, String slug,
                                    String seriesId, String seriesTitle, int season, int episode) {
            runOnUiThread(() -> {
                repo.enqueueEpisode(url, title, posterUrl, slug, seriesId, seriesTitle, season, episode);
                Toast.makeText(MainActivity.this, "Queued: " + seriesTitle + " S" + season + "E" + episode, Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void downloadBatch(String jsonArrayStr) {
            runOnUiThread(() -> {
                repo.enqueueBatch(jsonArrayStr);
                Toast.makeText(MainActivity.this, "Episodes added to Download Queue!", Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void fetchSub(String subUrl) {
            new Thread(() -> {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(subUrl).openConnection();
                    c.setRequestProperty("User-Agent", "Mozilla/5.0");
                    InputStream is = c.getInputStream();
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = is.read(b)) != -1) buf.write(b, 0, n);
                    is.close();
                    String b64 = Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP);
                    runOnUiThread(() -> webView.evaluateJavascript("if(window.__onMa2zSub) window.__onMa2zSub('" + b64 + "');", null));
                } catch (Exception ignored) {
                }
            }).start();
        }

        @JavascriptInterface
        public void openDownloads() {
            runOnUiThread(() -> {
                stopInlinePlayer();
                webContainer.setVisibility(View.GONE);
                downloadsContainer.setVisibility(View.VISIBLE);
                bottomNav.setVisibility(View.VISIBLE);
                bottomNav.setSelectedItemId(R.id.nav_downloads);
                refreshDownloadsUI();
            });
        }

        @JavascriptInterface
        public void refreshAppPatches() { fetchRemoteAppPatches(true); }
    }
}
