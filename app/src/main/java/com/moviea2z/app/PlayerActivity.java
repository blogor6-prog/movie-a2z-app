package com.moviea2z.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class PlayerActivity extends AppCompatActivity {

    public static final String EXTRA_URL = "extra_url";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_IS_OFFLINE = "extra_is_offline";
    public static final String EXTRA_ITEM_ID = "extra_item_id";
    private static final String API_BASE = "https://cpapi.devzar.dpdns.org/api/public/v1";
    private static final String PREF_RESUME = "ma2z_resume_positions";

    private ExoPlayer player;
    private PlayerView playerView;
    private FrameLayout playerContainer;
    private ScrollView detailsScrollView;
    private View topBar;
    private TextView tvTitle, btnSpeed, tvGestureOsd;
    private TextView tvMovieHeaderTitle, tvMovieMeta, tvResourcesSub, btnRefreshForYou;
    private ImageView ivMiniPoster;
    private View btnDetailsPill, btnDownloadMorePill;
    private View playerSeasonScroll, forYouSection;
    private LinearLayout playerSeasonTabs, resourcesContainer, forYouGridContainer;
    private ImageButton btnNextEp, btnUnlock;

    private AudioManager audioManager;
    private int maxVolume;
    private float currentBrightness = -1f;
    private float volumeAccumulator = -1f;
    private boolean isLocked = false;
    private boolean isOfflineMode = true;

    private final float[] speeds = {1.0f, 1.25f, 1.5f, 2.0f, 0.75f};
    private int speedIndex = 0;

    private final int[] resizeModes = {
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    };
    private final String[] resizeNames = {"Fit", "Stretch", "Zoom"};
    private int resizeIndex = 0;

    private String currentItemId = "";
    private DownloadItem currentItem = null;
    private DownloadItem nextEpisodeItem = null;
    private int selectedSeason = 1;
    private int forYouPage = 1;

    private final Handler osdHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideOsdRunnable = () -> {
        if (tvGestureOsd != null) tvGestureOsd.setVisibility(View.GONE);
    };

    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private final OkHttpClient apiClient = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        setContentView(R.layout.activity_player);

        playerContainer = findViewById(R.id.playerContainer);
        detailsScrollView = findViewById(R.id.detailsScrollView);
        playerView = findViewById(R.id.playerView);
        topBar = findViewById(R.id.topBar);
        tvTitle = findViewById(R.id.tvVideoTitle);
        btnSpeed = findViewById(R.id.btnSpeed);
        tvGestureOsd = findViewById(R.id.tvGestureOsd);
        btnNextEp = findViewById(R.id.btnNextEp);
        btnUnlock = findViewById(R.id.btnUnlock);

        tvMovieHeaderTitle = findViewById(R.id.tvMovieHeaderTitle);
        tvMovieMeta = findViewById(R.id.tvMovieMeta);
        tvResourcesSub = findViewById(R.id.tvResourcesSub);
        btnRefreshForYou = findViewById(R.id.btnRefreshForYou);
        ivMiniPoster = findViewById(R.id.ivMiniPoster);
        btnDetailsPill = findViewById(R.id.btnDetailsPill);
        btnDownloadMorePill = findViewById(R.id.btnDownloadMorePill);
        playerSeasonScroll = findViewById(R.id.playerSeasonScroll);
        playerSeasonTabs = findViewById(R.id.playerSeasonTabs);
        resourcesContainer = findViewById(R.id.resourcesContainer);
        forYouSection = findViewById(R.id.forYouSection);
        forYouGridContainer = findViewById(R.id.forYouGridContainer);

        ImageButton btnBack = findViewById(R.id.btnBack);
        ImageButton btnAspect = findViewById(R.id.btnAspect);
        ImageButton btnRotate = findViewById(R.id.btnRotate);
        ImageButton btnLock = findViewById(R.id.btnLock);

        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        }

        String urlOrPath = getIntent().getStringExtra(EXTRA_URL);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        isOfflineMode = getIntent().getBooleanExtra(EXTRA_IS_OFFLINE, false);
        String itemId = getIntent().getStringExtra(EXTRA_ITEM_ID);
        if (itemId != null) {
            currentItemId = itemId;
            currentItem = DownloadRepository.getInstance(this).findById(currentItemId);
            if (currentItem != null) {
                selectedSeason = currentItem.season > 0 ? currentItem.season : 1;
            }
        }

        if (title != null && !title.isEmpty()) tvTitle.setText(cleanDisplayName(title));

        stylePill(btnDetailsPill, 0xFF1A1C24);
        stylePill(btnDownloadMorePill, 0xFF1A1C24);
        stylePill(btnRefreshForYou, 0xFF181A24);

        playerView.setShowPreviousButton(false);
        playerView.setShowNextButton(false);
        playerView.setShowRewindButton(false);
        playerView.setShowFastForwardButton(false);

        btnBack.setOnClickListener(v -> handleBackAction());
        btnSpeed.setOnClickListener(v -> cycleSpeed());
        btnAspect.setOnClickListener(v -> cycleAspect());
        btnRotate.setOnClickListener(v -> toggleOrientation());
        btnLock.setOnClickListener(v -> setLocked(true));
        btnUnlock.setOnClickListener(v -> setLocked(false));
        btnNextEp.setOnClickListener(v -> playNextEpisode());
        btnDetailsPill.setOnClickListener(v -> openMoviePageDetails());
        btnDownloadMorePill.setOnClickListener(v -> openDownloadMoreInMain());
        btnRefreshForYou.setOnClickListener(v -> {
            forYouPage = (forYouPage % 6) + 1;
            loadForYouIfOnline(true);
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackAction();
            }
        });

        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            if (!isLocked) topBar.setVisibility(visibility);
        });

        setupGestures();
        initPlayer(urlOrPath, isOfflineMode);
        refreshNextEpisodeButton();
        renderMovieBoxDetailsUI();
        applyLayoutForOrientation(getResources().getConfiguration().orientation);
        loadForYouIfOnline(false);
    }

    private String cleanDisplayName(String s) {
        if (s == null) return "";
        return s.replaceAll("(?i)\\s*by\\s+cine-pulse\\.cyou\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private void handleBackAction() {
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else {
            finish();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyLayoutForOrientation(newConfig.orientation);
    }

    private void applyLayoutForOrientation(int orientation) {
        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            detailsScrollView.setVisibility(View.GONE);
            ViewGroup.LayoutParams lp = playerContainer.getLayoutParams();
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            playerContainer.setLayoutParams(lp);
            hideSystemUI();
        } else {
            detailsScrollView.setVisibility(View.VISIBLE);
            ViewGroup.LayoutParams lp = playerContainer.getLayoutParams();
            int width = getResources().getDisplayMetrics().widthPixels;
            lp.height = Math.round(width * 9f / 16f);
            playerContainer.setLayoutParams(lp);
            showSystemUI();
        }
    }

    private void stylePill(View v, int color) {
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(24 * d);
        gd.setColor(color);
        v.setBackground(gd);
    }

    private void renderMovieBoxDetailsUI() {
        String displayTitle = tvTitle.getText().toString();
        String poster = "";
        boolean isSeries = false;

        if (currentItem != null) {
            isSeries = currentItem.isSeriesEpisode();
            displayTitle = isSeries && !currentItem.seriesTitle.isEmpty()
                    ? cleanDisplayName(currentItem.seriesTitle)
                    : cleanDisplayName(currentItem.title);
            poster = currentItem.posterUrl;
        }

        tvMovieHeaderTitle.setText(displayTitle);
        if (poster != null && !poster.isEmpty()) {
            Glide.with(this).load(poster).circleCrop().into(ivMiniPoster);
        }

        boolean online = isOnline();
        btnDownloadMorePill.setVisibility(online ? View.VISIBLE : View.GONE);

        if (isSeries && currentItem != null) {
            List<DownloadItem> allEps = DownloadRepository.getInstance(this).getEpisodesForSeries(currentItem.seriesId);
            Set<Integer> seasons = new LinkedHashSet<>();
            int completedCount = 0;
            for (DownloadItem ep : allEps) {
                seasons.add(ep.season > 0 ? ep.season : 1);
                if (DownloadItem.STATUS_COMPLETED.equals(ep.status)) completedCount++;
            }
            List<Integer> seasonList = new ArrayList<>(seasons);
            Collections.sort(seasonList);

            tvMovieMeta.setText("📺 Series  |  " + (online ? "Downloaded" : "Offline") + "  |  " + completedCount + " / " + allEps.size() + " Episodes");
            tvResourcesSub.setText(completedCount + " downloaded");

            renderSeasonTabs(seasonList, allEps);
            renderEpisodeCards(allEps);
        } else {
            long sz = currentItem != null
                    ? (currentItem.totalBytes > 0 ? currentItem.totalBytes : (currentItem.filePath != null ? new File(currentItem.filePath).length() : 0))
                    : 0;
            tvMovieMeta.setText("🎬 Movie  |  " + (isOfflineMode ? "Offline Ready" : "Streaming") + (sz > 0 ? ("  |  " + formatSize(sz)) : ""));
            tvResourcesSub.setText(isOfflineMode ? "1 Downloaded" : "Online Stream");
            playerSeasonScroll.setVisibility(View.GONE);
            renderSingleMovieCard(sz);
        }
    }

    private void renderSeasonTabs(List<Integer> seasons, List<DownloadItem> allEps) {
        if (seasons.size() <= 1) {
            playerSeasonScroll.setVisibility(View.GONE);
            return;
        }
        if (!seasons.contains(selectedSeason)) selectedSeason = seasons.get(0);
        playerSeasonScroll.setVisibility(View.VISIBLE);
        playerSeasonTabs.removeAllViews();

        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(14 * d);
        int padV = Math.round(6 * d);
        int marR = Math.round(8 * d);

        for (int s : seasons) {
            TextView pill = new TextView(this);
            pill.setText(String.format(Locale.US, "Season %d", s));
            pill.setTextSize(12.5f);
            pill.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, marR, 0);
            pill.setLayoutParams(lp);

            boolean active = (s == selectedSeason);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(18 * d);
            bg.setColor(active ? 0xFF1DB954 : 0xFF181A22);
            pill.setBackground(bg);
            pill.setTextColor(active ? 0xFFFFFFFF : 0xFF9CA3AF);

            pill.setOnClickListener(v -> {
                selectedSeason = s;
                renderSeasonTabs(seasons, allEps);
                renderEpisodeCards(allEps);
            });
            playerSeasonTabs.addView(pill);
        }
    }

    private void renderSingleMovieCard(long sizeBytes) {
        resourcesContainer.removeAllViews();
        View card = buildEpisodeCardView("Full Video", sizeBytes > 0 ? formatSize(sizeBytes) : "Playing", true, v -> {
            if (player != null) {
                player.seekTo(0);
                player.play();
            }
        });
        resourcesContainer.addView(card);
    }

    private void renderEpisodeCards(List<DownloadItem> allEps) {
        resourcesContainer.removeAllViews();
        List<DownloadItem> filtered = new ArrayList<>();
        for (DownloadItem ep : allEps) {
            int s = ep.season > 0 ? ep.season : 1;
            if (s == selectedSeason) filtered.add(ep);
        }

        float d = getResources().getDisplayMetrics().density;
        int gap = Math.round(8 * d);

        LinearLayout row = null;
        for (int i = 0; i < filtered.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.setMargins(0, 0, 0, gap);
                row.setLayoutParams(rlp);
                resourcesContainer.addView(row);
            }

            DownloadItem ep = filtered.get(i);
            boolean isPlayingThis = ep.id.equals(currentItemId);
            String code = String.format(Locale.US, "S%02d E%02d", ep.season > 0 ? ep.season : 1, ep.episode);
            long bytes = ep.totalBytes > 0 ? ep.totalBytes : ep.downloadedBytes;
            String sub = DownloadItem.STATUS_COMPLETED.equals(ep.status) ? formatSize(bytes) : (ep.progress + "%");

            View card = buildEpisodeCardView(code, sub, isPlayingThis, v -> switchToEpisode(ep));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 3 != 2) clp.setMargins(0, 0, gap, 0);
            card.setLayoutParams(clp);
            row.addView(card);
        }

        if (row != null && filtered.size() % 3 != 0) {
            int rem = 3 - (filtered.size() % 3);
            for (int r = 0; r < rem; r++) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                row.addView(spacer);
            }
        }
    }

    private View buildEpisodeCardView(String topText, String subText, boolean active, View.OnClickListener click) {
        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(12 * d);
        int padV = Math.round(10 * d);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(padH, padV, padH, padV);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(10 * d);
        if (active) {
            bg.setColors(new int[]{0xFF0E5E38, 0xFF0B3822});
            bg.setOrientation(GradientDrawable.Orientation.TL_BR);
            bg.setStroke(Math.round(1 * d), 0xFF1DB954);
        } else {
            bg.setColor(0xFF181A22);
            bg.setStroke(Math.round(1 * d), 0xFF252836);
        }
        box.setBackground(bg);

        TextView tvTop = new TextView(this);
        tvTop.setText(topText);
        tvTop.setTextSize(13f);
        tvTop.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTop.setTextColor(active ? 0xFF4ADE80 : 0xFFE5E7EB);

        TextView tvSub = new TextView(this);
        tvSub.setText(subText);
        tvSub.setTextSize(11f);
        tvSub.setTextColor(active ? 0xFF86EFAC : 0xFF9CA3AF);

        box.addView(tvTop);
        box.addView(tvSub);
        box.setOnClickListener(click);
        return box;
    }

    private void switchToEpisode(DownloadItem ep) {
        if (ep == null || player == null) return;
        if (!DownloadItem.STATUS_COMPLETED.equals(ep.status) || ep.filePath == null || !new File(ep.filePath).exists()) {
            Toast.makeText(this, "Episode is still downloading (" + ep.progress + "%)", Toast.LENGTH_SHORT).show();
            return;
        }
        saveCurrentPosition();
        currentItem = ep;
        currentItemId = ep.id;
        tvTitle.setText(cleanDisplayName(ep.getDisplayTitle()));
        loadMedia(ep.filePath, true);
        refreshNextEpisodeButton();
        renderMovieBoxDetailsUI();
    }

    private void openMoviePageDetails() {
        if (isOnline() && currentItem != null && currentItem.slug != null && !currentItem.slug.isEmpty()) {
            openDownloadMoreInMain();
        } else {
            showOfflineDetailsDialog();
        }
    }

    private void showOfflineDetailsDialog() {
        String title = tvMovieHeaderTitle.getText().toString();
        String meta = tvMovieMeta.getText().toString();
        String path = currentItem != null && currentItem.filePath != null ? currentItem.filePath : "N/A";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(meta + "\n\nSaved Location:\n" + path)
                .setPositiveButton("OK", null)
                .show();
    }

    private void openDownloadMoreInMain() {
        Intent i = new Intent(this, MainActivity.class);
        if (currentItem != null && currentItem.slug != null && !currentItem.slug.isEmpty()) {
            i.putExtra("open_watch_slug", currentItem.slug);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    private void loadForYouIfOnline(boolean isManualRefresh) {
        if (!isOnline()) {
            forYouSection.setVisibility(View.GONE);
            return;
        }
        if (isManualRefresh) {
            btnRefreshForYou.setText("⏳ Loading new movies...");
            btnRefreshForYou.setEnabled(false);
        }

        String rawTitle = tvMovieHeaderTitle.getText().toString();
        String[] parts = rawTitle.replaceAll("[^a-zA-Z0-9\\s]", " ").trim().split("\\s+");
        String query = parts.length > 0 ? parts[0] : "";

        netExecutor.execute(() -> {
            List<RecItem> recs = new ArrayList<>();
            try {
                if (forYouPage == 1 && !query.isEmpty()) {
                    String sUrl = API_BASE + "/search?q=" + Uri.encode(query) + "&page=1&per_page=15";
                    addUniqueRecs(recs, fetchRecList(sUrl, false));
                }
                if (recs.size() < 12) {
                    String mUrl = API_BASE + "/movies?page=" + forYouPage + "&sort=latest";
                    addUniqueRecs(recs, fetchRecList(mUrl, false));
                }
                if (recs.size() < 12) {
                    String tUrl = API_BASE + "/tv-series?page=" + forYouPage + "&sort=hottest";
                    addUniqueRecs(recs, fetchRecList(tUrl, false));
                }
                if (recs.size() < 12) {
                    addUniqueRecs(recs, fetchRecList(API_BASE + "/home", true));
                }
            } catch (Throwable ignored) {
            }

            if (isDestroyed() || isFinishing()) return;
            runOnUiThread(() -> {
                btnRefreshForYou.setText("🔄 Refresh new content");
                btnRefreshForYou.setEnabled(true);
                if (isDestroyed() || isFinishing() || recs.isEmpty()) {
                    if (!isManualRefresh) forYouSection.setVisibility(View.GONE);
                    return;
                }
                renderForYouGrid(recs.subList(0, Math.min(12, recs.size())));
            });
        });
    }

    private void addUniqueRecs(List<RecItem> target, List<RecItem> incoming) {
        for (RecItem item : incoming) {
            boolean dup = false;
            for (RecItem ex : target) {
                if (ex.slug.equals(item.slug)) { dup = true; break; }
            }
            if (!dup) target.add(item);
        }
    }

    private List<RecItem> fetchRecList(String url, boolean isHome) throws Exception {
        List<RecItem> out = new ArrayList<>();
        String curSlug = currentItem != null && currentItem.slug != null ? currentItem.slug : "";
        Request req = new Request.Builder().url(url).build();
        try (Response res = apiClient.newCall(req).execute()) {
            if (!res.isSuccessful() || res.body() == null) return out;
            JSONObject root = new JSONObject(res.body().string());
            if (isHome) {
                JSONArray secs = root.optJSONArray("sections");
                if (secs != null) {
                    for (int i = 0; i < secs.length(); i++) {
                        JSONArray items = secs.getJSONObject(i).optJSONArray("items");
                        parseItemsArray(items, curSlug, out);
                    }
                }
            } else {
                parseItemsArray(root.optJSONArray("items"), curSlug, out);
            }
        }
        return out;
    }

    private void parseItemsArray(JSONArray arr, String curSlug, List<RecItem> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String title = cleanDisplayName(o.optString("name", o.optString("title", "")));
            String slug = o.optString("slug", o.optString("detail_path", ""));
            String poster = o.optString("poster_url", o.optString("poster", ""));
            if (poster.isEmpty() && o.optJSONObject("cover") != null) {
                poster = o.optJSONObject("cover").optString("url", "");
            }
            String badge = o.optString("language", o.optString("badge", ""));
            if (!title.isEmpty() && !slug.isEmpty() && !slug.equals(curSlug) && !poster.isEmpty()) {
                out.add(new RecItem(title, poster, slug, badge));
            }
        }
    }

    private void renderForYouGrid(List<RecItem> items) {
        forYouSection.setVisibility(View.VISIBLE);
        forYouGridContainer.removeAllViews();

        float d = getResources().getDisplayMetrics().density;
        int gap = Math.round(8 * d);
        int posterH = Math.round(145 * d);

        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.setMargins(0, 0, 0, Math.round(12 * d));
                row.setLayoutParams(rlp);
                forYouGridContainer.addView(row);
            }

            RecItem it = items.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 3 != 2) clp.setMargins(0, 0, gap, 0);
            card.setLayoutParams(clp);

            FrameLayout posterWrap = new FrameLayout(this);
            posterWrap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, posterH));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(10 * d);
            bg.setColor(0xFF14161F);
            posterWrap.setBackground(bg);

            ImageView iv = new ImageView(this);
            iv.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Glide.with(this).load(it.poster).centerCrop().into(iv);
            posterWrap.addView(iv);

            if (it.badge != null && !it.badge.isEmpty()) {
                TextView tvB = new TextView(this);
                tvB.setText(it.badge.split(",")[0].trim());
                tvB.setTextSize(9.5f);
                tvB.setTextColor(0xFFFFFFFF);
                tvB.setPadding(Math.round(5 * d), Math.round(2 * d), Math.round(5 * d), Math.round(2 * d));
                GradientDrawable bBg = new GradientDrawable();
                bBg.setCornerRadius(5 * d);
                bBg.setColor(0xB3000000);
                tvB.setBackground(bBg);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
                blp.setMargins(0, Math.round(5 * d), Math.round(5 * d), 0);
                tvB.setLayoutParams(blp);
                posterWrap.addView(tvB);
            }

            TextView tvT = new TextView(this);
            tvT.setText(it.title);
            tvT.setTextSize(11.5f);
            tvT.setTextColor(0xFFE5E7EB);
            tvT.setMaxLines(1);
            tvT.setEllipsize(TextUtils.TruncateAt.END);
            tvT.setPadding(0, Math.round(5 * d), 0, 0);

            card.addView(posterWrap);
            card.addView(tvT);
            card.setOnClickListener(v -> {
                Intent intent = new Intent(PlayerActivity.this, MainActivity.class);
                intent.putExtra("open_watch_slug", it.slug);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                finish();
            });
            row.addView(card);
        }

        if (row != null && items.size() % 3 != 0) {
            int rem = 3 - (items.size() % 3);
            for (int r = 0; r < rem; r++) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                row.addView(spacer);
            }
        }
    }

    private String formatSize(long bytes) {
        if (bytes <= 0) return "0 MB";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024) return String.format(Locale.US, "%.2f GB", mb / 1024.0);
        return String.format(Locale.US, "%.1f MB", mb);
    }

    private void initPlayer(String urlOrPath, boolean isOffline) {
        if (urlOrPath == null || urlOrPath.isEmpty()) {
            Toast.makeText(this, "Invalid video source", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
        headers.put("Referer", "https://movieboxhd.net/");
        headers.put("Origin", "https://movieboxhd.net");

        if (!isOffline) {
            try {
                String cookie = CookieManager.getInstance().getCookie(urlOrPath);
                if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
            } catch (Exception ignored) {
            }
        }

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(12000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(8000, 25000, 800, 1500)
                .build();

        player = new ExoPlayer.Builder(this)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, httpFactory)))
                .build();

        playerView.setPlayer(player);
        loadMedia(urlOrPath, isOffline);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_ENDED && nextEpisodeItem != null) {
                    playNextEpisode();
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                Toast.makeText(PlayerActivity.this, "Playback error: " + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void saveCurrentPosition() {
        if (player == null || currentItemId == null || currentItemId.isEmpty()) return;
        long pos = player.getCurrentPosition();
        long dur = player.getDuration();
        if (pos > 3000 && (dur <= 0 || pos < dur - 5000)) {
            getSharedPreferences(PREF_RESUME, MODE_PRIVATE).edit().putLong(currentItemId, pos).apply();
        }
    }

    private void loadMedia(String urlOrPath, boolean isOffline) {
        Uri uri = isOffline ? Uri.fromFile(new File(urlOrPath)) : Uri.parse(urlOrPath);
        player.setMediaItem(MediaItem.fromUri(uri));
        player.prepare();
        if (currentItemId != null && !currentItemId.isEmpty()) {
            long saved = getSharedPreferences(PREF_RESUME, MODE_PRIVATE).getLong(currentItemId, 0L);
            if (saved > 3000) player.seekTo(saved);
        }
        player.setPlayWhenReady(true);
    }

    private void refreshNextEpisodeButton() {
        if (currentItemId == null || currentItemId.isEmpty()) {
            btnNextEp.setVisibility(View.GONE);
            return;
        }
        nextEpisodeItem = DownloadRepository.getInstance(this).getNextCompletedEpisode(currentItemId);
        btnNextEp.setVisibility(nextEpisodeItem != null ? View.VISIBLE : View.GONE);
    }

    private void playNextEpisode() {
        if (nextEpisodeItem == null || player == null) return;
        switchToEpisode(nextEpisodeItem);
        showOsd("Next: " + cleanDisplayName(nextEpisodeItem.getDisplayTitle()));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupGestures() {
        GestureDetector detector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (isLocked) {
                    btnUnlock.setVisibility(btnUnlock.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                    return true;
                }
                if (playerView.isControllerFullyVisible()) {
                    playerView.hideController();
                } else {
                    playerView.showController();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (isLocked || player == null) return true;
                float half = playerView.getWidth() / 2f;
                long cur = player.getCurrentPosition();
                if (e.getX() < half) {
                    player.seekTo(Math.max(0, cur - 10000));
                    showOsd("<< -10s");
                } else {
                    player.seekTo(cur + 10000);
                    showOsd("+10s >>");
                }
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (isLocked || e1 == null || e2 == null) return true;
                if (Math.abs(distanceY) <= Math.abs(distanceX)) return false;

                int height = playerView.getHeight();
                if (height <= 0) return false;
                float delta = distanceY / (height * 0.75f);

                if (e1.getX() < playerView.getWidth() / 2f) {
                    adjustBrightness(delta);
                } else {
                    adjustVolume(delta);
                }
                return true;
            }
        });

        playerView.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                volumeAccumulator = -1f;
            }
            return detector.onTouchEvent(event);
        });
    }

    private void adjustBrightness(float delta) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (currentBrightness < 0f) {
            currentBrightness = lp.screenBrightness < 0f ? 0.5f : lp.screenBrightness;
        }
        currentBrightness = Math.max(0.02f, Math.min(1.0f, currentBrightness + delta));
        lp.screenBrightness = currentBrightness;
        getWindow().setAttributes(lp);
        showOsd("Brightness: " + Math.round(currentBrightness * 100) + "%");
    }

    private void adjustVolume(float delta) {
        if (audioManager == null || maxVolume <= 0) return;
        if (volumeAccumulator < 0f) {
            volumeAccumulator = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        }
        volumeAccumulator = Math.max(0f, Math.min(maxVolume, volumeAccumulator + delta * maxVolume));
        int newVol = Math.round(volumeAccumulator);
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0);
        int pct = Math.round((newVol * 100f) / maxVolume);
        showOsd("Volume: " + pct + "%");
    }

    private void showOsd(String text) {
        tvGestureOsd.setText(text);
        tvGestureOsd.setVisibility(View.VISIBLE);
        osdHandler.removeCallbacks(hideOsdRunnable);
        osdHandler.postDelayed(hideOsdRunnable, 850);
    }

    private void setLocked(boolean lock) {
        isLocked = lock;
        if (lock) {
            playerView.hideController();
            playerView.setUseController(false);
            topBar.setVisibility(View.GONE);
            btnUnlock.setVisibility(View.VISIBLE);
            showOsd("Screen Locked");
        } else {
            playerView.setUseController(true);
            playerView.showController();
            topBar.setVisibility(View.VISIBLE);
            btnUnlock.setVisibility(View.GONE);
            showOsd("Unlocked");
        }
    }

    private void toggleOrientation() {
        int orientation = getResources().getConfiguration().orientation;
        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }
    }

    private void cycleAspect() {
        resizeIndex = (resizeIndex + 1) % resizeModes.length;
        playerView.setResizeMode(resizeModes[resizeIndex]);
        showOsd("Screen: " + resizeNames[resizeIndex]);
    }

    private void cycleSpeed() {
        if (player == null) return;
        speedIndex = (speedIndex + 1) % speeds.length;
        float speed = speeds[speedIndex];
        player.setPlaybackSpeed(speed);
        btnSpeed.setText(speed + "x");
    }

    private void hideSystemUI() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    private void showSystemUI() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), true);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.show(WindowInsetsCompat.Type.systemBars());
    }

    @Override
    protected void onPause() {
        saveCurrentPosition();
        super.onPause();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        saveCurrentPosition();
        osdHandler.removeCallbacksAndMessages(null);
        netExecutor.shutdownNow();
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private static class RecItem {
        final String title, poster, slug, badge;
        RecItem(String title, String poster, String slug, String badge) {
            this.title = title;
            this.poster = poster;
            this.slug = slug;
            this.badge = badge;
        }
    }
}
