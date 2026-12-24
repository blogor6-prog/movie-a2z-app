package com.moviea2z.app;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.List;

public class MainActivity extends AppCompatActivity implements DownloadRepository.Listener {

    private static final String SITE_URL = "https://moviea2z.infinityfreeapp.com/";

    private WebView webView;
    private ProgressBar webProgressBar;
    private View webContainer;
    private View downloadsContainer;
    private TextView tvEmptyDownloads;
    private TextView tvStorageInfo;
    private BottomNavigationView bottomNav;

    private DownloadRepository repo;
    private DownloadsAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        repo = DownloadRepository.getInstance(this);

        webContainer = findViewById(R.id.webContainer);
        downloadsContainer = findViewById(R.id.downloadsContainer);
        webView = findViewById(R.id.webView);
        webProgressBar = findViewById(R.id.webProgressBar);
        tvEmptyDownloads = findViewById(R.id.tvEmptyDownloads);
        tvStorageInfo = findViewById(R.id.tvStorageInfo);
        bottomNav = findViewById(R.id.bottomNav);

        setupDownloadsList();
        setupWebView();
        setupNavigation();
        setupBackButton();

        repo.addListener(this);
        refreshDownloadsUI();
        webView.loadUrl(SITE_URL);
    }

    private void setupDownloadsList() {
        RecyclerView rvDownloads = findViewById(R.id.rvDownloads);
        rvDownloads.setLayoutManager(new LinearLayoutManager(this));
        adapter = new DownloadsAdapter(new DownloadsAdapter.ActionCallback() {
            @Override
            public void onPlay(DownloadItem item) {
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_URL, item.filePath);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, item.title);
                intent.putExtra(PlayerActivity.EXTRA_IS_OFFLINE, true);
                startActivity(intent);
            }

            @Override
            public void onDelete(DownloadItem item) {
                repo.deleteItem(item);
                Toast.makeText(MainActivity.this, "Deleted", Toast.LENGTH_SHORT).show();
            }
        });
        rvDownloads.setAdapter(adapter);
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void setupWebView() {
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setUserAgentString("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36");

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
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                webProgressBar.setVisibility(View.VISIBLE);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.contains("moviea2z.infinityfreeapp.com") || url.contains("cpapi.devzar.dpdns.org")) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                }
                return true;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            String title = webView.getTitle();
            repo.startDownload(url, title, "", "");
            Toast.makeText(this, "Downloading to Offline Downloads tab...", Toast.LENGTH_SHORT).show();
        });
    }

    private void setupNavigation() {
        bottomNav.setOnItemSelectedListener(item -> {
            if (item.getItemId() == R.id.nav_home) {
                webContainer.setVisibility(View.VISIBLE);
                downloadsContainer.setVisibility(View.GONE);
                return true;
            } else if (item.getItemId() == R.id.nav_downloads) {
                webContainer.setVisibility(View.GONE);
                downloadsContainer.setVisibility(View.VISIBLE);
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
                if (downloadsContainer.getVisibility() == View.VISIBLE) {
                    bottomNav.setSelectedItemId(R.id.nav_home);
                } else if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    finish();
                }
            }
        });
    }

    private void refreshDownloadsUI() {
        List<DownloadItem> list = repo.getItems();
        adapter.submitList(list);
        tvStorageInfo.setText(list.size() + " files");
        tvEmptyDownloads.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onDownloadsUpdated() {
        refreshDownloadsUI();
    }

    @Override
    protected void onDestroy() {
        repo.removeListener(this);
        super.onDestroy();
    }

    public class WebAppBridge {
        @JavascriptInterface
        public boolean isApp() {
            return true;
        }

        @JavascriptInterface
        public void playVideo(String url, String title, String posterUrl, String slug) {
            runOnUiThread(() -> {
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_URL, url);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, title);
                intent.putExtra(PlayerActivity.EXTRA_IS_OFFLINE, false);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public void downloadVideo(String url, String title, String posterUrl, String slug) {
            runOnUiThread(() -> {
                repo.startDownload(url, title, posterUrl, slug);
                Toast.makeText(MainActivity.this, "Added to Downloads: " + title, Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void openDownloads() {
            runOnUiThread(() -> bottomNav.setSelectedItemId(R.id.nav_downloads));
        }
    }
}
