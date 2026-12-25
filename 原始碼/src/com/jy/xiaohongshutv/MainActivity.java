package com.jy.xiaohongshutv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final String HOME_URL = "https://www.rednote.com/zh";
    private static final String LOGIN_URL = "https://www.rednote.com/zh/login";
    private static final String SITE_SEARCH_PREFIX = "https://www.rednote.com/zh/search_result?keyword=";
    private static final String SITE_SEARCH_SUFFIX = "&source=web_explore_feed";
    private static final String SEARCH_PREFIX = "https://html.duckduckgo.com/html/?q=(site%3Arednote.com+OR+site%3Axiaohongshu.com)+";
    private static final String SEARCH_SUFFIX = "&kl=tw-zh";
    private static final int[] TEXT_ZOOMS = {100, 112, 125, 140};
    private static final long ROOT_BACK_INTERVAL_MS = 2200L;
    private static final long OK_LONG_PRESS_MS = 550L;
    private static final long DPAD_REPEAT_INTERVAL_MS = 95L;
    private static final String JS_BACK = "(function(){try{return !!(window.__tvBack&&window.__tvBack());}catch(e){return false;}})()";
    private static final String TAG = "XhsTv";

    private WebView webView;
    private Bundle pendingWebState;
    private boolean startupReady = false;
    private boolean startupFailed = false;
    private boolean activityResumed = false;
    private String startupStage = "建立啟動畫面";
    private final Runnable initializeBrowser = new Runnable() {
        @Override
        public void run() {
            if (!activityResumed || startupReady || startupFailed || isFinishing()) {
                return;
            }
            try {
                initializeBrowserContent();
            } catch (RuntimeException | LinkageError failure) {
                showStartupFailure(failure);
            }
        }
    };
    private ProgressBar progressBar;
    private TextView hintView;
    private TextView connectionStatusView;
    private ScrollView menuOverlay;
    private LinearLayout menuContent;
    private Button firstMenuButton;
    private Button fontButton;
    private Button layoutButton;
    private Button soundButton;
    private Button autoNextButton;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private ValueCallback<Uri[]> filePathCallback;
    private int textZoom = 112;
    private boolean tvFullMode = true;
    private boolean soundEnabled = true;
    private boolean autoNextEnabled = true;
    private long lastDpadRepeatAt = 0L;
    private int detectedWebViewMajor = -1;
    private String tvScriptCache;
    private String tvCssCache;
    private boolean injectingScript = false;
    private boolean backPending = false;
    private int backSeq = 0;
    private long lastRootBackAt = 0L;
    private AlertDialog loadErrorDialog;
    private String lastSslError;
    private boolean sslNoticeShown;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideConnectionStatus = new Runnable() {
        @Override
        public void run() {
            if (connectionStatusView != null) {
                connectionStatusView.setVisibility(View.GONE);
            }
        }
    };
    private AlertDialog rendererErrorDialog;
    private boolean clearHistoryOnNextFinish = false;
    private volatile boolean webEditing = false;
    private boolean okPressed = false;
    private boolean okLongPressHandled = false;
    private int okKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private final Runnable openMenuOnLongOk = new Runnable() {
        @Override
        public void run() {
            if (!okPressed || webView == null || webEditing || menuVisible() || isFinishing()) {
                return;
            }
            okLongPressHandled = true;
            if (customView != null) {
                exitCustomView();
            }
            showMenu();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // 先顯示純原生畫面；WebView provider 無法載入時仍有地方顯示原因。
        // 不改寫 Resources 的全域 density，避免干擾不同系統的 WebView 資源載入。
        FrameLayout startupRoot = new FrameLayout(this);
        startupRoot.setBackgroundColor(0xFF101010);
        TextView starting = new TextView(this);
        starting.setText("小紅書 TV\n正在啟動網頁引擎…");
        starting.setTextColor(0xFFFFFFFF);
        starting.setTextSize(24.0f);
        starting.setGravity(Gravity.CENTER);
        startupRoot.addView(starting, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(startupRoot);
        // 網站入口更換後首次開啟，忽略系統保留的舊站頁面；保留 Cookie 與個人設定。
        boolean sameHomeEntry = HOME_URL.equals(getSharedPreferences("tv", MODE_PRIVATE)
                .getString("lastHomeUrl", ""));
        pendingWebState = sameHomeEntry ? savedInstanceState : null;
        clearHistoryOnNextFinish = !sameHomeEntry;
        hideSystemUi();
    }

    private void initializeBrowserContent() {
        startupStage = "建立 WebView";

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        webView = new WebView(this);
        webView.setBackgroundColor(0xFF0F0F0F);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        progressParams.gravity = Gravity.TOP;
        root.addView(progressBar, progressParams);

        hintView = new TextView(this);
        hintView.setText("方向鍵移動 • OK 開啟 • 筆記內按 下／上 換篇、按 右 開評論 • 右上角或長按 OK 開登入／選單");
        hintView.setTextColor(0xFFFFFFFF);
        hintView.setTextSize(15.0f);
        hintView.setGravity(Gravity.CENTER);
        hintView.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable hintBg = new GradientDrawable();
        hintBg.setColor(0xCC101010);
        hintBg.setCornerRadius(dp(24));
        hintView.setBackground(hintBg);
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        hintParams.bottomMargin = dp(28);
        root.addView(hintView, hintParams);

        connectionStatusView = new TextView(this);
        connectionStatusView.setTextColor(0xFFFFFFFF);
        connectionStatusView.setTextSize(14.0f);
        connectionStatusView.setGravity(Gravity.CENTER);
        connectionStatusView.setPadding(dp(12), dp(6), dp(12), dp(6));
        connectionStatusView.setBackgroundColor(0xEE8C2335);
        connectionStatusView.setVisibility(View.GONE);
        FrameLayout.LayoutParams connectionParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        connectionParams.gravity = Gravity.TOP;
        connectionParams.topMargin = dp(8);
        connectionParams.leftMargin = dp(18);
        connectionParams.rightMargin = dp(18);
        root.addView(connectionStatusView, connectionParams);

        startupStage = "建立遙控器選單";
        menuOverlay = buildMenu();
        menuOverlay.setVisibility(View.GONE);
        root.addView(menuOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        startupStage = "設定 WebView";
        setupWebView();
        // 初始化延後到 Activity.onResume 之後，必須在這裡恢復程序共用的 timers。
        webView.resumeTimers();
        webView.onResume();

        startupStage = "載入首頁";
        String startUrl = resolveStartUrl(getIntent());
        if (pendingWebState != null) {
            webView.restoreState(pendingWebState);
            if (webView.getUrl() == null) {
                webView.loadUrl(startUrl);
            }
        } else {
            webView.loadUrl(startUrl);
        }
        pendingWebState = null;
        getSharedPreferences("tv", MODE_PRIVATE).edit().putString("lastHomeUrl", HOME_URL).apply();
        setContentView(root);
        webView.requestFocus();
        maybeShowHint();
        warnIfWebViewTooOld();
        startupReady = true;
    }

    private void showStartupFailure(Throwable failure) {
        startupReady = false;
        startupFailed = true;
        pendingWebState = null;
        backPending = false;
        ++backSeq;
        webEditing = false;
        cancelOkPress();
        getWindow().getDecorView().removeCallbacks(initializeBrowser);
        Log.e(TAG, "Startup failed at " + startupStage, failure);

        if (customView != null) {
            ViewParent parent = customView.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(customView);
            }
            customView = null;
            customViewCallback = null;
        }
        if (loadErrorDialog != null) {
            loadErrorDialog.dismiss();
            loadErrorDialog = null;
        }
        if (rendererErrorDialog != null) {
            rendererErrorDialog.dismiss();
            rendererErrorDialog = null;
        }

        // 不再查詢 CookieManager / WebView 版本：它們也會嘗試載入同一個 provider。
        WebView failedView = webView;
        webView = null;
        disposeWebView(failedView);

        ScrollView screen = new ScrollView(this);
        screen.setBackgroundColor(0xFF101010);
        screen.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(32), dp(24), dp(32), dp(24));
        screen.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("小紅書 TV：啟動失敗");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(26.0f);
        content.addView(title);

        TextView details = new TextView(this);
        details.setText("版本：" + appVersionName() + "\n"
                + "裝置：" + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android：" + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）\n\n"
                + StartupFailure.describe(startupStage, failure) + "\n\n"
                + "請拍下這個畫面回報。若錯誤提到 WebView，請在電視系統設定／商店檢查網頁引擎是否可用，再重新開啟 App。");
        details.setTextColor(0xFFDDDDDD);
        details.setTextSize(16.0f);
        details.setPadding(0, dp(14), 0, dp(18));
        content.addView(details);

        Button settings = actionButton("開啟電視設定", new Runnable() {
            @Override
            public void run() {
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (RuntimeException unavailable) {
                    Toast.makeText(MainActivity.this, "請從電視首頁開啟設定", Toast.LENGTH_LONG).show();
                }
            }
        });
        content.addView(settings);
        Button exit = actionButton("離開", new Runnable() {
            @Override
            public void run() {
                finish();
            }
        });
        content.addView(exit);
        setContentView(screen);
        settings.requestFocus();
    }

    private void disposeWebView(WebView view) {
        if (view == null) {
            return;
        }
        try {
            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(view);
            }
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Unable to detach WebView", failure);
        }
        try {
            view.destroy();
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Unable to destroy WebView", failure);
        }
    }

    private String appVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception unavailable) {
            return "未知";
        }
    }

    private String resolveStartUrl(Intent intent) {
        String url = webUrlFromIntent(intent);
        return url != null ? url : HOME_URL;
    }

    /** 從 Intent 取出 http(s) 網址；http 一律升級為 https（App 禁止明文連線）。 */
    private String webUrlFromIntent(Intent intent) {
        Uri data = intent != null ? intent.getData() : null;
        if (data == null) {
            return null;
        }
        if (isAppDownload(data)) {
            return null;
        }
        String scheme = data.getScheme();
        if ("https".equalsIgnoreCase(scheme)) {
            return SiteUrls.preferRednote(data.toString());
        }
        if ("http".equalsIgnoreCase(scheme)) {
            return SiteUrls.preferRednote(toHttps(data));
        }
        return null;
    }

    private static String toHttps(Uri uri) {
        return uri.buildUpon().scheme("https").build().toString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void hideSystemUi() {
        try {
            applySystemUi();
        } catch (RuntimeException | LinkageError failure) {
            // 全螢幕是可選顯示效果，不應讓不同廠牌的實作差異阻止啟動。
            Log.w(TAG, "Unable to hide system bars", failure);
        }
    }

    @SuppressWarnings("deprecation")
    private void applySystemUi() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
            return;
        }
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LOW_PROFILE
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    private void maybeShowHint() {
        SharedPreferences prefs = getSharedPreferences("tv", MODE_PRIVATE);
        int shown = prefs.getInt("hintShown", 0);
        if (shown < 3) {
            prefs.edit().putInt("hintShown", shown + 1).apply();
            hintView.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (hintView != null) {
                        hintView.setVisibility(View.GONE);
                    }
                }
            }, 7000L);
        } else {
            hintView.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        cancelOkPress();
        setIntent(intent);
        if (!startupReady) {
            return;
        }
        if (customView != null) {
            exitCustomView();
        }
        if (menuVisible()) {
            hideMenu();
        }
        String url = webUrlFromIntent(intent);
        if (url != null && webView != null) {
            lastRootBackAt = 0L;
            webView.loadUrl(url);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (startupReady && webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        getWindow().getDecorView().removeCallbacks(initializeBrowser);
        cancelOkPress();
        if (startupReady && webView != null) {
            try {
                // 離開前暫停媒體；回到 App 時不主動播放，避免背景聲音或突然續播。
                evalJs("(function(){var m=document.querySelectorAll('video,audio');for(var i=0;i<m.length;i++){try{m[i].pause();}catch(e){}}})()");
                webView.onPause();
                webView.pauseTimers();
                CookieManager.getInstance().flush();
            } catch (RuntimeException | LinkageError failure) {
                Log.w(TAG, "Unable to pause WebView", failure);
            }
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (startupReady && webView != null) {
            try {
                webView.resumeTimers();
                webView.onResume();
            } catch (RuntimeException | LinkageError failure) {
                startupStage = "恢復 WebView";
                showStartupFailure(failure);
            }
        } else if (!startupFailed) {
            getWindow().getDecorView().removeCallbacks(initializeBrowser);
            getWindow().getDecorView().postDelayed(initializeBrowser, 250L);
        }
        hideSystemUi();
    }

    @Override
    protected void onDestroy() {
        getWindow().getDecorView().removeCallbacks(initializeBrowser);
        uiHandler.removeCallbacksAndMessages(null);
        cancelOkPress();
        backPending = false;
        ++backSeq;
        if (loadErrorDialog != null) {
            loadErrorDialog.dismiss();
            loadErrorDialog = null;
        }
        if (rendererErrorDialog != null) {
            rendererErrorDialog.dismiss();
            rendererErrorDialog = null;
        }
        if (customView != null) {
            ViewParent parent = customView.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(customView);
            }
            customView = null;
            customViewCallback = null;
        }
        if (webView != null) {
            try {
                webView.stopLoading();
            } catch (RuntimeException | LinkageError ignored) {
            }
            try {
                webView.removeJavascriptInterface("__tvNative");
            } catch (RuntimeException | LinkageError ignored) {
            }
            disposeWebView(webView);
            webView = null;
        }
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= 60 && startupReady && webView != null) {
            webView.freeMemory();
        }
    }

    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        textZoom = getSharedPreferences("tv", MODE_PRIVATE).getInt("textZoom", 112);
        if (!isSupportedZoom(textZoom)) {
            textZoom = 112;
        }
        settings.setTextZoom(textZoom);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        if (Build.VERSION.SDK_INT >= 26) {
            settings.setSafeBrowsingEnabled(true);
        }

        detectedWebViewMajor = detectWebViewMajor(settings);
        SharedPreferences prefs = getSharedPreferences("tv", MODE_PRIVATE);
        soundEnabled = prefs.getBoolean("soundEnabled", true);
        autoNextEnabled = prefs.getBoolean("autoNextEnabled", true);
        // 首次更新至 v1.3.0「TV 全版」時，強制切回桌面版 UA 與滿版無側欄模式，並忽略舊手機頁狀態。
        if (!prefs.getBoolean("tvFullEditionV130", false)) {
            tvFullMode = true;
            pendingWebState = null;
            clearHistoryOnNextFinish = true;
            prefs.edit().putBoolean("tvFullMode", true).putBoolean("tvFullEditionV130", true).apply();
        } else {
            tvFullMode = prefs.getBoolean("tvFullMode", true);
        }
        refreshMenuLabels();
        applyUserAgent(settings);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);
        webView.addJavascriptInterface(new TvBridge(), "__tvNative");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null) {
                    return true;
                }
                return handleUrl(request.getUrl(), request.isForMainFrame());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url != null ? Uri.parse(url) : null, true);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (view != webView) return;
                // 最新診斷保留到選單，新的導覽可再次顯示提示。
                sslNoticeShown = false;
                injectingScript = false;
                uiHandler.removeCallbacks(hideConnectionStatus);
                connectionStatusView.setVisibility(View.GONE);
                webEditing = false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (view != webView) return;
                if (clearHistoryOnNextFinish) {
                    clearHistoryOnNextFinish = false;
                    view.clearHistory();
                }
                injectTvScript(true);
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (view != webView) return;
                if (Build.VERSION.SDK_INT >= 23 && request != null && request.isForMainFrame()) {
                    showMainLoadError(error == null ? 0 : error.getErrorCode(),
                            error == null ? null : error.getDescription());
                }
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (view != webView) return;
                if (Build.VERSION.SDK_INT < 23) {
                    showMainLoadError(errorCode, description);
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                if (view != webView || isFinishing()) return;
                lastSslError = describeSslError(error);
                String host = error == null ? "未知主機" : hostLabel(error.getUrl());
                String code = error == null ? "" : "（錯誤 " + error.getPrimaryError() + "）";
                connectionStatusView.setText("已停止憑證驗證失敗的連線 · " + host + code
                        + " · 長按 OK → 連線狀態");
                connectionStatusView.setVisibility(View.VISIBLE);
                // 橫幅只提示一段時間，詳細內容仍保留在選單「連線狀態」。
                uiHandler.removeCallbacks(hideConnectionStatus);
                uiHandler.postDelayed(hideConnectionStatus, 12000);
                if (!sslNoticeShown) {
                    sslNoticeShown = true;
                    Toast.makeText(MainActivity.this, "有連線已停止，可從選單查看憑證錯誤", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (view != webView) return true;
                return handleRendererStopped(view);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (view != webView) return;
                progressBar.setProgress(newProgress);
                progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                if (newProgress >= 80) {
                    injectTvScript(false);
                }
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView == null) {
                    webEditing = false;
                    customView = view;
                    customViewCallback = callback;
                    ViewGroup content = (ViewGroup) findViewById(android.R.id.content);
                    content.addView(customView, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    webView.setVisibility(View.GONE);
                    hideSystemUi();
                    return;
                }
                callback.onCustomViewHidden();
            }

            @Override
            public void onHideCustomView() {
                exitCustomView();
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                Intent intent;
                try {
                    intent = params != null ? params.createIntent() : null;
                } catch (Exception e) {
                    intent = null;
                }
                if (intent == null) {
                    intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                }
                try {
                    startActivityForResult(Intent.createChooser(intent, "選擇檔案"), FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });
    }

    private boolean isSupportedZoom(int zoom) {
        for (int z : TEXT_ZOOMS) {
            if (z == zoom) {
                return true;
            }
        }
        return false;
    }

    private int detectWebViewMajor(WebSettings settings) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                PackageInfo info = WebView.getCurrentWebViewPackage();
                if (info != null && info.versionName != null) {
                    int major = leadingNumber(info.versionName);
                    if (major > 0) {
                        return major;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        try {
            int major = parseChromeMajor(WebSettings.getDefaultUserAgent(this));
            if (major > 0) {
                return major;
            }
        } catch (Exception ignored) {
        }
        try {
            int major = parseChromeMajor(settings.getUserAgentString());
            if (major > 0) {
                return major;
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    private int leadingNumber(String text) {
        if (text == null) {
            return -1;
        }
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(text.substring(0, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private int parseChromeMajor(String ua) {
        if (ua == null) {
            return -1;
        }
        int idx = ua.indexOf("Chrome/");
        int skip = 7;
        if (idx < 0) {
            idx = ua.indexOf("Chromium/");
            skip = 9;
        }
        if (idx < 0) {
            return -1;
        }
        int start = idx + skip;
        int end = start;
        while (end < ua.length() && Character.isDigit(ua.charAt(end))) {
            end++;
        }
        if (end == start) {
            return -1;
        }
        try {
            return Integer.parseInt(ua.substring(start, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void applyUserAgent(WebSettings settings) {
        int major = detectedWebViewMajor > 0 ? detectedWebViewMajor : 90;
        String ua = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + major + ".0.0.0 Safari/537.36";
        settings.setUserAgentString(ua);
    }

    private String webViewVersionName() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                PackageInfo info = WebView.getCurrentWebViewPackage();
                if (info != null) {
                    return info.packageName + " " + info.versionName;
                }
            } catch (Exception ignored) {
            }
        }
        try {
            int major = parseChromeMajor(WebSettings.getDefaultUserAgent(this));
            if (major > 0) {
                return "系統 WebView（Chrome " + major + "）";
            }
        } catch (Exception ignored) {
        }
        if (detectedWebViewMajor > 0) {
            return "Chrome " + detectedWebViewMajor;
        }
        return "未知";
    }

    private void warnIfWebViewTooOld() {
        int major = detectedWebViewMajor;
        if (major <= 0 || major >= 90) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences("tv", MODE_PRIVATE);
        if (prefs.getInt("webViewWarnedFor", Integer.MIN_VALUE) == major) {
            return;
        }
        prefs.edit().putInt("webViewWarnedFor", major).apply();
        new AlertDialog.Builder(this)
                .setTitle("建議更新 WebView")
                .setMessage("這台電視的 WebView 版本偏舊（" + webViewVersionName() + "，Chrome " + major + "）。\n\n"
                        + "小紅書 TV 全版需要較新的 WebView，舊版可能白屏、卡住或影片不能播。\n\n"
                        + "請到電視的應用程式商店更新「Android System WebView」或 Chrome，更新後重新開機再回來使用。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private void exitCustomView() {
        if (customView == null) {
            return;
        }
        ViewParent parent = customView.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(customView);
        }
        customView = null;
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
            webView.requestFocus();
        }
        CustomViewCallbackHolder holder = new CustomViewCallbackHolder(customViewCallback);
        customViewCallback = null;
        if (holder.callback != null) {
            holder.callback.onCustomViewHidden();
        }
        hideSystemUi();
    }

    private static class CustomViewCallbackHolder {
        final WebChromeClient.CustomViewCallback callback;

        CustomViewCallbackHolder(WebChromeClient.CustomViewCallback callback) {
            this.callback = callback;
        }
    }

    private boolean handleUrl(Uri uri, boolean mainFrame) {
        if (uri == null) {
            return true;
        }
        String scheme = uri.getScheme();
        if (mainFrame && isAppDownload(uri)) {
            Toast.makeText(this, "這個連結會開啟 App 下載頁，已留在目前頁面", Toast.LENGTH_SHORT).show();
            return true;
        }
        if ("https".equalsIgnoreCase(scheme)) {
            String rewritten = SiteUrls.preferRednote(uri.toString());
            if (!rewritten.equals(uri.toString())) {
                // 舊主站網域被網路攔截時，改走官方的 rednote 國際站，維持 HTTPS 憑證驗證。
                if (mainFrame && webView != null) {
                    webView.loadUrl(rewritten);
                }
                return true;
            }
            return false;
        }
        if ("http".equalsIgnoreCase(scheme)) {
            // App 禁止明文連線，http 導向直接改用 https 載入，避免白屏／載入失敗
            if (mainFrame && webView != null) {
                webView.loadUrl(SiteUrls.preferRednote(toHttps(uri)));
            }
            return true;
        }
        return true;
    }

    private static boolean isAppDownload(Uri uri) {
        String host = uri.getHost();
        if (host == null) return false;
        host = host.toLowerCase(Locale.US);
        String path = uri.getPath();
        path = path == null ? "" : path.toLowerCase(Locale.US);
        if (host.equals("rednote.onelink.me") || host.equals("apps.apple.com")
                || host.equals("itunes.apple.com") || host.equals("play.google.com")) {
            return true;
        }
        boolean site = host.equals("rednote.com") || host.equals("www.rednote.com")
                || host.equals("xiaohongshu.com") || host.equals("www.xiaohongshu.com");
        return site && (path.matches("/(?:[a-z-]+/)?download(?:/.*)?") || path.endsWith(".apk"));
    }

    private void showMainLoadError(int errorCode, CharSequence description) {
        showLoadError("主頁載入失敗", "這次主頁沒有成功載入。\n錯誤碼：" + errorCode
                + (description == null ? "" : "\n原因：" + description)
                + "\n\n請檢查連線後重試；憑證失敗紀錄可由選單的「連線狀態」查看。");
    }

    private void showConnectionStatus() {
        if (lastSslError != null) {
            showLoadError("最近一次憑證失敗", lastSslError);
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("連線狀態")
                    .setMessage("本次開啟 App 尚未收到 WebView 的憑證失敗回報。")
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }

    private void showLoadError(String title, String message) {
        if (isFinishing()) {
            return;
        }
        if (loadErrorDialog != null && loadErrorDialog.isShowing()) {
            loadErrorDialog.setTitle(title);
            loadErrorDialog.setMessage(message);
            return;
        }
        loadErrorDialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("重新載入", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (webView != null) {
                            webView.reload();
                        }
                    }
                })
                .setNegativeButton("回探索首頁", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (webView != null) {
                            webView.loadUrl(HOME_URL);
                        }
                    }
                })
                .setNeutralButton("電視設定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        } catch (RuntimeException unavailable) {
                            Toast.makeText(MainActivity.this, "請從電視首頁開啟設定", Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .create();
        loadErrorDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                loadErrorDialog = null;
            }
        });
        loadErrorDialog.show();
    }

    private String describeSslError(SslError error) {
        String[] labels = {"憑證尚未生效", "憑證已過期", "憑證網址不符",
                "憑證簽發者不受信任", "憑證日期無效", "憑證無效"};
        StringBuilder message = new StringBuilder("HTTPS 憑證驗證失敗，已停止這次連線。\n");
        String pageUrl = webView == null ? null : webView.getUrl();
        message.append("記錄時頁面主機：").append(hostLabel(pageUrl)).append('\n');
        if (error != null) {
            // 只顯示主機，不把筆記網址的查詢參數或登入資料放進回報畫面。
            message.append("失敗主機：").append(hostLabel(error.getUrl())).append('\n');
            message.append("錯誤：");
            for (int code = 0; code < labels.length; code++) {
                if (error.hasError(code)) {
                    message.append(labels[code]).append("（").append(code).append("） ");
                }
            }
            message.append("\n主要錯誤碼：").append(error.getPrimaryError());
            SslCertificate certificate = error.getCertificate();
            if (certificate != null) {
                message.append("\n憑證有效期：").append(formatDate(certificate.getValidNotBeforeDate()))
                        .append(" ～ ").append(formatDate(certificate.getValidNotAfterDate()));
                String subject = displayName(certificate.getIssuedTo());
                if (!subject.isEmpty()) {
                    message.append("\n憑證主體：").append(subject);
                }
                String issuer = displayName(certificate.getIssuedBy());
                if (!issuer.isEmpty()) {
                    message.append("\n簽發者：").append(issuer);
                }
            }
        }
        message.append("\n電視時間：").append(formatDate(new Date()))
                .append("\nWebView：").append(webViewVersionName())
                .append("\n\n").append(sslErrorAdvice(error == null ? -1 : error.getPrimaryError()))
                .append("\n\n請拍下錯誤碼回報；可在電視設定檢查系統／WebView 更新。此錯誤也可能來自頁面中的資源，不能單憑它判定首頁或 IP 被封鎖。");
        return message.toString();
    }

    /** 憑證主體／簽發者名稱：優先 CN，沒有 CN 時用 O，方便辨認攔截憑證的來源。 */
    private static String displayName(SslCertificate.DName name) {
        if (name == null) {
            return "";
        }
        String cn = name.getCName();
        if (cn != null && !cn.trim().isEmpty()) {
            return cn.trim();
        }
        String org = name.getOName();
        return org == null ? "" : org.trim();
    }

    private String sslErrorAdvice(int primary) {
        if (primary == SslError.SSL_IDMISMATCH) {
            return "建議：憑證主機名稱不符，通常是網路中間層造成（路由器 HTTPS 過濾／防毒、ISP 或 DNS 被導向其他主機）。"
                    + "可先用手機熱點連線測試；若熱點正常，請把路由器 DNS 改為 8.8.8.8 或 1.1.1.1、"
                    + "關閉 HTTPS 過濾後將電視重新開機再試。";
        }
        if (primary == SslError.SSL_NOTYETVALID || primary == SslError.SSL_EXPIRED
                || primary == SslError.SSL_DATE_INVALID) {
            return "建議：電視的日期時間可能不正確。請到電視設定開啟「自動設定時間」"
                    + "（或手動校正日期），重新開機後再試。";
        }
        if (primary == SslError.SSL_UNTRUSTED) {
            return "建議：電視不信任此憑證的簽發者，通常是 WebView／系統憑證太舊。"
                    + "請到應用程式商店更新 Android System WebView 或系統版本後再試。";
        }
        return "建議：更新 WebView／系統後重試；若持續發生，請記下主機與錯誤碼回報。";
    }

    private static String hostLabel(String url) {
        String host = url == null ? null : Uri.parse(url).getHost();
        return host == null || host.isEmpty() ? "未知主機" : host;
    }

    private String formatDate(Date date) {
        return date == null ? "未知" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(date);
    }

    /** API 26+：renderer 結束後不能重用原 WebView，交由使用者決定是否重新開啟。 */
    private boolean handleRendererStopped(WebView failedView) {
        cancelOkPress();
        backPending = false;
        ++backSeq;
        webEditing = false;
        injectingScript = false;
        if (webView == failedView) {
            webView = null;
        }
        // renderer 已經停止，不再呼叫它的全螢幕／檔案選擇 callback。
        if (customView != null) {
            ViewParent parent = customView.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(customView);
            }
            customView = null;
        }
        customViewCallback = null;
        filePathCallback = null;
        ViewParent parent = failedView.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(failedView);
        }
        failedView.destroy();
        if (isFinishing() || isDestroyed()) {
            return true;
        }
        if (loadErrorDialog != null) {
            loadErrorDialog.dismiss();
        }
        progressBar.setVisibility(View.GONE);
        hintView.setVisibility(View.GONE);
        menuOverlay.setVisibility(View.GONE);
        if (rendererErrorDialog != null && rendererErrorDialog.isShowing()) {
            return true;
        }
        rendererErrorDialog = new AlertDialog.Builder(this)
                .setTitle("網頁已停止")
                .setMessage("網頁處理程序已結束，可能是電視記憶體不足或網頁發生錯誤。\n\n"
                        + "可重新開啟首頁；若反覆發生，請先關閉其他 App，或更新 Android System WebView。")
                .setPositiveButton("重新開啟首頁", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        setIntent(new Intent(MainActivity.this, MainActivity.class));
                        recreate();
                    }
                })
                .setNegativeButton("離開", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .setCancelable(false)
                .create();
        rendererErrorDialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                rendererErrorDialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
            }
        });
        rendererErrorDialog.show();
        return true;
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQUEST && filePathCallback != null) {
            Uri[] results = null;
            try {
                results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            } catch (Exception ignored) {
            }
            if (results == null && resultCode == RESULT_OK && data != null && data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private ScrollView buildMenu() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(0xEE0D0D0D);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);

        menuContent = new LinearLayout(this);
        menuContent.setOrientation(LinearLayout.VERTICAL);
        menuContent.setGravity(Gravity.CENTER);
        menuContent.setPadding(dp(28), dp(14), dp(28), dp(14));
        scrollView.addView(menuContent, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("小紅書 TV");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(30.0f);
        title.setGravity(Gravity.CENTER);
        menuContent.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("方向鍵選擇 • OK 確認 • 返回關閉選單");
        subtitle.setTextColor(0xFFBBBBBB);
        subtitle.setTextSize(15.0f);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(2), 0, dp(6));
        menuContent.addView(subtitle);

        firstMenuButton = menuButton("探索首頁", new Runnable() {
            @Override
            public void run() {
                if (webView != null) {
                    webView.loadUrl(HOME_URL);
                }
            }
        });
        Button searchButton = menuButton("搜尋筆記", new Runnable() {
            @Override
            public void run() {
                showSearchDialog();
            }
        });
        addMenuRow(firstMenuButton, searchButton);

        Button loginButton = menuButton("登入（手機掃碼）", new Runnable() {
            @Override
            public void run() {
                goLogin();
            }
        });
        Button reloadButton = menuButton("重新整理", new Runnable() {
            @Override
            public void run() {
                if (webView != null) {
                    webView.reload();
                }
            }
        });
        addMenuRow(loginButton, reloadButton);

        Button backButton = menuButton("回上一頁", new Runnable() {
            @Override
            public void run() {
                requestSmartBack(false);
            }
        });
        layoutButton = menuButton("版面切換", new Runnable() {
            @Override
            public void run() {
                toggleLayoutMode();
            }
        });
        addMenuRow(backButton, layoutButton);

        fontButton = menuButton("字體大小", new Runnable() {
            @Override
            public void run() {
                cycleTextZoom();
            }
        });
        Button helpButton = menuButton("操作說明", new Runnable() {
            @Override
            public void run() {
                showHelp();
            }
        });
        addMenuRow(fontButton, helpButton);

        Button versionButton = menuButton("版本資訊", new Runnable() {
            @Override
            public void run() {
                showVersionInfo();
            }
        });
        Button clearButton = menuButton("清除登入狀態", new Runnable() {
            @Override
            public void run() {
                confirmClearLogin();
            }
        });
        addMenuRow(versionButton, clearButton);

        soundButton = menuButton("聲音開關", new Runnable() {
            @Override
            public void run() {
                toggleSoundMode();
            }
        });
        autoNextButton = menuButton("自動連播", new Runnable() {
            @Override
            public void run() {
                toggleAutoNextMode();
            }
        });
        addMenuRow(soundButton, autoNextButton);

        Button connectionButton = menuButton("連線狀態", new Runnable() {
            @Override
            public void run() {
                showConnectionStatus();
            }
        });
        Button exitButton = menuButton("離開", new Runnable() {
            @Override
            public void run() {
                finish();
            }
        });
        addMenuRow(connectionButton, exitButton);

        refreshMenuLabels();
        return scrollView;
    }

    private void addMenuRow(Button left, Button right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.gravity = Gravity.CENTER_HORIZONTAL;
        rowParams.topMargin = dp(7);
        row.addView(left, menuButtonLayoutParams());
        if (right != null) {
            row.addView(right, menuButtonLayoutParams());
        }
        menuContent.addView(row, rowParams);
    }

    private LinearLayout.LayoutParams menuButtonLayoutParams() {
        int availableWidth = getResources().getDisplayMetrics().widthPixels - dp(84);
        int buttonWidth = Math.max(dp(100), Math.min(dp(420), availableWidth / 2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(buttonWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(7);
        params.rightMargin = dp(7);
        return params;
    }

    private Button menuButton(String text, final Runnable action) {
        return actionButton(text, new Runnable() {
            @Override
            public void run() {
                hideMenu();
                action.run();
            }
        });
    }

    private Button actionButton(String text, final Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(20.0f);
        button.setTextColor(0xFFFFFFFF);
        button.setAllCaps(false);
        button.setFocusable(true);
        button.setPadding(dp(14), dp(9), dp(14), dp(9));
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0xFF2A2A2A);
        normal.setCornerRadius(dp(12));
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(0xFFFF2442);
        focused.setCornerRadius(dp(12));
        focused.setStroke(dp(3), 0xFFFFFFFF);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, focused);
        background.addState(new int[0], normal);
        button.setBackground(background);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return button;
    }

    private void refreshMenuLabels() {
        if (fontButton != null) {
            fontButton.setText("字體：" + textZoomLabel() + "（按 OK 切換）");
        }
        if (layoutButton != null) {
            layoutButton.setText("版面：" + (tvFullMode ? "TV 全版" : "標準桌面") + "（按 OK 切換）");
        }
        if (soundButton != null) {
            soundButton.setText("聲音：" + (soundEnabled ? "開啟" : "靜音") + "（按 OK 切換）");
        }
        if (autoNextButton != null) {
            autoNextButton.setText("連播：" + (autoNextEnabled ? "自動下一篇" : "單篇循環") + "（按 OK 切換）");
        }
    }

    private void showMenu() {
        refreshMenuLabels();
        menuOverlay.scrollTo(0, 0);
        menuOverlay.setVisibility(View.VISIBLE);
        if (firstMenuButton != null) {
            firstMenuButton.requestFocus();
        }
        menuContent.post(new Runnable() {
            @Override
            public void run() {
                if (menuVisible() && firstMenuButton != null) {
                    firstMenuButton.requestFocus();
                }
            }
        });
    }

    private void hideMenu() {
        menuOverlay.setVisibility(View.GONE);
        if (webView != null) {
            webView.requestFocus();
        }
    }

    private boolean menuVisible() {
        return menuOverlay != null && menuOverlay.getVisibility() == View.VISIBLE;
    }

    private String textZoomLabel() {
        switch (textZoom) {
            case 100:
                return "小";
            case 125:
                return "大";
            case 140:
                return "特大";
            default:
                return "中";
        }
    }

    private void cycleTextZoom() {
        int next = TEXT_ZOOMS[0];
        for (int i = 0; i < TEXT_ZOOMS.length; i++) {
            if (TEXT_ZOOMS[i] == textZoom) {
                next = TEXT_ZOOMS[(i + 1) % TEXT_ZOOMS.length];
                break;
            }
        }
        textZoom = next;
        getSharedPreferences("tv", MODE_PRIVATE).edit().putInt("textZoom", textZoom).apply();
        if (webView != null) {
            webView.getSettings().setTextZoom(textZoom);
        }
        Toast.makeText(this, "字體大小：" + textZoomLabel() + "（" + textZoom + "%）", Toast.LENGTH_SHORT).show();
    }

    private void toggleSoundMode() {
        soundEnabled = !soundEnabled;
        getSharedPreferences("tv", MODE_PRIVATE).edit().putBoolean("soundEnabled", soundEnabled).apply();
        refreshMenuLabels();
        evalJs("window.__tvSetSound ? __tvSetSound(" + soundEnabled + ", false) : (window.__tvToggleMute && __tvToggleMute())");
    }

    private void toggleAutoNextMode() {
        autoNextEnabled = !autoNextEnabled;
        getSharedPreferences("tv", MODE_PRIVATE).edit().putBoolean("autoNextEnabled", autoNextEnabled).apply();
        refreshMenuLabels();
        evalJs("window.__tvSetAutoNext && __tvSetAutoNext(" + autoNextEnabled + ", false)");
    }

    private void toggleLayoutMode() {
        tvFullMode = !tvFullMode;
        getSharedPreferences("tv", MODE_PRIVATE).edit().putBoolean("tvFullMode", tvFullMode).apply();
        refreshMenuLabels();
        if (webView != null) {
            evalJs(loadTvLayoutScript(tvFullMode)
                    + "window.dispatchEvent(new Event('resize'));if(window.__tvInit)__tvInit(true);");
        }
        Toast.makeText(this, "版面：" + (tvFullMode ? "TV 全版（滿版無側欄）" : "標準桌面（顯示左側欄）"), Toast.LENGTH_SHORT).show();
    }

    private void goLogin() {
        if (webView == null) {
            return;
        }
        Toast.makeText(this, "依小紅書頁面指示登入；若顯示 QR Code，可用手機 App 掃描", Toast.LENGTH_LONG).show();
        lastRootBackAt = 0L;
        webView.loadUrl(LOGIN_URL);
    }

    private void showVersionInfo() {
        String mode = tvFullMode ? "TV 全版（滿版無側欄）" : "標準桌面（含左側欄）";
        String message = "小紅書 TV v" + appVersionName() + "\n"
                + "裝置：" + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android：" + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）\n"
                + "WebView：" + webViewVersionName() + "\n"
                + "版面模式：" + mode + "\n"
                + "影片連播：" + (autoNextEnabled ? "自動下一篇" : "單篇循環") + "\n"
                + "字體大小：" + textZoomLabel() + "（" + textZoom + "%）\n\n"
                + "可瀏覽站方當下公開的內容；部分筆記、影片或留言可能要求登入。按讚、收藏、留言、追蹤、發佈仍需要登入小紅書。";
        new AlertDialog.Builder(this)
                .setTitle("版本資訊")
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showHelp() {
        String message = "方向鍵：移動紅色焦點框\n"
                + "OK / Enter：開啟筆記、按鈕；影片播放／暫停\n"
                + "筆記內（評論預設關閉）：按 下／上 直接切換下一篇／上一篇；按 右 → OK 展開評論抽屜\n"
                + "返回：先收起評論抽屜或關閉筆記，再回上一頁；在首頁連按兩次返回可離開\n"
                + "右上角快捷鈕：可直接點擊「登入」進入登入頁或點擊「選單」開啟設定\n"
                + "選單鍵 / 資訊鍵 / 長按 OK：開選單（文字輸入框／原生對話框除外）\n"
                + "搜尋鍵：直接搜尋筆記\n"
                + "頻道 +／−、Page Up／Down：整頁捲動\n"
                + "長按上／下鍵：快速捲頁\n"
                + "播放／暫停鍵：控制影片\n"
                + "全螢幕影片時，左右鍵快退／快進 10 秒\n"
                + "影片自動播放／連播：開啟影片筆記會自動有聲起播；預設播完自動連播下一篇，可在 選單 →「連播」改為單篇循環\n"
                + "影片沒聲音：App 會自動把網站預設的靜音音量調回；也可用 選單 →「聲音開關」切換\n\n"
                + "公開內容瀏覽：\n"
                + "• 可瀏覽站方當下公開的首頁、筆記與影片；部分內容、留言或搜尋可能要求登入，以網頁提示為準。\n"
                + "• 按讚、收藏、留言、追蹤、發佈、通知仍需要登入小紅書。\n"
                + "• 首頁上方搜尋框、搜尋鍵與選單「搜尋筆記」提供雙模式搜尋：「站內搜尋」開啟官方搜尋頁（可能要求登入）；「公開索引」使用 DuckDuckGo 搜尋公開筆記（免登入，受引擎限制可能無結果）。\n\n"
                + "登入（可選）：選單 →「登入（手機掃碼）」，依站方頁面指示登入；若顯示 QR Code，可用手機小紅書 App 掃描。\n\n"
                + "若畫面破版、白屏或轉圈，可按選單 →「重新整理」或「版面切換」（TV 全版／標準桌面），並已自動隱藏「打開／下載 App」干擾按鈕。\n\n"
                + "這是非官方個人 TV 版，內容來自小紅書網頁版；功能以網頁版當下提供為準。";
        new AlertDialog.Builder(this)
                .setTitle("遙控器操作")
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void confirmClearLogin() {
        new AlertDialog.Builder(this)
                .setTitle("清除登入狀態？")
                .setMessage("會登出並清除快取與網站資料，下次需要重新掃碼登入。")
                .setPositiveButton("清除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (webView != null) {
                            webView.stopLoading();
                        }
                        final CookieManager cookieManager = CookieManager.getInstance();
                        cookieManager.removeAllCookies(new ValueCallback<Boolean>() {
                            @Override
                            public void onReceiveValue(Boolean removed) {
                                // removeAllCookies 為非同步，完成後才寫回並載入乾淨首頁。
                                cookieManager.flush();
                                try {
                                    WebStorage.getInstance().deleteAllData();
                                } catch (Exception ignored) {
                                }
                                if (isFinishing() || isDestroyed() || webView == null) {
                                    return;
                                }
                                webEditing = false;
                                injectingScript = false;
                                backPending = false;
                                ++backSeq;
                                webView.clearCache(true);
                                webView.clearHistory();
                                // clearHistory() 不會清掉目前頁；等首頁載入完成後再清一次。
                                clearHistoryOnNextFinish = true;
                                lastRootBackAt = 0L;
                                webView.loadUrl(HOME_URL);
                                Toast.makeText(MainActivity.this, "已清除登入狀態", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showSearchDialog() {
        final EditText editText = new EditText(this);
        editText.setHint("輸入關鍵字，例如：台北美食");
        editText.setSingleLine(true);
        editText.setTextSize(20.0f);
        editText.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        int pad = dp(20);
        editText.setPadding(pad, pad, pad, pad);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("搜尋筆記")
                .setMessage("「站內搜尋」開啟官方搜尋頁（可能需登入）；「公開索引」使用外部搜尋引擎索引（免登入，受引擎限制可能無結果）。")
                .setView(editText)
                .setPositiveButton("站內搜尋", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String query = editText.getText().toString().trim();
                        if (query.length() > 0) {
                            loadSiteSearch(query);
                        }
                    }
                })
                .setNeutralButton("公開索引（免登入）", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String query = editText.getText().toString().trim();
                        if (query.length() > 0) {
                            loadSearch(query);
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                final Button searchButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                editText.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                    @Override
                    public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                        boolean enter = event != null && event.getAction() == KeyEvent.ACTION_DOWN
                                && (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                                || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER);
                        if (enter || actionId == EditorInfo.IME_ACTION_SEARCH
                                || actionId == EditorInfo.IME_ACTION_DONE
                                || actionId == EditorInfo.IME_ACTION_GO) {
                            if (searchButton != null) {
                                searchButton.performClick();
                                return true;
                            }
                        }
                        return false;
                    }
                });
                editText.setOnKeyListener(new View.OnKeyListener() {
                    @Override
                    public boolean onKey(View v, int keyCode, KeyEvent event) {
                        if (event.getAction() == KeyEvent.ACTION_DOWN
                                && keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                                && searchButton != null) {
                            searchButton.requestFocus();
                            return true;
                        }
                        return false;
                    }
                });
                editText.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        editText.requestFocus();
    }

    private String encodeQuery(String query) {
        try {
            return URLEncoder.encode(query, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return Uri.encode(query);
        }
    }

    private void loadSiteSearch(String query) {
        if (webView == null) {
            return;
        }
        lastRootBackAt = 0L;
        webView.loadUrl(SITE_SEARCH_PREFIX + encodeQuery(query) + SITE_SEARCH_SUFFIX);
    }

    private void loadSearch(String query) {
        if (webView == null) {
            return;
        }
        lastRootBackAt = 0L;
        webView.loadUrl(SEARCH_PREFIX + encodeQuery(query) + SEARCH_SUFFIX);
    }

    private class TvBridge {
        @JavascriptInterface
        public void openSearch() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        showSearchDialog();
                    }
                }
            });
        }

        /** 頂部「登入」按鈕主動進入官方登入頁。 */
        @JavascriptInterface
        public void openLogin() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        goLogin();
                    }
                }
            });
        }

        /** 頂部「選單」按鈕開啟原生 TV 選單。 */
        @JavascriptInterface
        public void openMenu() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !menuVisible()) {
                        showMenu();
                    }
                }
            });
        }

        /** tv.js 回報網頁中的文字輸入框是否取得焦點。 */
        @JavascriptInterface
        public void setEditing(boolean editing) {
            webEditing = editing;
        }

        /** 使用者點擊網頁文字輸入框時，協助叫出系統虛擬鍵盤。 */
        @JavascriptInterface
        public void requestKeyboard() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (isFinishing() || webView == null) {
                        return;
                    }
                    webView.requestFocus();
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            });
        }

        /** tv.js 切換聲音狀態後同步偏好設定與選單文字。 */
        @JavascriptInterface
        public void onSoundChanged(final boolean enabled) {
            soundEnabled = enabled;
            getSharedPreferences("tv", MODE_PRIVATE).edit().putBoolean("soundEnabled", enabled).apply();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        refreshMenuLabels();
                    }
                }
            });
        }

        /** tv.js 切換連播模式後同步偏好設定與選單文字。 */
        @JavascriptInterface
        public void onAutoNextChanged(final boolean enabled) {
            autoNextEnabled = enabled;
            getSharedPreferences("tv", MODE_PRIVATE).edit().putBoolean("autoNextEnabled", enabled).apply();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        refreshMenuLabels();
                    }
                }
            });
        }
    }

    private boolean isRootPage(String url) {
        if (url == null) {
            return true;
        }
        Uri uri;
        try {
            uri = Uri.parse(url);
        } catch (Exception e) {
            return false;
        }
        String host = uri.getHost();
        if (host == null) {
            return false;
        }
        host = host.toLowerCase(Locale.US);
        boolean site = host.equals("www.rednote.com") || host.equals("rednote.com")
                || host.equals("www.xiaohongshu.com") || host.equals("xiaohongshu.com");
        if (!site) {
            return false;
        }
        String path = uri.getPath();
        if (path == null || path.length() == 0) {
            path = "/";
        }
        return path.equals("/") || path.equals("/explore") || path.equals("/explore/")
                || path.equals("/zh") || path.equals("/zh/")
                || path.equals("/en") || path.equals("/en/");
    }

    private void handleNativeBack(boolean allowExit) {
        if (webView == null) {
            return;
        }
        if (webView.canGoBack()) {
            lastRootBackAt = 0L;
            webView.goBack();
            return;
        }
        String url = webView.getUrl();
        if (url != null && !isRootPage(url)) {
            lastRootBackAt = 0L;
            webView.loadUrl(HOME_URL);
            return;
        }
        if (!allowExit) {
            Toast.makeText(this, "已經在最前面", Toast.LENGTH_SHORT).show();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (lastRootBackAt > 0L && now - lastRootBackAt <= ROOT_BACK_INTERVAL_MS) {
            lastRootBackAt = 0L;
            finish();
        } else {
            lastRootBackAt = now;
            Toast.makeText(this, "再按一次返回鍵離開", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestSmartBack(final boolean allowExit) {
        if (webView == null) {
            return;
        }
        if (customView != null) {
            exitCustomView();
            return;
        }
        if (menuVisible()) {
            hideMenu();
            return;
        }
        final int seq = ++backSeq;
        backPending = true;
        evalJs(JS_BACK, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(final String value) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!backPending || seq != backSeq) {
                            return;
                        }
                        backPending = false;
                        if ("true".equals(value)) {
                            return;
                        }
                        handleNativeBack(allowExit);
                    }
                });
            }
        });
        webView.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (backPending && seq == backSeq) {
                    backPending = false;
                    handleNativeBack(allowExit);
                }
            }
        }, 900L);
    }

    @Override
    public void onBackPressed() {
        if (!startupReady) {
            finish();
            return;
        }
        if (customView != null) {
            exitCustomView();
            return;
        }
        if (menuVisible()) {
            hideMenu();
            return;
        }
        requestSmartBack(true);
    }

    private boolean isOkKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private void cancelOkPress() {
        getWindow().getDecorView().removeCallbacks(openMenuOnLongOk);
        okPressed = false;
        okLongPressHandled = false;
        okKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    }

    private void performWebOk() {
        if (customView != null) {
            evalJs("window.__tvPlayPause && __tvPlayPause()");
        } else {
            evalJs("window.__tvClick && __tvClick()");
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // 啟動／失敗畫面使用 Android 原生焦點與按鈕，不攔截 OK 或方向鍵。
        if (!startupReady) {
            return super.dispatchKeyEvent(event);
        }
        int keyCode = event.getKeyCode();
        int repeat = event.getRepeatCount();
        int action = event.getAction();

        // 網頁上的短按在放開時才執行；長按開選單後仍吞掉同一按鍵的 repeat / key-up，
        // 避免剛出現的原生選單收到 key-up 而誤選第一個按鈕。
        if (okPressed && isOkKey(keyCode)) {
            if (action == KeyEvent.ACTION_UP) {
                boolean click = keyCode == okKeyCode && !event.isCanceled()
                        && !okLongPressHandled && !menuVisible() && !webEditing;
                cancelOkPress();
                if (click) {
                    performWebOk();
                }
            }
            return true;
        }

        if (menuVisible()) {
            if (action == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU)) {
                if (repeat == 0) {
                    hideMenu();
                }
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        if (webView != null && !webEditing && isOkKey(keyCode)) {
            if (action == KeyEvent.ACTION_DOWN && repeat == 0) {
                okPressed = true;
                okLongPressHandled = false;
                okKeyCode = keyCode;
                getWindow().getDecorView().postDelayed(openMenuOnLongOk, OK_LONG_PRESS_MS);
            }
            return true;
        }

        if (action != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event);
        }

        if (customView != null) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    if (repeat == 0) {
                        evalJs("window.__tvPlayPause && __tvPlayPause()");
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    if (repeat == 0) {
                        evalJs("window.__tvPlayPause && __tvPlayPause('play')");
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    if (repeat == 0) {
                        evalJs("window.__tvPlayPause && __tvPlayPause('pause')");
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    evalJs("window.__tvSeek && __tvSeek(-10)");
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    evalJs("window.__tvSeek && __tvSeek(10)");
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    return true;
                default:
                    return super.dispatchKeyEvent(event);
            }
        }

        if (webEditing) {
            // 網頁文字輸入框中：OK／Enter 送出或叫出鍵盤、左右移動游標交給 WebView 原生處理；
            // 上下鍵仍走 TV 導覽，方便離開輸入框。
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    return super.dispatchKeyEvent(event);
                default:
                    break;
            }
        }

        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (repeat == 0) {
                    onBackPressed();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP: {
                long nowUp = SystemClock.uptimeMillis();
                if (repeat > 0 && nowUp - lastDpadRepeatAt < DPAD_REPEAT_INTERVAL_MS) {
                    return true;
                }
                lastDpadRepeatAt = nowUp;
                if (repeat >= 10) {
                    if (repeat % 5 == 0) {
                        evalJs("window.__tvScroll && __tvScroll(-1,0.5)");
                    }
                    return true;
                }
                evalJs("window.__tvMove && __tvMove('up')");
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                long nowDown = SystemClock.uptimeMillis();
                if (repeat > 0 && nowDown - lastDpadRepeatAt < DPAD_REPEAT_INTERVAL_MS) {
                    return true;
                }
                lastDpadRepeatAt = nowDown;
                if (repeat >= 10) {
                    if (repeat % 5 == 0) {
                        evalJs("window.__tvScroll && __tvScroll(1,0.5)");
                    }
                    return true;
                }
                evalJs("window.__tvMove && __tvMove('down')");
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_LEFT: {
                long nowLeft = SystemClock.uptimeMillis();
                if (repeat > 0 && nowLeft - lastDpadRepeatAt < DPAD_REPEAT_INTERVAL_MS) {
                    return true;
                }
                lastDpadRepeatAt = nowLeft;
                evalJs("window.__tvMove && __tvMove('left')");
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                long nowRight = SystemClock.uptimeMillis();
                if (repeat > 0 && nowRight - lastDpadRepeatAt < DPAD_REPEAT_INTERVAL_MS) {
                    return true;
                }
                lastDpadRepeatAt = nowRight;
                evalJs("window.__tvMove && __tvMove('right')");
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (repeat == 0) {
                    evalJs("window.__tvClick && __tvClick()");
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_PROG_RED:
            case KeyEvent.KEYCODE_SETTINGS:
                if (repeat == 0) {
                    showMenu();
                }
                return true;
            case KeyEvent.KEYCODE_SEARCH:
            case KeyEvent.KEYCODE_ASSIST:
                if (repeat == 0) {
                    showSearchDialog();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (repeat == 0) {
                    evalJs("window.__tvPlayPause && __tvPlayPause()");
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (repeat == 0) {
                    evalJs("window.__tvPlayPause && __tvPlayPause('play')");
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (repeat == 0) {
                    evalJs("window.__tvPlayPause && __tvPlayPause('pause')");
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                evalJs("window.__tvSeek && __tvSeek(-10)");
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                evalJs("window.__tvSeek && __tvSeek(10)");
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                evalJs("window.__tvScroll && __tvScroll(-1)");
                return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                evalJs("window.__tvScroll && __tvScroll(1)");
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    private void evalJs(String script) {
        evalJs(script, null);
    }

    private void evalJs(String script, ValueCallback<String> callback) {
        if (webView != null) {
            webView.evaluateJavascript(script, callback);
        } else if (callback != null) {
            callback.onReceiveValue(null);
        }
    }

    /**
     * 先用極短的檢查確認 tv.js 是否已安裝，避免每次進度更新都重送 32KB 腳本。
     * reinit 為 true 時（頁面載入完成），已安裝的情況下會重新整理焦點。
     */
    private void injectTvScript(final boolean reinit) {
        if (webView == null) {
            return;
        }
        if (!reinit && injectingScript) {
            return;
        }
        injectingScript = true;
        evalJs("!!window.__tvInstalled", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                injectingScript = false;
                if (webView == null) {
                    return;
                }
                if ("true".equals(value)) {
                    if (reinit) {
                        evalJs(loadTvLayoutScript(tvFullMode)
                                + "window.__tvSoundEnabled=" + soundEnabled
                                + ";window.__tvAutoNext=" + autoNextEnabled
                                + ";if(window.__tvSetSound)__tvSetSound(" + soundEnabled
                                + ",true);if(window.__tvSetAutoNext)__tvSetAutoNext(" + autoNextEnabled
                                + ",true);if(window.__tvInit)__tvInit(true);");
                    }
                    return;
                }
                String script = loadTvScript();
                if (script != null) {
                    evalJs("window.__tvSoundEnabled=" + soundEnabled
                            + ";window.__tvAutoNext=" + autoNextEnabled + ";\n"
                            + loadTvLayoutScript(tvFullMode) + script);
                }
            }
        });
    }

    private String loadTvScript() {
        if (tvScriptCache == null) {
            tvScriptCache = readTextAsset("tv.js");
        }
        return tvScriptCache;
    }

    private String loadTvLayoutScript(boolean fullMode) {
        if (tvCssCache == null) {
            String css = readTextAsset("tv.css");
            tvCssCache = css == null ? "" : css;
        }
        if (tvCssCache.isEmpty()) {
            return "";
        }
        String flag = fullMode ? "true" : "false";
        return "(function(){"
                + "window.__tvFullMode=" + flag + ";"
                + "if(location.protocol!=='https:'||!(/^(www\\.)?(rednote|xiaohongshu)\\.com$/i).test(location.hostname))return;"
                + "var root=document.documentElement;if(!root)return;"
                + "root.classList.add('__tv-desktop-layout');"
                + "if(" + flag + ")root.classList.add('__tv-fullscreen-layout');"
                + "else root.classList.remove('__tv-fullscreen-layout');"
                + "if(document.getElementById('__tv_desktop_style'))return;"
                + "var style=document.createElement('style');style.id='__tv_desktop_style';style.textContent="
                + JSONObject.quote(tvCssCache) + ";(document.head||root).appendChild(style);})();\n";
    }

    private String readTextAsset(String name) {
        try (InputStream input = getAssets().open(name)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), "UTF-8");
        } catch (Exception e) {
            Log.w(TAG, "Unable to load " + name, e);
            return null;
        }
    }
}
