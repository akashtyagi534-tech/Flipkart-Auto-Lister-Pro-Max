package com.flipkart.autolister;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.getcapacitor.BridgeActivity;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Capacitor host activity.
 *
 * Adds a small JavaScript bridge used by the web UI to open a native WebView
 * on seller.flipkart.com. The user logs in there, taps "Save & Sync Session to
 * Server" and every Flipkart cookie is exported to JavaScript as JSON so the
 * web layer can POST it to /api/flipkart/sync-cookies.
 *
 * No DOM auto-clicking and no timers run on the phone: all slow work happens
 * on the Railway backend.
 */
public class MainActivity extends BridgeActivity {

    private static final String SELLER_URL = "https://seller.flipkart.com";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Safari/537.36";

    private Dialog loginDialog;
    private WebView loginWebView;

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
            // Bridge attachment is best effort; the app still works in a browser.
        }
    }

    /** Called from the web UI: show the native Flipkart login WebView. */
    @JavascriptInterface
    public void openFlipkartLogin() {
        runOnUiThread(this::showLoginDialog);
    }

    /** Called from the web UI: return all Flipkart cookies as a JSON array string. */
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
            String[] pairs = header.split(";");
            for (String pair : pairs) {
                String trimmed = pair.trim();
                int idx = trimmed.indexOf('=');
                if (idx <= 0) {
                    continue;
                }
                String name = trimmed.substring(0, idx).trim();
                String value = trimmed.substring(idx + 1).trim();
                JSONObject cookie = new JSONObject();
                cookie.put("name", name);
                cookie.put("value", value);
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

    @SuppressLint("SetJavaScriptEnabled")
    private void showLoginDialog() {
        dismissDialog();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B1220"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(Color.parseColor("#111c2e"));
        bar.setPadding(16, 14, 16, 14);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("← Back & Save");
        back.setTextColor(Color.WHITE);
        back.setTextSize(15f);
        LinearLayout.LayoutParams backParams =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        back.setLayoutParams(backParams);
        back.setOnClickListener(view -> saveAndClose());
        bar.addView(back);

        Button save = new Button(this);
        save.setText("Save & Sync Session to Server");
        save.setTextSize(12f);
        save.setOnClickListener(view -> saveAndClose());
        bar.addView(save, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        WebView web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setUserAgentString(DESKTOP_UA);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        }
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && url.startsWith("tel:")) {
                    return true;
                }
                return false;
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        web.loadUrl(SELLER_URL);
        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        loginWebView = web;
        loginDialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        loginDialog.setContentView(root);
        loginDialog.setOnDismissListener(dialog -> {
            if (loginWebView != null) {
                try {
                    loginWebView.destroy();
                } catch (Exception ignored) {
                }
                loginWebView = null;
            }
            loginDialog = null;
        });
        loginDialog.show();
    }

    /** Export cookies to JavaScript, then close the native login view. */
    private void saveAndClose() {
        final String json = getFlipkartCookies();
        try {
            getBridge().getWebView().evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('flipkart-cookies-ready', { detail: "
                            + json + " }));",
                    null);
            Toast.makeText(this, "Flipkart session exported to app", Toast.LENGTH_SHORT).show();
        } catch (Exception error) {
            Toast.makeText(this, "Cookie export failed: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
        dismissDialog();
    }

    private void dismissDialog() {
        final Dialog dialog = loginDialog;
        if (dialog != null && dialog.isShowing()) {
            runOnUiThread(() -> {
                try {
                    dialog.dismiss();
                } catch (Exception ignored) {
                }
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (loginDialog != null && loginDialog.isShowing()) {
            saveAndClose();
            return;
        }
        super.onBackPressed();
    }
}
