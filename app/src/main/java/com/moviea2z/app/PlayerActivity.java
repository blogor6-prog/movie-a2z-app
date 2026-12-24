package com.moviea2z.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class PlayerActivity extends AppCompatActivity {

    public static final String EXTRA_URL = "extra_url";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_IS_OFFLINE = "extra_is_offline";
    public static final String EXTRA_ITEM_ID = "extra_item_id";

    private ExoPlayer player;
    private PlayerView playerView;
    private View topBar;
    private TextView tvTitle, btnSpeed, tvGestureOsd;
    private ImageButton btnNextEp, btnUnlock;

    private AudioManager audioManager;
    private int maxVolume;
    private float currentBrightness = -1f;
    private float volumeAccumulator = -1f;
    private boolean isLocked = false;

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
    private DownloadItem nextEpisodeItem = null;
    private final Handler osdHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideOsdRunnable = () -> {
        if (tvGestureOsd != null) tvGestureOsd.setVisibility(View.GONE);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);
        hideSystemUI();

        playerView = findViewById(R.id.playerView);
        topBar = findViewById(R.id.topBar);
        tvTitle = findViewById(R.id.tvVideoTitle);
        btnSpeed = findViewById(R.id.btnSpeed);
        tvGestureOsd = findViewById(R.id.tvGestureOsd);
        btnNextEp = findViewById(R.id.btnNextEp);
        btnUnlock = findViewById(R.id.btnUnlock);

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
        boolean isOffline = getIntent().getBooleanExtra(EXTRA_IS_OFFLINE, false);
        String itemId = getIntent().getStringExtra(EXTRA_ITEM_ID);
        if (itemId != null) currentItemId = itemId;

        if (title != null && !title.isEmpty()) tvTitle.setText(title);

        btnBack.setOnClickListener(v -> finish());
        btnSpeed.setOnClickListener(v -> cycleSpeed());
        btnAspect.setOnClickListener(v -> cycleAspect());
        btnRotate.setOnClickListener(v -> toggleOrientation());
        btnLock.setOnClickListener(v -> setLocked(true));
        btnUnlock.setOnClickListener(v -> setLocked(false));
        btnNextEp.setOnClickListener(v -> playNextEpisode());

        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            if (!isLocked) topBar.setVisibility(visibility);
        });

        setupGestures();
        initPlayer(urlOrPath, isOffline);
        refreshNextEpisodeButton();
    }

    private void initPlayer(String urlOrPath, boolean isOffline) {
        if (urlOrPath == null || urlOrPath.isEmpty()) {
            Toast.makeText(this, "Invalid video source", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36");
        headers.put("Referer", "https://moviea2z.infinityfreeapp.com/");

        if (!isOffline) {
            try {
                String cookie = CookieManager.getInstance().getCookie(urlOrPath);
                if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
            } catch (Exception ignored) {
            }
        }

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this, httpFactory)))
                .build();

        playerView.setPlayer(player);
        loadMedia(urlOrPath, isOffline);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                Toast.makeText(PlayerActivity.this, "Playback error: " + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void loadMedia(String urlOrPath, boolean isOffline) {
        Uri uri = isOffline ? Uri.fromFile(new File(urlOrPath)) : Uri.parse(urlOrPath);
        player.setMediaItem(MediaItem.fromUri(uri));
        player.prepare();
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
        currentItemId = nextEpisodeItem.id;
        tvTitle.setText(nextEpisodeItem.getDisplayTitle());
        loadMedia(nextEpisodeItem.filePath, true);
        showOsd("Next: " + nextEpisodeItem.getDisplayTitle());
        refreshNextEpisodeButton();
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
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        osdHandler.postDelayed(() -> setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR), 1500);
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

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        osdHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }
}
