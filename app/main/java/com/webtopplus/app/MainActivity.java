package com.webtopplus.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

public class MainActivity extends Activity {

    private static final String WEBTOP_SITE = "https://webtop.smartschool.co.il/";
    private static final String WEBTOP_API_BASE = "https://webtopserver.smartschool.co.il/server/api";
    private static final String PREFS_NAME = "webtop_plus_prefs";
    private static final String KEY_CONFIG = "auto_config_json";
    private static final String KEY_COOKIES = "saved_cookies_backup";

    private FrameLayout rootLayout;
    private LinearLayout loginContainer;
    private WebView loginWebView;
    private WebView appWebView;

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean autoSwitchScheduled = false;
    private boolean appLoaded = false;

    private boolean silentRefreshInProgress = false;
    private String tokenBeforeSilentRefresh = "";
    private Runnable silentRefreshTimeoutRunnable;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            getWindow().setStatusBarColor(Color.parseColor("#0b0f17"));
            getWindow().setNavigationBarColor(Color.parseColor("#0b0f17"));
        } catch (Exception ignored) {}

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        restoreSavedCookiesIfNeeded();

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#0b0f17"));

        // --- 1. Main Webtop+ App WebView ---
        appWebView = new WebView(this);
        setupAppWebView(appWebView);
        rootLayout.addView(appWebView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // --- 2. Built-in Real Webtop Login WebView (with top helper bar) ---
        loginContainer = new LinearLayout(this);
        loginContainer.setOrientation(LinearLayout.VERTICAL);
        loginContainer.setBackgroundColor(Color.parseColor("#0b0f17"));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setBackgroundColor(Color.parseColor("#111827"));
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(10);
        topBar.setPadding(pad, dp(8), pad, dp(8));

        TextView hintText = new TextView(this);
        hintText.setText("התחבר לוובטופ — החיבור יישמר אוטומטית");
        hintText.setTextColor(Color.parseColor("#e5e7eb"));
        hintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams txtParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(hintText, txtParams);

        Button reloadLoginBtn = new Button(this);
        reloadLoginBtn.setText("רענן");
        reloadLoginBtn.setTextColor(Color.parseColor("#cbd5e1"));
        reloadLoginBtn.setBackgroundColor(Color.parseColor("#1f2937"));
        reloadLoginBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        reloadLoginBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams reloadParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        reloadParams.setMargins(dp(6), 0, dp(6), 0);
        reloadLoginBtn.setOnClickListener(v -> loginWebView.loadUrl(WEBTOP_SITE));
        topBar.addView(reloadLoginBtn, reloadParams);

        Button goAppBtn = new Button(this);
        goAppBtn.setText("עבור ל-Webtop+");
        goAppBtn.setTextColor(Color.WHITE);
        goAppBtn.setBackgroundColor(Color.parseColor("#2563eb"));
        goAppBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        goAppBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        goAppBtn.setOnClickListener(v -> {
            CookieManager.getInstance().flush();
            backupCookies();
            showAppView(true);
        });
        topBar.addView(goAppBtn);

        loginContainer.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        loginWebView = new WebView(this);
        setupLoginWebView(loginWebView);
        loginContainer.addView(loginWebView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        rootLayout.addView(loginContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootLayout);

        // Open Dashboard immediately whenever we have saved session/profile
        if (hasStudentId() && (hasValidWebToken() || hasBackedUpCookies())) {
            showAppView(false);
        } else {
            showLoginView(false);
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void setupAppWebView(WebView wv) {
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        wv.setBackgroundColor(Color.parseColor("#0b0f17"));
        wv.setWebChromeClient(new WebChromeClient());
        wv.setWebViewClient(new WebViewClient());
        wv.addJavascriptInterface(new AppBridge(), "WebtopApp");
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void setupLoginWebView(WebView wv) {
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSaveFormData(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        String ua = s.getUserAgentString();
        if (ua != null) {
            s.setUserAgentString(ua.replace("; wv)", ")"));
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        wv.addJavascriptInterface(new SnifferBridge(), "WebtopSniffer");

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView.HitTestResult hit = view.getHitTestResult();
                if (hit != null && hit.getExtra() != null) {
                    view.loadUrl(hit.getExtra());
                }
                return false;
            }
        });

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                CookieManager.getInstance().flush();
                backupCookies();
                if (url != null && url.contains("smartschool.co.il")) {
                    injectSnifferScript(view);
                    checkSilentRefreshSuccess();
                    checkAutoSwitchIfReady();
                }
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                super.onLoadResource(view, url);
                if (url != null && url.contains("webtopserver.smartschool.co.il")) {
                    CookieManager.getInstance().flush();
                    backupCookies();
                    checkSilentRefreshSuccess();
                    checkAutoSwitchIfReady();
                }
            }
        });
    }

    private void injectSnifferScript(WebView view) {
        String js = "(function(){"
                + "function autoCheckRemember(){"
                + "  try{"
                + "    var boxes = document.querySelectorAll('input[type=\"checkbox\"]');"
                + "    for(var i=0;i<boxes.length;i++){"
                + "      var b = boxes[i];"
                + "      var lbl = (b.parentElement && b.parentElement.innerText) || b.name || b.id || '';"
                + "      if(!b.checked && (lbl.indexOf('זכור') !== -1 || lbl.toLowerCase().indexOf('remember') !== -1)){"
                + "        b.click();"
                + "      }"
                + "    }"
                + "  }catch(e){}"
                + "}"
                + "setTimeout(autoCheckRemember, 500);"
                + "setTimeout(autoCheckRemember, 1500);"
                + "if(window.__wtSnifferInstalled) return;"
                + "window.__wtSnifferInstalled = true;"
                + "function report(obj){ try { if(obj && Object.keys(obj).length) WebtopSniffer.onCaptured(JSON.stringify(obj)); } catch(e){} }"
                + "function scanObj(o, depth){"
                + "  if(!o || typeof o !== 'object' || depth > 4) return {};"
                + "  var out = {};"
                + "  var sid = o.studentID || o.studentId || o.userId || o.id;"
                + "  if(typeof sid === 'string' && sid.length > 20) out.studentID = sid;"
                + "  if(o.classCode !== undefined && o.classCode !== null && o.classCode !== '') out.classCode = Number(o.classCode);"
                + "  if(o.ClassCode !== undefined && o.ClassCode !== null && o.ClassCode !== '') out.classCode = Number(o.ClassCode);"
                + "  if(o.classNumber !== undefined && o.classNumber !== null && o.classNumber !== '') out.classNumber = Number(o.classNumber);"
                + "  if(o.ClassNumber !== undefined && o.ClassNumber !== null && o.ClassNumber !== '') out.classNumber = Number(o.ClassNumber);"
                + "  if(o.institutionCode) out.institutionCode = Number(o.institutionCode);"
                + "  if(o.firstInstitutionCode && !out.institutionCode) out.institutionCode = Number(o.firstInstitutionCode);"
                + "  if(o.studyYear) out.studyYear = Number(o.studyYear);"
                + "  if(o.studyYearName) out.studyYearName = String(o.studyYearName);"
                + "  if(o.periodID) out.periodID = Number(o.periodID);"
                + "  if(o.period_id && !out.periodID) out.periodID = Number(o.period_id);"
                + "  if(o.periodName) out.periodName = String(o.periodName);"
                + "  if(o.fullName) out.studentName = String(o.fullName);"
                + "  if(o.studentName && !out.studentName) out.studentName = String(o.studentName);"
                + "  if(o.schoolName) out.schoolName = String(o.schoolName);"
                + "  if(typeof o.selectedValue === 'string' && o.selectedValue.indexOf('|') > 0){"
                + "    var parts = o.selectedValue.split('|');"
                + "    if(!out.classCode && Number(parts[0])) out.classCode = Number(parts[0]);"
                + "    if(!out.classNumber && Number(parts[1])) out.classNumber = Number(parts[1]);"
                + "  }"
                + "  if(o.data && typeof o.data === 'object'){"
                + "    var sub = Array.isArray(o.data) ? (o.data[0] || {}) : o.data;"
                + "    Object.assign(out, scanObj(sub, depth + 1));"
                + "  }"
                + "  if(Array.isArray(o.childrens) && o.childrens[0]) Object.assign(out, scanObj(o.childrens[0], depth + 1));"
                + "  if(Array.isArray(o.students) && o.students[0]) Object.assign(out, scanObj(o.students[0], depth + 1));"
                + "  return out;"
                + "}"
                + "var origOpen = XMLHttpRequest.prototype.open;"
                + "var origSend = XMLHttpRequest.prototype.send;"
                + "XMLHttpRequest.prototype.open = function(m, u){ this.__wtUrl = String(u || ''); return origOpen.apply(this, arguments); };"
                + "XMLHttpRequest.prototype.send = function(body){"
                + "  try{"
                + "    if(this.__wtUrl && this.__wtUrl.indexOf('smartschool.co.il') !== -1){"
                + "      if(typeof body === 'string' && body.trim().startsWith('{')) report(scanObj(JSON.parse(body), 0));"
                + "      this.addEventListener('load', function(){"
                + "        try{"
                + "          if(this.responseText && this.responseText.trim().startsWith('{')) report(scanObj(JSON.parse(this.responseText), 0));"
                + "        }catch(e){}"
                + "      });"
                + "    }"
                + "  }catch(e){}"
                + "  return origSend.apply(this, arguments);"
                + "};"
                + "var origFetch = window.fetch;"
                + "if(origFetch){"
                + "  window.fetch = function(input, init){"
                + "    var url = typeof input === 'string' ? input : (input && input.url) || '';"
                + "    try{"
                + "      if(url.indexOf('smartschool.co.il') !== -1 && init && typeof init.body === 'string' && init.body.trim().startsWith('{')){"
                + "        report(scanObj(JSON.parse(init.body), 0));"
                + "      }"
                + "    }catch(e){}"
                + "    return origFetch.apply(this, arguments).then(function(res){"
                + "      try{"
                + "        if(url.indexOf('smartschool.co.il') !== -1){"
                + "          res.clone().text().then(function(t){ if(t && t.trim().startsWith('{')) report(scanObj(JSON.parse(t), 0)); }).catch(function(){});"
                + "        }"
                + "      }catch(e){}"
                + "      return res;"
                + "    });"
                + "  };"
                + "}"
                + "})();";
        view.evaluateJavascript(js, null);
    }

    private void checkAutoSwitchIfReady() {
        if (loginContainer.getVisibility() != View.VISIBLE) return;
        if (hasValidWebToken() && hasStudentId() && !autoSwitchScheduled) {
            autoSwitchScheduled = true;
            mainHandler.postDelayed(() -> {
                autoSwitchScheduled = false;
                if (loginContainer.getVisibility() == View.VISIBLE && hasValidWebToken()) {
                    CookieManager.getInstance().flush();
                    backupCookies();
                    showAppView(true);
                }
            }, 1200);
        }
    }

    private void startSilentRefresh() {
        mainHandler.post(() -> {
            if (silentRefreshInProgress) return;
            silentRefreshInProgress = true;
            tokenBeforeSilentRefresh = getWebTokenValue();
            if (silentRefreshTimeoutRunnable != null) {
                mainHandler.removeCallbacks(silentRefreshTimeoutRunnable);
            }
            silentRefreshTimeoutRunnable = () -> {
                if (silentRefreshInProgress) {
                    silentRefreshInProgress = false;
                    appWebView.evaluateJavascript(
                            "window.__onSilentRefreshFailed && window.__onSilentRefreshFailed();", null);
                }
            };
            mainHandler.postDelayed(silentRefreshTimeoutRunnable, 7500);
            loginWebView.loadUrl(WEBTOP_SITE);
        });
    }

    private void checkSilentRefreshSuccess() {
        if (!silentRefreshInProgress) return;
        String currentToken = getWebTokenValue();
        if (currentToken.length() > 20 && !currentToken.equals(tokenBeforeSilentRefresh)) {
            silentRefreshInProgress = false;
            if (silentRefreshTimeoutRunnable != null) {
                mainHandler.removeCallbacks(silentRefreshTimeoutRunnable);
            }
            CookieManager.getInstance().flush();
            backupCookies();
            mainHandler.postDelayed(() -> appWebView.evaluateJavascript(
                    "window.__onNativeResume && window.__onNativeResume();", null), 500);
        }
    }

    private String getCombinedCookies() {
        CookieManager cm = CookieManager.getInstance();
        Map<String, String> map = new LinkedHashMap<>();
        String[] urls = new String[]{
                "https://webtop.smartschool.co.il/",
                "https://webtopserver.smartschool.co.il/"
        };
        for (String u : urls) {
            String raw = cm.getCookie(u);
            if (raw != null && !raw.isEmpty()) {
                for (String part : raw.split(";")) {
                    String trimmed = part.trim();
                    int eq = trimmed.indexOf('=');
                    if (eq > 0) {
                        String k = trimmed.substring(0, eq).trim();
                        String v = trimmed.substring(eq + 1).trim();
                        if (!v.isEmpty()) {
                            map.put(k, v);
                        }
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    private synchronized void backupCookies() {
        String cookies = getCombinedCookies();
        if (cookies != null && cookies.contains("webToken=")) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putString(KEY_COOKIES, cookies)
                    .apply();
        }
    }

    private synchronized void restoreSavedCookiesIfNeeded() {
        if (hasValidWebToken()) return;
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String saved = prefs.getString(KEY_COOKIES, "");
        if (saved == null || saved.isEmpty()) return;
        CookieManager cm = CookieManager.getInstance();
        for (String part : saved.split(";")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && trimmed.contains("=")) {
                cm.setCookie("https://webtop.smartschool.co.il/", trimmed + "; Path=/; Secure");
                cm.setCookie("https://webtopserver.smartschool.co.il/", trimmed + "; Path=/; Secure");
            }
        }
        cm.flush();
    }

    private boolean hasBackedUpCookies() {
        String saved = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_COOKIES, "");
        return saved != null && saved.contains("webToken=");
    }

    private String getWebTokenValue() {
        String cookies = getCombinedCookies();
        if (cookies == null || cookies.isEmpty()) return "";
        for (String part : cookies.split(";")) {
            String t = part.trim();
            if (t.startsWith("webToken=")) {
                return t.substring("webToken=".length()).trim();
            }
        }
        return "";
    }

    private boolean hasValidWebToken() {
        return getWebTokenValue().length() > 20;
    }

    private JSONObject getSavedConfigJson() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String raw = prefs.getString(KEY_CONFIG, "{}");
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private synchronized void mergeSavedConfig(String jsonStr) {
        try {
            JSONObject incoming = new JSONObject(jsonStr);
            JSONObject current = getSavedConfigJson();
            Iterator<String> keys = incoming.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object val = incoming.opt(k);
                if (val != null && !JSONObject.NULL.equals(val)) {
                    String s = String.valueOf(val).trim();
                    if (!s.isEmpty() && !s.equals("0")) {
                        current.put(k, val);
                    }
                }
            }
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putString(KEY_CONFIG, current.toString())
                    .apply();
        } catch (Exception ignored) {}
    }

    private boolean hasStudentId() {
        JSONObject cfg = getSavedConfigJson();
        String sid = cfg.optString("studentID", "");
        return sid.length() > 15;
    }

    private void showLoginView(boolean clearCookies) {
        mainHandler.post(() -> {
            autoSwitchScheduled = false;
            silentRefreshInProgress = false;
            if (silentRefreshTimeoutRunnable != null) {
                mainHandler.removeCallbacks(silentRefreshTimeoutRunnable);
            }
            if (clearCookies) {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().remove(KEY_COOKIES).apply();
                CookieManager.getInstance().removeAllCookies(null);
                CookieManager.getInstance().flush();
            }
            loginContainer.setVisibility(View.VISIBLE);
            appWebView.setVisibility(View.GONE);
            loginWebView.loadUrl(WEBTOP_SITE);
        });
    }

    private void showAppView(boolean forceReloadData) {
        mainHandler.post(() -> {
            CookieManager.getInstance().flush();
            backupCookies();
            loginContainer.setVisibility(View.GONE);
            appWebView.setVisibility(View.VISIBLE);
            if (!appLoaded) {
                appLoaded = true;
                appWebView.loadUrl("file:///android_asset/index.html");
            } else if (forceReloadData) {
                appWebView.evaluateJavascript("window.__onNativeResume && window.__onNativeResume();", null);
            }
        });
    }

    private class SnifferBridge {
        @JavascriptInterface
        public void onCaptured(String jsonStr) {
            mergeSavedConfig(jsonStr);
            backupCookies();
            mainHandler.post(() -> {
                checkSilentRefreshSuccess();
                checkAutoSwitchIfReady();
            });
        }
    }

    private class AppBridge {
        @JavascriptInterface
        public String getConfig() {
            return getSavedConfigJson().toString();
        }

        @JavascriptInterface
        public void saveConfig(String jsonStr) {
            mergeSavedConfig(jsonStr);
        }

        @JavascriptInterface
        public boolean isLoggedIn() {
            return hasValidWebToken() || hasBackedUpCookies();
        }

        @JavascriptInterface
        public void openLogin(boolean clearCookies) {
            showLoginView(clearCookies);
        }

        @JavascriptInterface
        public void silentRefreshSession() {
            startSilentRefresh();
        }

        @JavascriptInterface
        public void updateWidgetData(String jsonStr) {
            try {
                getSharedPreferences(WebtopWidgetProvider.PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putString(WebtopWidgetProvider.KEY_WIDGET_JSON, jsonStr == null ? "" : jsonStr)
                        .apply();
                mainHandler.post(() -> WebtopWidgetProvider.refreshAll(MainActivity.this));
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void apiPost(String callbackId, String endpoint, String bodyJson) {
            executor.execute(() -> {
                JSONObject responseObj = new JSONObject();
                try {
                    String norm = endpoint.startsWith("/") ? endpoint : "/" + endpoint;
                    URL url = new URL(WEBTOP_API_BASE + norm);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Accept", "application/json, text/plain, */*");
                    conn.setRequestProperty("Accept-Encoding", "gzip");
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    conn.setRequestProperty("Language", "he");
                    conn.setRequestProperty("Origin", "https://webtop.smartschool.co.il");
                    conn.setRequestProperty("Referer", "https://webtop.smartschool.co.il/");
                    conn.setRequestProperty("Rememberme", "1");
                    conn.setRequestProperty("User-Agent",
                            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");

                    String cookies = getCombinedCookies();
                    if (!cookies.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookies);
                    }

                    byte[] payloadBytes = (bodyJson == null ? "{}" : bodyJson).getBytes(StandardCharsets.UTF_8);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(payloadBytes);
                    }

                    int status = conn.getResponseCode();

                    // Persist any refreshed Set-Cookie headers from Webtop server to stay logged in
                    Map<String, List<String>> headerFields = conn.getHeaderFields();
                    if (headerFields != null) {
                        CookieManager cm = CookieManager.getInstance();
                        boolean updatedCookie = false;
                        for (Map.Entry<String, List<String>> entry : headerFields.entrySet()) {
                            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase("Set-Cookie") && entry.getValue() != null) {
                                for (String cookieHeader : entry.getValue()) {
                                    cm.setCookie("https://webtop.smartschool.co.il/", cookieHeader);
                                    cm.setCookie("https://webtopserver.smartschool.co.il/", cookieHeader);
                                    updatedCookie = true;
                                }
                            }
                        }
                        if (updatedCookie) {
                            cm.flush();
                            backupCookies();
                        }
                    }

                    InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                    String text = "";
                    if (is != null) {
                        String encoding = conn.getContentEncoding();
                        if ("gzip".equalsIgnoreCase(encoding)) {
                            is = new GZIPInputStream(is);
                        }
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                            StringBuilder sb = new StringBuilder();
                            String line;
                            while ((line = br.readLine()) != null) {
                                sb.append(line);
                            }
                            text = sb.toString();
                        }
                    }

                    responseObj.put("ok", status >= 200 && status < 300);
                    responseObj.put("status", status);
                    responseObj.put("text", text);
                } catch (Exception e) {
                    try {
                        responseObj.put("ok", false);
                        responseObj.put("status", 0);
                        responseObj.put("error", e.getMessage() != null ? e.getMessage() : "Network error");
                    } catch (Exception ignored) {}
                }

                final String escaped = JSONObject.quote(responseObj.toString());
                final String cbEscaped = JSONObject.quote(callbackId);
                mainHandler.post(() -> appWebView.evaluateJavascript(
                        "window.__resolveNativeApi && window.__resolveNativeApi(" + cbEscaped + ", " + escaped + ");",
                        null
                ));
            });
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        backupCookies();
        super.onPause();
    }

    @Override
    protected void onStop() {
        CookieManager.getInstance().flush();
        backupCookies();
        super.onStop();
    }

    @Override
    public void onBackPressed() {
        if (loginContainer.getVisibility() == View.VISIBLE) {
            if (loginWebView.canGoBack()) {
                loginWebView.goBack();
                return;
            }
            if (hasValidWebToken() || hasBackedUpCookies()) {
                showAppView(false);
                return;
            }
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (silentRefreshTimeoutRunnable != null) {
            mainHandler.removeCallbacks(silentRefreshTimeoutRunnable);
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
