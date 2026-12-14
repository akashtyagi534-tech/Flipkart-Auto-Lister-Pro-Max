package com.flipkart.autolister;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.getcapacitor.BridgeActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Capacitor host activity plus the unified in-app Flipkart Seller browser.
 *
 * One WebView keeps the seller login, shows the full Flipkart flow and exposes a
 * sticky bottom bar with brand auto-fill and Excel template auto-fill. Template
 * downloads (https, blob: and data:) are captured natively and handed to the
 * web layer, which fills every catalogue row and returns the finished workbook
 * to {@link #saveFilledTemplate(String, String)} for saving in Downloads/.
 */
public class MainActivity extends BridgeActivity {

    private static final String SELLER_URL = "https://seller.flipkart.com";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final String CHANNEL_ID = "listflow_downloads";
    private static final int REQ_TEMPLATE = 4242;
    private static final int REQ_FILE_CHOOSER = 4343;
    private static final int REQ_NOTIFICATIONS = 4344;
    private static final int REQ_STORAGE = 4345;
    private static final long MAX_BYTES = 60L * 1024 * 1024;
    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private Dialog browserDialog;
    private WebView browserWebView;
    private TextView browserStatus;
    private TextView modeToggle;
    private ProgressBar browserProgress;
    private ValueCallback<Uri[]> fileChooserCallback;
    private volatile boolean browserLoading = false;
    private volatile boolean pendingBrandFill = false;
    private boolean desktopMode = true;
    private String activeBrand = "Generic";
    private volatile Uri lastFilledExcelUri;
    private volatile String lastFilledExcelName;
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            CookieManager cookies = CookieManager.getInstance();
            cookies.setAcceptCookie(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cookies.setAcceptThirdPartyCookies(getBridge().getWebView(), true);
            }
            getBridge().getWebView().addJavascriptInterface(this, "FlipkartBridge");
        } catch (Exception ignored) {
            // Bridge attachment is best effort; the app still works without it.
        }
        createNotificationChannel();
        requestSystemPermissions();
    }

    private void requestSystemPermissions() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
            }
            if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29
                    && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            }
        } catch (Exception ignored) {
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Template downloads", NotificationManager.IMPORTANCE_DEFAULT);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        } catch (Exception ignored) {
        }
    }

    /* ------------------------------------------------------------- JS bridge */

    /** Opens the unified in-app Flipkart browser. */
    @JavascriptInterface
    public void openFlipkartSeller(String handoffJson) {
        try {
            JSONObject handoff = new JSONObject(handoffJson == null ? "{}" : handoffJson);
            String brand = handoff.optString("brand", "");
            if (!brand.isEmpty()) activeBrand = brand;
        } catch (Exception ignored) {
        }
        runOnUiThread(this::showBrowser);
    }

    /** Backwards-compatible alias used by older web bundles. */
    @JavascriptInterface
    public void openFlipkartLogin() {
        openFlipkartSeller("{}");
    }

    /** Saves the filled workbook returned by the web layer into Downloads/. */
    @JavascriptInterface
    public void saveFilledTemplate(String base64, String filename) {
        io.execute(() -> {
            try {
                byte[] data = Base64.decode(stripDataPrefix(base64), Base64.DEFAULT);
                String safe = sanitizeFilename(filename);
                Uri saved = saveToDownloads(data, safe, XLSX_MIME);
                mainHandler.post(() -> {
                    if (saved != null) {
                        lastFilledExcelUri = saved;
                        lastFilledExcelName = safe;
                    }
                    updateStatus("✅ Filled Excel saved to Downloads! Tap Upload File → Auto-Attach.");
                    Toast.makeText(this, "Filled Excel saved to Downloads", Toast.LENGTH_LONG).show();
                    notifyDownload(saved == null ? safe : saved.getLastPathSegment(), safe);
                    injectFileIntoFlipkart(base64, safe);
                });
            } catch (Exception error) {
                mainHandler.post(() -> updateStatus("Save failed: " + error.getMessage()));
            }
        });
    }

    /** Opens Android's document picker for an already-downloaded template. */
    @JavascriptInterface
    public void pickTemplate() {
        runOnUiThread(this::launchTemplatePicker);
    }

    /** Updates the sticky bar status text from the web fill pipeline. */
    @JavascriptInterface
    public void setBrowserStatus(String message) {
        updateStatus(message);
    }

    /** Returns all Flipkart cookies as a JSON array string. */
    @JavascriptInterface
    public String getFlipkartCookies() {
        JSONArray result = new JSONArray();
        try {
            CookieManager manager = CookieManager.getInstance();
            String header = manager.getCookie(SELLER_URL);
            if (header == null || header.isEmpty()) {
                header = manager.getCookie("https://flipkart.com");
            }
            if (header == null || header.isEmpty()) {
                return result.toString();
            }
            for (String pair : header.split(";")) {
                String trimmed = pair.trim();
                int idx = trimmed.indexOf('=');
                if (idx <= 0) continue;
                JSONObject cookie = new JSONObject();
                cookie.put("name", trimmed.substring(0, idx).trim());
                cookie.put("value", trimmed.substring(idx + 1).trim());
                cookie.put("domain", ".flipkart.com");
                cookie.put("path", "/");
                cookie.put("expires", -1);
                cookie.put("httpOnly", false);
                cookie.put("secure", true);
                cookie.put("sameSite", "Lax");
                result.put(cookie);
            }
        } catch (Exception error) {
            return "[]";
        }
        return result.toString();
    }

    /* ----------------------------------------------------- unified browser */

    @SuppressLint("SetJavaScriptEnabled")
    private void showBrowser() {
        if (browserDialog != null && browserDialog.isShowing()) {
            browserDialog.dismiss();
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B1220"));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.parseColor("#111c2e"));
        topBar.setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView title = new TextView(this);
        title.setText("Flipkart Seller");
        title.setTextColor(Color.WHITE);
        title.setTextSize(16f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        modeToggle = new TextView(this);
        modeToggle.setText(desktopMode ? "🖥️ Desktop" : "📱 Mobile");
        modeToggle.setTextColor(Color.WHITE);
        modeToggle.setTextSize(12f);
        modeToggle.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.parseColor("#1e293b"));
        pill.setCornerRadius(dp(20));
        modeToggle.setBackground(pill);
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toggleParams.setMargins(0, 0, dp(10), 0);
        topBar.addView(modeToggle, toggleParams);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(20f);
        close.setPadding(dp(10), 0, dp(4), 0);
        close.setOnClickListener(view -> closeBrowser());
        topBar.addView(close);
        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        browserProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        browserProgress.setMax(100);
        browserProgress.setVisibility(View.GONE);
        root.addView(browserProgress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        WebView web = new WebView(this);
        modeToggle.setOnClickListener(view -> {
            desktopMode = !desktopMode;
            applyBrowserMode(web);
            injectViewport(web);
            web.reload();
        });
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        applyBrowserMode(web);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl() == null ? "" : request.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url == null ? "" : url);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                browserLoading = true;
                if (browserProgress != null) browserProgress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                browserLoading = false;
                if (browserProgress != null) browserProgress.setVisibility(View.GONE);
                injectViewport(view);
                view.evaluateJavascript(DOWNLOAD_HOOK_SCRIPT, null);
                if (pendingBrandFill) runBrandFill();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                if (browserProgress != null) browserProgress.setProgress(progress);
            }

            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams params) {
                if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
                fileChooserCallback = callback;
                final Uri last = lastFilledExcelUri;
                if (last != null) {
                    final String label = lastFilledExcelName == null
                            ? "Last Filled Excel" : lastFilledExcelName;
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Upload filled template")
                            .setItems(new String[]{
                                    "📤 Auto-Attach " + label,
                                    "Choose another file",
                            }, (dialog, which) -> {
                                if (which == 0) {
                                    ValueCallback<Uri[]> pending = fileChooserCallback;
                                    fileChooserCallback = null;
                                    if (pending != null) pending.onReceiveValue(new Uri[]{last});
                                } else if (!launchFileChooser(params)) {
                                    failFileChooser();
                                }
                            })
                            .setOnCancelListener(dialog -> failFileChooser())
                            .show();
                    return true;
                }
                if (!launchFileChooser(params)) {
                    failFileChooser();
                }
                return true;
            }
        });

        web.addJavascriptInterface(new DownloadBridge(), "ListFlowDownload");
        web.addJavascriptInterface(new StatusBridge(), "ListFlowStatus");
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                handleDownload(url, userAgent, contentDisposition, mimeType));

        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(Color.parseColor("#111c2e"));
        bottom.setPadding(dp(10), dp(8), dp(10), dp(10));

        browserStatus = new TextView(this);
        browserStatus.setText("Ready. Log in, then download the template.");
        browserStatus.setTextColor(Color.parseColor("#cbd5e1"));
        browserStatus.setTextSize(11.5f);
        browserStatus.setPadding(0, 0, 0, dp(6));
        bottom.addView(browserStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button brandButton = new Button(this);
        brandButton.setAllCaps(false);
        brandButton.setText("📋 Auto-Fill Brand / Step");
        brandButton.setOnClickListener(view -> requestBrandFill());
        bottom.addView(brandButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        Button templateButton = new Button(this);
        templateButton.setAllCaps(false);
        templateButton.setText("⚡ Auto-Fill Excel Template");
        templateButton.setOnClickListener(view -> showTemplateOptions());
        actionRow.addView(templateButton, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button backButton = new Button(this);
        backButton.setAllCaps(false);
        backButton.setText("← Back");
        backButton.setOnClickListener(view -> closeBrowser());
        actionRow.addView(backButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(actionRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(bottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        browserWebView = web;
        browserDialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        browserDialog.setContentView(root);
        browserDialog.setOnDismissListener(dialog -> {
            exportCookiesToApp();
            if (browserWebView != null) {
                try {
                    browserWebView.destroy();
                } catch (Exception ignored) {
                }
                browserWebView = null;
            }
            browserDialog = null;
            browserStatus = null;
            browserProgress = null;
            modeToggle = null;
        });
        browserDialog.show();
        web.loadUrl(SELLER_URL);
    }

    private boolean handleUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        if (url.startsWith("http://") || url.startsWith("https://")
                || url.startsWith("about:") || url.startsWith("data:")
                || url.startsWith("blob:") || url.startsWith("javascript:")) {
            return false;
        }
        try {
            if (url.startsWith("intent:")) {
                Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(intent);
            } else if (url.startsWith("tel:") || url.startsWith("mailto:")
                    || url.startsWith("upi:") || url.startsWith("whatsapp:")) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    private void closeBrowser() {
        Dialog dialog = browserDialog;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }

    private void exportCookiesToApp() {
        try {
            String json = getFlipkartCookies();
            CookieManager.getInstance().flush();
            WebView appWeb = getBridge() == null ? null : getBridge().getWebView();
            if (appWeb != null && json != null && !json.equals("[]")) {
                appWeb.evaluateJavascript(
                        "window.dispatchEvent(new CustomEvent('flipkart-cookies-ready',{detail:"
                                + json + "}));", null);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onBackPressed() {
        if (browserDialog != null && browserDialog.isShowing()) {
            if (browserWebView != null && browserWebView.canGoBack()) {
                browserWebView.goBack();
            } else {
                closeBrowser();
            }
            return;
        }
        super.onBackPressed();
    }

    /* ------------------------------------------------------ template capture */

    private class DownloadBridge {
        @JavascriptInterface
        public void captureBase64(String name, String base64) {
            try {
                byte[] bytes = Base64.decode(stripDataPrefix(base64), Base64.DEFAULT);
                deliverTemplate(name, bytes);
            } catch (Exception error) {
                updateStatus("Capture failed: " + error.getMessage());
            }
        }
    }

    public class StatusBridge {
        @JavascriptInterface
        public void report(String message) {
            updateStatus(message);
        }
    }

    /* ------------------------------------------------------------ browser mode */

    private void applyBrowserMode(WebView web) {
        WebSettings settings = web.getSettings();
        settings.setUserAgentString(desktopMode ? DESKTOP_UA : MOBILE_UA);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        settings.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
        try {
            web.setInitialScale(desktopMode ? 35 : 0);
        } catch (Exception ignored) {
        }
        if (modeToggle != null) {
            modeToggle.setText(desktopMode ? "🖥️ Desktop" : "📱 Mobile");
        }
    }

    private void injectViewport(WebView web) {
        String content = desktopMode
                ? "width=1280, initial-scale=0.35"
                : "width=device-width, initial-scale=1";
        String script = "(function(){var c=" + JSONObject.quote(content) + ";"
                + "var m=document.querySelector('meta[name=viewport]');"
                + "if(!m){m=document.createElement('meta');m.setAttribute('name','viewport');"
                + "document.head.appendChild(m);}m.setAttribute('content',c);})();";
        try {
            web.evaluateJavascript(script, null);
        } catch (Exception ignored) {
        }
    }

    private void handleDownload(String url, String userAgent, String contentDisposition, String mimeType) {
        if (url == null || url.isEmpty()) return;
        if (url.startsWith("data:")) {
            handleDataUrl(url, contentDisposition);
            return;
        }
        if (url.startsWith("blob:")) {
            captureBlob(url, contentDisposition);
            return;
        }
        if (!looksLikeTemplate(url, contentDisposition, mimeType)) {
            updateStatus("Download ignored (not an Excel template)");
            return;
        }
        updateStatus("Downloading template…");
        io.execute(() -> {
            try {
                byte[] bytes = fetchBytes(url, userAgent);
                deliverTemplate(guessFilename(url, contentDisposition, mimeType), bytes);
            } catch (Exception error) {
                updateStatus("Download failed: " + error.getMessage());
            }
        });
    }

    private boolean looksLikeTemplate(String url, String disposition, String mime) {
        String joined = (url + " " + (disposition == null ? "" : disposition)
                + " " + (mime == null ? "" : mime)).toLowerCase(Locale.ROOT);
        return joined.contains("xls") || joined.contains("sheet") || joined.contains("excel");
    }

    private byte[] fetchBytes(String url, String userAgent) throws Exception {
        String current = url;
        for (int hop = 0; hop < 6; hop += 1) {
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(90000);
            connection.setRequestProperty("User-Agent", userAgent == null ? DESKTOP_UA : userAgent);
            String cookie = CookieManager.getInstance().getCookie(current);
            if (cookie != null && !cookie.isEmpty()) {
                connection.setRequestProperty("Cookie", cookie);
            }
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) throw new Exception("Redirect without Location");
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (code >= 400) {
                connection.disconnect();
                throw new Exception("HTTP " + code);
            }
            try (InputStream input = connection.getInputStream()) {
                return readLimited(input);
            } finally {
                connection.disconnect();
            }
        }
        throw new Exception("Too many redirects");
    }

    private byte[] readLimited(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int read;
        long total = 0;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > MAX_BYTES) throw new Exception("File larger than 60 MB");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private void handleDataUrl(String url, String disposition) {
        try {
            int comma = url.indexOf(',');
            if (comma < 0) throw new Exception("Malformed data URL");
            String meta = url.substring(0, comma);
            String payload = url.substring(comma + 1);
            byte[] bytes = meta.contains(";base64")
                    ? Base64.decode(payload, Base64.DEFAULT)
                    : Uri.decode(payload).getBytes(StandardCharsets.UTF_8);
            deliverTemplate(filenameFromDisposition(disposition, "Flipkart_Template.xlsx"), bytes);
        } catch (Exception error) {
            updateStatus("Data download failed: " + error.getMessage());
        }
    }

    private void captureBlob(String blobUrl, String disposition) {
        String name = filenameFromDisposition(disposition, "Flipkart_Template.xlsx");
        String script = "(async function(){try{var r=await fetch(" + JSONObject.quote(blobUrl) + ");"
                + "var b=await r.blob();var fr=new FileReader();"
                + "fr.onloadend=function(){var s=String(fr.result||'');var i=s.indexOf(',');"
                + "ListFlowDownload.captureBase64(" + JSONObject.quote(name)
                + ", i>=0?s.slice(i+1):'');};fr.readAsDataURL(b);}"
                + "catch(e){console.log('listflow blob capture',e);}})();";
        updateStatus("Capturing template download…");
        WebView web = browserWebView;
        if (web != null) web.post(() -> web.evaluateJavascript(script, null));
    }

    private void deliverTemplate(String name, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            updateStatus("Empty template download");
            return;
        }
        try {
            JSONObject detail = new JSONObject();
            detail.put("name", name == null || name.isEmpty() ? "Flipkart_Template.xlsx" : name);
            detail.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
            String script = "window.dispatchEvent(new CustomEvent('listflow-template-captured',{detail:"
                    + detail + "}));";
            mainHandler.post(() -> {
                updateStatus("Template captured · filling listings…");
                try {
                    WebView appWeb = getBridge() == null ? null : getBridge().getWebView();
                    if (appWeb != null) appWeb.evaluateJavascript(script, null);
                } catch (Exception error) {
                    updateStatus("Could not reach the app: " + error.getMessage());
                }
            });
        } catch (Exception error) {
            updateStatus("Template handoff failed: " + error.getMessage());
        }
    }

    private String guessFilename(String url, String disposition, String mime) {
        String name = URLUtil.guessFileName(url, disposition, mime);
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".xlsx") || lower.endsWith(".xls") || lower.endsWith(".xlsm")
                || lower.endsWith(".csv") || lower.endsWith(".html"))) {
            name = "Flipkart_Template.xlsx";
        }
        return name;
    }

    private String filenameFromDisposition(String disposition, String fallback) {
        if (disposition == null) return fallback;
        String plain = null;
        String extended = null;
        for (String part : disposition.split(";")) {
            String trimmed = part.trim();
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (lower.startsWith("filename*=")) {
                String value = trimmed.substring(10).trim();
                int marker = value.indexOf("''");
                if (marker >= 0) value = value.substring(marker + 2);
                try {
                    extended = URLDecoder.decode(value, "UTF-8");
                } catch (Exception error) {
                    extended = value;
                }
            } else if (lower.startsWith("filename=")) {
                plain = trimmed.substring(9).replace("\"", "").trim();
            }
        }
        if (extended != null && !extended.isEmpty()) return extended;
        if (plain != null && !plain.isEmpty()) return plain;
        return fallback;
    }

    private void launchTemplatePicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    XLSX_MIME,
                    "application/vnd.ms-excel",
                    "application/octet-stream",
                    "text/csv",
                    "text/html",
            });
            startActivityForResult(intent, REQ_TEMPLATE);
        } catch (Exception error) {
            updateStatus("File picker unavailable: " + error.getMessage());
        }
    }

    private boolean launchFileChooser(WebChromeClient.FileChooserParams params) {
        Intent intent;
        try {
            intent = params.createIntent();
        } catch (Exception error) {
            intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
        }
        try {
            startActivityForResult(intent, REQ_FILE_CHOOSER);
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    private void failFileChooser() {
        ValueCallback<Uri[]> pending = fileChooserCallback;
        fileChooserCallback = null;
        if (pending != null) pending.onReceiveValue(null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_TEMPLATE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri uri = data.getData();
                io.execute(() -> {
                    try {
                        deliverTemplate(queryName(uri), readUri(uri));
                    } catch (Exception error) {
                        updateStatus("Could not read template: " + error.getMessage());
                    }
                });
            }
            return;
        }
        if (requestCode == REQ_FILE_CHOOSER) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int index = 0; index < count; index += 1) {
                        results[index] = data.getClipData().getItemAt(index).getUri();
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            if (fileChooserCallback != null) {
                fileChooserCallback.onReceiveValue(results);
                fileChooserCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private byte[] readUri(Uri uri) throws Exception {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new Exception("Cannot open file");
            return readLimited(input);
        }
    }

    private String queryName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (name != null && !name.isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        }
        return "Flipkart_Template.xlsx";
    }

    /* ----------------------------------------------------------- brand fill */

    private void requestBrandFill() {
        pendingBrandFill = true;
        updateStatus("Waiting for the Flipkart page…");
        if (browserWebView != null && !browserLoading) runBrandFill();
    }

    private void runBrandFill() {
        final WebView web = browserWebView;
        if (web == null) return;
        pendingBrandFill = false;
        String rawBrand = activeBrand == null ? "Generic" : activeBrand.trim();
        String brand = rawBrand.isEmpty() ? "Generic" : rawBrand;
        String script = "(function(){var brand=" + JSONObject.quote(brand) + ";"
                + "var report=function(m){try{if(window.ListFlowStatus)ListFlowStatus.report(m);}catch(e){}};"
                + "var visible=function(el){return el&&el.offsetParent!==null&&!el.disabled;};"
                + "var inputText=function(el){var bits=[el.placeholder||'',el.getAttribute('aria-label')||'',el.id||'',el.name||''];"
                + "if(el.id){var l=document.querySelector('label[for=\"'+el.id+'\"]');if(l)bits.push(l.innerText||'');}"
                + "var wrap=el.closest('label');if(wrap)bits.push(wrap.innerText||'');return bits.join(' ');};"
                + "var isBrandInput=function(el){var t=inputText(el);"
                + "if(/google\\s*drive|drive\\s*folder|folder\\s*link|catalog\\s*link|paste.*link/i.test(t))return false;"
                + "return /check\\s*for\\s*the\\s*brand|enter\\s*brand\\s*name|brand\\s*name/i.test(t);};"
                + "var inputs=Array.prototype.slice.call(document.querySelectorAll('input')).filter(visible);"
                + "var target=inputs.find(isBrandInput)||null;"
                + "if(!target){report('Brand input not found on this page');return 'brand-input-missing';}"
                + "target.focus();"
                + "var setter=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;"
                + "setter.call(target,brand);"
                + "try{target.setSelectionRange(target.value.length,target.value.length);}catch(e){}"
                + "target.dispatchEvent(new Event('input',{bubbles:true}));"
                + "target.dispatchEvent(new Event('change',{bubbles:true}));"
                + "report('Brand '+brand+' filled');"
                + "var buttons=function(){return Array.prototype.slice.call(document.querySelectorAll('button,[role=button],a')).filter(visible);};"
                + "var check=buttons().find(function(b){return /check\\s*brand/i.test((b.innerText||'').trim());});"
                + "if(!check){report('Brand '+brand+' filled - tap Check Brand');return 'brand-filled';}"
                + "check.click();report('Check Brand clicked');"
                + "var tries=0;var timer=setInterval(function(){tries+=1;"
                + "var cont=buttons().find(function(b){var t=(b.innerText||'').trim();"
                + "return /^continue/i.test(t)&&!b.disabled&&b.getAttribute('aria-disabled')!=='true';});"
                + "if(cont){clearInterval(timer);cont.click();report('Continue clicked');}"
                + "else if(tries>=12){clearInterval(timer);report('Brand ready - tap Continue if needed');}},500);"
                + "return 'brand-filled';})()";
        web.evaluateJavascript(script, value -> {
            String result = value == null ? "" : value;
            if (result.contains("brand-input-missing")) {
                updateStatus("Brand field not found on this page");
            } else if (result.contains("brand-filled")) {
                updateStatus("Brand " + brand + " filled");
            }
        });
    }

    private void showTemplateOptions() {
        new AlertDialog.Builder(this)
                .setTitle("Auto-Fill Excel Template")
                .setItems(new String[]{
                        "Wait for Flipkart download (recommended)",
                        "Pick a downloaded .xlsx template",
                }, (dialog, which) -> {
                    if (which == 0) {
                        updateStatus("Tap Download on Flipkart's Create Your Catalog step.");
                    } else {
                        launchTemplatePicker();
                    }
                })
                .show();
    }

    /**
     * Inject the exact filled File into Flipkart's upload input via DataTransfer.
     * Keeps the locked original filename and shows a visible name-lock badge.
     */
    private void injectFileIntoFlipkart(String base64, String filename) {
        final WebView web = browserWebView;
        if (web == null) return;
        String script = "(function(){var b64=" + JSONObject.quote(base64)
                + ";var name=" + JSONObject.quote(filename) + ";"
                + "try{if(window.__listflowAttachObserver){window.__listflowAttachObserver.disconnect();window.__listflowAttachObserver=null;}}catch(e){}"
                + "var bin=atob(b64);var bytes=new Uint8Array(bin.length);"
                + "for(var i=0;i<bin.length;i++){bytes[i]=bin.charCodeAt(i);}"
                + "var file=new File([bytes],name,{type:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'});"
                + "var attach=function(){var inputs=Array.prototype.slice.call(document.querySelectorAll('input[type=file]'));"
                + "var input=inputs.find(function(el){return /xls|sheet|excel|octet/i.test(el.accept||'');})"
                + "||inputs.find(function(el){return el.offsetParent!==null;})||inputs[0];"
                + "if(!input)return false;"
                + "try{var dt=new DataTransfer();dt.items.add(file);input.files=dt.files;"
                + "input.dispatchEvent(new Event('input',{bubbles:true}));"
                + "input.dispatchEvent(new Event('change',{bubbles:true}));"
                + "var badge=document.getElementById('listflow-name-lock');"
                + "if(!badge){badge=document.createElement('div');badge.id='listflow-name-lock';"
                + "badge.style.cssText='margin:8px 0;padding:8px 12px;border-radius:8px;background:#0f172a;color:#fff;font:600 12px/1.4 sans-serif;border:1px solid #334155;';"
                + "(input.parentElement||document.body).insertBefore(badge,input);}"
                + "badge.textContent='🔒 Locked Template Name: '+name;"
                + "if(window.ListFlowStatus)ListFlowStatus.report('🔒 Locked Template Name: '+name+' · attached');"
                + "return true;}catch(e){if(window.ListFlowStatus)ListFlowStatus.report('Auto-attach failed: '+e.message);return false;}};"
                + "if(attach())return 'attached';"
                + "var observer=new MutationObserver(function(){if(attach()){observer.disconnect();window.__listflowAttachObserver=null;}});"
                + "window.__listflowAttachObserver=observer;"
                + "observer.observe(document.documentElement,{childList:true,subtree:true});"
                + "return 'waiting';})()";
        web.post(() -> web.evaluateJavascript(script, value -> {
            boolean attached = value != null && value.contains("attached");
            updateStatus("🔒 Locked Template Name: " + filename
                    + (attached ? " · attached" : " · waiting for upload input"));
        }));
    }

    /* --------------------------------------------------------------- saving */

    private String stripDataPrefix(String value) {
        String raw = value == null ? "" : value.trim();
        int comma = raw.indexOf(',');
        if (raw.startsWith("data:") && comma >= 0) raw = raw.substring(comma + 1);
        return raw;
    }

    private String sanitizeFilename(String filename) {
        String name = filename == null ? "" : filename.trim();
        if (name.isEmpty()) name = "Flipkart_Template.xlsx";
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[\\p{Cntrl}\"<>|:*?]", "_");
        if (!name.contains(".")) name += ".xlsx";
        return name;
    }

    private void cleanOldTemplateCopies(String filename) {
        if (Build.VERSION.SDK_INT >= 29) {
            String owner = getPackageName();
            String stem = filename;
            int dot = filename.lastIndexOf('.');
            if (dot > 0) stem = filename.substring(0, dot);
            String[] patterns = new String[]{
                    filename,
                    stem + " (%).xlsx",
                    stem + "-%.xlsx",
                    "C_%.xlsx",
                    "Flipkart_Filled_Catalog%.xlsx",
            };
            for (String pattern : patterns) {
                boolean exact = pattern.equals(filename);
                String selection = MediaStore.MediaColumns.RELATIVE_PATH + "=? AND "
                        + MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=? AND "
                        + MediaStore.MediaColumns.DISPLAY_NAME + (exact ? "=?" : " LIKE ?");
                try (Cursor cursor = getContentResolver().query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.MediaColumns._ID},
                        selection,
                        new String[]{Environment.DIRECTORY_DOWNLOADS + "/", owner, pattern},
                        null)) {
                    if (cursor == null) continue;
                    while (cursor.moveToNext()) {
                        Uri uri = ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0));
                        try {
                            getContentResolver().delete(uri, null, null);
                        } catch (Exception ignored) {
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            return;
        }
        File directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (name.equals(filename)
                    || (name.startsWith("Flipkart_Filled_Catalog") && name.endsWith(".xlsx"))) {
                try {
                    file.delete();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private Uri saveToDownloads(byte[] data, String filename, String mime) throws Exception {
        cleanOldTemplateCopies(filename);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new Exception("Could not create the Downloads entry");
            try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                if (output == null) throw new Exception("Could not open the Downloads file");
                output.write(data);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            return uri;
        }
        File directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!directory.exists() && !directory.mkdirs()) throw new Exception("Downloads folder unavailable");
        File target = new File(directory, filename);
        try (FileOutputStream output = new FileOutputStream(target)) {
            output.write(data);
        }
        MediaScannerConnection.scanFile(
                this, new String[]{target.getAbsolutePath()}, new String[]{mime}, null);
        return Uri.fromFile(target);
    }

    private void notifyDownload(String uriName, String filename) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager == null) return;
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("Flipkart template filled")
                    .setContentText(filename + " saved to Downloads")
                    .setAutoCancel(true);
            manager.notify((int) (System.currentTimeMillis() % 100000), builder.build());
        } catch (Exception ignored) {
        }
    }

    /* -------------------------------------------------------------- helpers */

    private void updateStatus(String message) {
        mainHandler.post(() -> {
            if (browserStatus != null) browserStatus.setText(message);
        });
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private static final String DOWNLOAD_HOOK_SCRIPT =
            "(function(){if(window.__listflowHooked){return;}window.__listflowHooked=true;"
                    + "window.__listflowBlobs={};var create=URL.createObjectURL;"
                    + "URL.createObjectURL=function(b){var u=create.call(URL,b);"
                    + "try{window.__listflowBlobs[u]=b;}catch(e){}return u;};"
                    + "var click=HTMLAnchorElement.prototype.click;"
                    + "HTMLAnchorElement.prototype.click=function(){"
                    + "try{var h=this.href||'';var n=this.download||'';"
                    + "if(n&&h.indexOf('blob:')===0){var b=window.__listflowBlobs[h];if(b){"
                    + "var fr=new FileReader();fr.onloadend=function(){"
                    + "var s=String(fr.result||'');var i=s.indexOf(',');"
                    + "ListFlowDownload.captureBase64(n,i>=0?s.slice(i+1):'');};"
                    + "fr.readAsDataURL(b);return;}}"
                    + "if(n&&h.indexOf('data:')===0){var i=h.indexOf(',');"
                    + "ListFlowDownload.captureBase64(n,i>=0?h.slice(i+1):'');return;}"
                    + "}catch(e){console.log('listflow anchor hook',e);}"
                    + "return click.apply(this,arguments);};})();";
}
