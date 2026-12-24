package com.moviea2z.app;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;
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
import androidx.media3.ui.PlayerView;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class PlayerActivity extends AppCompatActivity {

    public static final String EXTRA_URL = "extra_url";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_IS_OFFLINE = "extra_is_offline";

    private ExoPlayer player;
    private PlayerView playerView;
    private View topBar;
    private TextView btnSpeed;

    private final float[] speeds = {1.0f, 1.25f, 1.5f, 2.0f, 0.75f};
    private int speedIndex = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);
        hideSystemUI();

        playerView = findViewById(R.id.playerView);
        topBar = findViewById(R.id.topBar);
        ImageButton btnBack = findViewById(R.id.btnBack);
        TextView tvTitle = findViewById(R.id.tvVideoTitle);
        btnSpeed = findViewById(R.id.btnSpeed);

        String urlOrPath = getIntent().getStringExtra(EXTRA_URL);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        boolean isOffline = getIntent().getBooleanExtra(EXTRA_IS_OFFLINE, false);

        if (title != null && !title.isEmpty()) {
            tvTitle.setText(title);
        }

        btnBack.setOnClickListener(v -> finish());
        btnSpeed.setOnClickListener(v -> cycleSpeed());

        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility ->
                topBar.setVisibility(visibility));

        initPlayer(urlOrPath, isOffline);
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
                if (cookie != null && !cookie.isEmpty()) {
                    headers.put("Cookie", cookie);
                }
            } catch (Exception ignored) {
            }
        }

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers);

        DefaultDataSource.Factory dataSourceFactory = new DefaultDataSource.Factory(this, httpFactory);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSourceFactory))
                .build();

        playerView.setPlayer(player);

        Uri uri = isOffline ? Uri.fromFile(new File(urlOrPath)) : Uri.parse(urlOrPath);
        player.setMediaItem(MediaItem.fromUri(uri));
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                Toast.makeText(PlayerActivity.this, "Playback error: " + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });

        player.prepare();
        player.setPlayWhenReady(true);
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
        if (player != null) {
            player.pause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }
}
