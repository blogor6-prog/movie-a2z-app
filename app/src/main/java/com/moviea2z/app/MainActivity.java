package com.moviea2z.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class MainActivity extends AppCompatActivity implements DownloadRepository.Listener {

    private static final String DEFAULT_SITE_URL = "https://moviea2z.infinityfreeapp.com/";
    private static final String APP_PATCHES_URL = "https://ss-viral-zone-default-rtdb.firebaseio.com/ma2z_app_patches.json";
    private static final String PREF_PATCHES = "ma2z_app_patches_cache";
    private static final long AUTO_SYNC_MS = 3000L;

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
    private String currentSiteUrl = DEFAULT_SITE_URL;
    private boolean noticeShown = false;

    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private final OkHttpClient syncClient = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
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
        setContentView(R.layout.activity_main);

        showLastCrashIfAny();
        requestNotifPermissionIfNeeded();
        repo = DownloadRepository.getInstance(this);

        SharedPreferences sp = getSharedPreferences(PREF_PATCHES, MODE_PRIVATE);
        currentSiteUrl = sp.getString("site_url", DEFAULT_SITE_URL);
        if (currentSiteUrl.isEmpty()) currentSiteUrl = DEFAULT_SITE_URL;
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

        btnSeriesBack.setOnClickListener(v -> {
            currentSeriesId = null;
            currentSeriesTitle = "";
            refreshDownloadsUI();
        });

        setupSwipeRefresh();
        setupDownloadsList();
        setupWebView();
        setupNavigation();
        setupBackButton();

        repo.addListener(this);
        refreshDownloadsUI();
        webView.loadUrl(currentSiteUrl);
        fetchRemoteAppPatches(true);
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
        super.onPause();
    }

    private void setupSwipeRefresh() {
        swipeRefresh.setColorSchemeColors(0xFFE50914);
        swipeRefresh.setProgressBackgroundColorSchemeColor(0xFF181820);
        swipeRefresh.setOnChildScrollUpCallback((parent, child) -> webView.canScrollVertically(-1));
        swipeRefresh.setOnRefreshListener(() -> {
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
                        String newUrl = cfg.optString("site_url", "").trim();
                        if (!newUrl.isEmpty() && newUrl.startsWith("http")) {
                            sp.edit().putString("site_url", newUrl).apply();
                            if (!newUrl.equals(currentSiteUrl)) {
                                currentSiteUrl = newUrl;
                                runOnUiThread(() -> webView.loadUrl(currentSiteUrl));
                            }
                        }
                        runOnUiThread(() -> handleRemoteConfig(cfg));
                    }

                    runOnUiThread(this::injectCachedAppPatches);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private void handleRemoteConfig(JSONObject cfg) {
        if (noticeShown) return;
        int remoteVer = cfg.optInt("min_version_code", 0);
        String apkUrl = cfg.optString("apk_url", "").trim();
        String notice = cfg.optString("notice", "").trim();

        int localVer = 1;
        try {
            PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            localVer = pInfo.versionCode;
        } catch (Exception ignored) {
        }

        if (remoteVer > localVer && !apkUrl.isEmpty()) {
            noticeShown = true;
            new AlertDialog.Builder(this)
                    .setTitle("New App Update Available")
                    .setMessage(notice.isEmpty() ? "A new version of MOVIE A2Z is available." : notice)
                    .setPositiveButton("Update Now", (d, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)));
                        } catch (Exception ignored) {
                        }
                    })
                    .setNegativeButton("Later", null)
                    .show();
        } else if (!notice.isEmpty()) {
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

    private void injectClickTracker() {
        String tracker = "(function(){if(window.__ma2zClickTrack)return;window.__ma2zClickTrack=true;" +
                "document.addEventListener('click',function(e){" +
                "window.__ma2zLastClickEl=e.target;window.__ma2zLastClickTs=Date.now();" +
                "var el=e.target;" +
                "if(el&&el.closest&&el.closest('#detail-view'))return;" +
                "while(el&&el!==document.body){" +
                "  if(el.closest&&el.closest('[class*=\"episode\"],[id*=\"episode\"],[class*=\"ep-\"],[class*=\"hero\"],#hero')){el=el.parentElement;continue;}" +
                "  var r=el.getBoundingClientRect();" +
                "  if(r.width>50&&r.width<350&&r.height>70&&r.height<540){" +
                "    var im=el.querySelector('img');" +
                "    if(im&&!im.classList.contains('w-20')){" +
                "      var src=im.currentSrc||im.src||'';" +
                "      if(src&&src.indexOf('data:')!==0&&src.toLowerCase().indexOf('logo')===-1){" +
                "        var ct=(el.getAttribute('data-title')||im.alt||'').trim();" +
                "        if(!ct||ct.toLowerCase().indexOf('loading')!==-1){" +
                "          var ns=el.querySelectorAll('h1,h2,h3,h4,p,.title,.name,span,div');" +
                "          for(var i=0;i<ns.length;i++){var tx=(ns[i].textContent||'').trim();var lw=tx.toLowerCase();" +
                "            if(tx.length>=2&&tx.length<70&&lw.indexOf('loading')===-1&&!/^(hd|4k|dub|sub|new|cam)$/i.test(lw)){ct=tx;break;}}" +
                "        }" +
                "        window.__ma2zCardMeta={t:(ct&&ct.toLowerCase().indexOf('loading')===-1)?ct:'',p:src,ts:Date.now()};break;" +
                "      }" +
                "    }" +
                "  }" +
                "  el=el.parentElement;" +
                "}" +
                "},true);})();";
        webView.evaluateJavascript(tracker, null);
    }

    private void injectCachedAppPatches() {
        injectClickTracker();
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
            public void onPause(DownloadItem item) {
                repo.pauseItem(item);
            }

            @Override
            public void onResume(DownloadItem item) {
                repo.resumeItem(item);
            }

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
            public void onResumeSeries(DownloadRepository.DisplayRow seriesRow) {
                repo.resumeSeries(seriesRow.seriesId);
            }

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
                || u.contains("/play") || u.contains("proxy.php") || u.contains("download=");
    }

    private String titleFromPageUrl(String pageUrl) {
        try {
            if (pageUrl == null) return "";
            String slug = Uri.parse(pageUrl).getQueryParameter("watch");
            if (slug == null || slug.trim().isEmpty()) return "";
            slug = slug.replaceAll("-[A-Za-z0-9]{8,14}$", "");
            slug = slug.replaceAll("[-_]+", " ").trim();
            String[] words = slug.split("\\s+");
            StringBuilder sb = new StringBuilder();
            for (String w : words) {
                if (!w.isEmpty()) {
                    sb.append(Character.toUpperCase(w.charAt(0)))
                      .append(w.substring(1).toLowerCase())
                      .append(" ");
                }
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private boolean isBadJavaTitle(String s) {
        if (s == null) return true;
        String low = s.trim().toLowerCase();
        return low.isEmpty() || low.contains("loading") || low.contains("movie a2z");
    }

    private void grabPageMetaAndDownload(String url) {
        final String currentPageUrl = webView.getUrl();
        String safeUrl = url.replace("\\", "\\\\").replace("'", "\\'");
        String js = "(function(){" +
                "if(typeof window.__ma2zGetMeta==='function'){try{var custom=window.__ma2zGetMeta('" + safeUrl + "');if(custom&&custom.t&&custom.t.toLowerCase().indexOf('loading')===-1)return JSON.stringify(custom);}catch(e){}}" +
                "function cleanTitle(s){return (s||'').replace(/\\s*[-|]\\s*MOVIE\\s*A2Z.*/i,'').replace(/\\s+/g,' ').trim();}" +
                "function bad(s){if(!s)return true;var l=s.toLowerCase().trim();return !l||l.indexOf('loading')!==-1||l.indexOf('movie a2z')!==-1;}" +
                "function titleFromSlug(sl){if(!sl)return '';return sl.replace(/-[A-Za-z0-9]{8,14}$/,'').replace(/[-_]+/g,' ').replace(/\\b\\w/g,function(c){return c.toUpperCase();}).trim();}" +
                "var dv=document.getElementById('detail-view');" +
                "var cm=window.__ma2zCardMeta;" +
                "var slug='';try{slug=new URLSearchParams(location.search).get('watch')||'';}catch(e){}" +
                "var t='';" +
                "if(dv){var h1=dv.querySelector('h1');var ht=h1?cleanTitle(h1.textContent||''):'';if(!bad(ht))t=ht;}" +
                "if(bad(t)&&cm&&!bad(cm.t))t=cleanTitle(cm.t);" +
                "if(bad(t)&&slug)t=titleFromSlug(slug);" +
                "if(bad(t))t='';" +
                "var p=(cm&&cm.p)?cm.p:'';" +
                "if(!p&&dv){var cov=dv.querySelector('img.object-cover,img.w-full');if(cov&&!cov.classList.contains('w-20'))p=cov.currentSrc||cov.src||'';}" +
                "var clk=window.__ma2zLastClickEl;" +
                "var clkTxt=(clk&&clk.closest)?(function(){var c=clk.closest('[data-episode],[data-ep],.ep-card,.episode-card,.ep-item');return c?(c.textContent||''):'';})():'';" +
                "var sc=dv||document;" +
                "var dropEl=sc.querySelector('select,.season-select,[class*=\"season\"]');" +
                "var dropTxt=dropEl?(dropEl.value||dropEl.textContent||''):'';" +
                "var epEl=sc.querySelector('.ep-btn.active,.episode-btn.active,[data-episode].active,.active[data-ep]');" +
                "var epTxt=clkTxt||(epEl?(epEl.textContent||''):'');" +
                "var season=1,episode=0;" +
                "var ms=(epTxt+' '+dropTxt).match(/(?:S|Season)\\s*0*(\\d+)/i)||t.match(/\\bS0*(\\d+)\\b/i);" +
                "var me=epTxt.match(/(?:E|Ep|Episode)\\s*0*(\\d+)/i);" +
                "if(ms)season=parseInt(ms[1],10)||1;" +
                "if(me)episode=parseInt(me[1],10)||0;" +
                "var baseTitle=t.replace(/\\s+S0*\\d+\\b/i,'').trim()||t;" +
                "var seriesId=episode>0?baseTitle.toLowerCase().replace(/[^a-z0-9]/g,''):'';" +
                "return JSON.stringify({t:t,p:p,sid:seriesId,st:baseTitle,s:season,e:episode});" +
                "})();";

        webView.evaluateJavascript(js, value -> {
            String title = "";
            String poster = "";
            String seriesId = "";
            String seriesTitle = "";
            int season = 1;
            int episode = 0;

            try {
                if (value != null && value.startsWith("\"")) {
                    String unescaped = new JSONObject("{\"v\":" + value + "}").getString("v");
                    JSONObject info = new JSONObject(unescaped);
                    title = info.optString("t", "");
                    poster = info.optString("p", "");
                    seriesId = info.optString("sid", "");
                    seriesTitle = info.optString("st", "");
                    season = info.optInt("s", 1);
                    episode = info.optInt("e", 0);
                }
            } catch (Exception ignored) {
            }

            if (isBadJavaTitle(title)) {
                String fromUrl = titleFromPageUrl(currentPageUrl);
                if (!fromUrl.isEmpty()) {
                    title = fromUrl;
                } else {
                    String wt = webView.getTitle();
                    title = isBadJavaTitle(wt) ? "MOVIE A2Z Video" : wt;
                }
            }
            if (isBadJavaTitle(seriesTitle)) seriesTitle = title;

            if (episode > 0 && !seriesId.isEmpty()) {
                repo.enqueueEpisode(url, "Episode " + episode, poster, "", seriesId, seriesTitle, season, episode);
                Toast.makeText(this, "Queued: " + seriesTitle + " S" + season + "E" + episode, Toast.LENGTH_SHORT).show();
            } else {
                repo.enqueueSingle(url, title, poster, "");
                Toast.makeText(this, "Downloading: " + title, Toast.LENGTH_SHORT).show();
            }
        });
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
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.contains("moviea2z.infinityfreeapp.com") || url.contains("cpapi.devzar.dpdns.org")) {
                    if (isDirectDownloadUrl(url) && !url.contains("watch=")) {
                        grabPageMetaAndDownload(url);
                        return true;
                    }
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
                    if (currentSeriesId != null) {
                        currentSeriesId = null;
                        currentSeriesTitle = "";
                        refreshDownloadsUI();
                    } else {
                        bottomNav.setSelectedItemId(R.id.nav_home);
                    }
                } else if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    finish();
                }
            }
        });
    }

    private void renderSeasonTabs(List<DownloadItem> allEpisodes) {
        Set<Integer> seasonSet = new LinkedHashSet<>();
        for (DownloadItem ep : allEpisodes) {
            seasonSet.add(ep.season > 0 ? ep.season : 1);
        }
        List<Integer> seasons = new ArrayList<>(seasonSet);
        Collections.sort(seasons);

        if (seasons.isEmpty()) {
            seasonTabsScroll.setVisibility(View.GONE);
            return;
        }
        if (!seasons.contains(selectedSeason)) {
            selectedSeason = seasons.get(0);
        }

        seasonTabsScroll.setVisibility(View.VISIBLE);
        seasonTabsContainer.removeAllViews();

        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(14 * density);
        int padV = Math.round(7 * density);
        int marginR = Math.round(8 * density);

        for (int s : seasons) {
            TextView pill = new TextView(this);
            pill.setText("Season " + s);
            pill.setTextSize(13f);
            pill.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, marginR, 0);
            pill.setLayoutParams(lp);

            boolean active = (s == selectedSeason);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(20 * density);
            bg.setColor(active ? 0xFFE50914 : 0xFF1F1F2B);
            pill.setBackground(bg);
            pill.setTextColor(active ? 0xFFFFFFFF : 0xFFAAAAAA);

            pill.setOnClickListener(v -> {
                selectedSeason = s;
                refreshDownloadsUI();
            });
            seasonTabsContainer.addView(pill);
        }
    }

    private void refreshDownloadsUI() {
        if (currentSeriesId != null) {
            List<DownloadItem> allEps = repo.getEpisodesForSeries(currentSeriesId);
            if (allEps.isEmpty()) {
                currentSeriesId = null;
                currentSeriesTitle = "";
            } else {
                btnSeriesBack.setVisibility(View.VISIBLE);
                tvDownloadsHeader.setText(currentSeriesTitle);
                renderSeasonTabs(allEps);

                List<DownloadItem> seasonEps = new ArrayList<>();
                for (DownloadItem ep : allEps) {
                    int s = ep.season > 0 ? ep.season : 1;
                    if (s == selectedSeason) seasonEps.add(ep);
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
    public void onDownloadsUpdated() {
        refreshDownloadsUI();
    }

    @Override
    protected void onDestroy() {
        syncHandler.removeCallbacksAndMessages(null);
        netExecutor.shutdownNow();
        repo.removeListener(this);
        super.onDestroy();
    }

    public class WebAppBridge {
        @JavascriptInterface
        public boolean isApp() {
            return true;
        }

        @JavascriptInterface
        public String getAppVersion() {
            return "2.8";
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
        public void openDownloads() {
            runOnUiThread(() -> bottomNav.setSelectedItemId(R.id.nav_downloads));
        }

        @JavascriptInterface
        public void refreshAppPatches() {
            fetchRemoteAppPatches(true);
        }
    }
}
