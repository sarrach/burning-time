package io.github.sarrach.burningtime;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.provider.Settings;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    static volatile boolean visible = false;
    static volatile MainActivity current;

    static final String DOWNLOAD = "https://github.com/sarrach/burning-time/releases/latest/download/burning-time.apk";
    /** Drawing the pictures takes a moment, so it stays off the thread the page runs on. */
    private static final ExecutorService draw = Executors.newSingleThreadExecutor();

    private WebView web;
    private String geoOrigin;
    private GeolocationPermissions.Callback geoCallback;
    private boolean askedNotify = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        current = this;
        shortcut(getIntent());
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(true);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath() == null ? "" : u.getPath().replaceFirst("^/+", "");
                if (path.isEmpty()) path = "index.html";
                try {
                    InputStream in = getAssets().open(path);
                    return new WebResourceResponse(mime(path), path.endsWith(".png") ? null : "utf-8", in);
                } catch (Exception e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                            new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    cb.invoke(origin, true, false);
                } else {
                    geoOrigin = origin;
                    geoCallback = cb;
                    requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
                }
            }
        });

        web.loadUrl("https://" + HOST + "/index.html");
    }

    /** Long-press shortcuts arrive as burningtime://light/<units>. */
    private void shortcut(Intent i) {
        Uri u = i == null ? null : i.getData();
        if (u == null || !"burningtime".equals(u.getScheme())) return;
        try { Fire.light(this, Integer.parseInt(u.getLastPathSegment())); } catch (Exception e) { /* ignore a bad link */ }
        i.setData(null);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        shortcut(i);
        pull();
    }

    /** Ask the page to pick up a change made outside it. */
    void pull() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) web.evaluateJavascript("window.fromNative&&window.fromNative()", null);
            }
        });
    }

    private void askQuiet() {
        final android.content.SharedPreferences p = getSharedPreferences("fire", MODE_PRIVATE);
        if (p.getBoolean("askedQuiet", false) || !p.getBoolean("quietOn", true) || Fire.quietAllowed(this)) return;
        p.edit().putBoolean("askedQuiet", true).apply();
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Quiet while burning?")
                .setMessage("Burning Time can turn on Do Not Disturb while a fire burns and put it back when the fire is out. Android needs you to allow this once.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Open settings", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        openQuietAccess();
                    }
                })
                .show();
    }

    private void openQuietAccess() {
        try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); } catch (Exception e) { /* no such screen */ }
    }

    /** Back closes the settings screen first, then the app. */
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("!!(window.onBack&&window.onBack())", handled -> {
            if (!"true".equals(handled)) super.onBackPressed();
        });
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        if (p.endsWith(".webmanifest") || p.endsWith(".json")) return "application/json";
        return "text/plain";
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == 1 && geoCallback != null) {
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            geoCallback.invoke(geoOrigin, ok, false);
            geoCallback = null;
        }
        if (code == 2) { Fire.sync(this); askQuiet(); }
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        web.onResume();
        Fire.clearEnd(this);
        Fire.sync(this);
        pull();
    }

    @Override
    protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        visible = false;
        web.onPause();
        super.onPause();
    }

    private class Bridge {
        @JavascriptInterface
        public String get() {
            return Fire.json(MainActivity.this);
        }

        @JavascriptInterface
        public int version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
        }

        /** Hands the newest build to the browser, which downloads it. */
        @JavascriptInterface
        public void update() {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD))); } catch (Exception e) { /* no browser */ }
            });
        }

        @JavascriptInterface
        public boolean quietAllowed() {
            return Fire.quietAllowed(MainActivity.this);
        }

        @JavascriptInterface
        public void allowQuiet() {
            runOnUiThread(() -> openQuietAccess());
        }

        @JavascriptInterface
        public void state(String json) {
            try {
                JSONObject o = new JSONObject(json);
                Fire.saveSettings(MainActivity.this, o);
                final String st = o.optString("st", "set");
                if (!Fire.save(MainActivity.this, st, o.optLong("startAt", 0), o.optLong("endAt", 0), o.optString("slots", ""),
                        o.optLong("log", Fire.LOG), o.optInt("units", 0), o.optInt("nrev", 0))) return;
                final Context app = getApplicationContext();
                draw.execute(() -> Fire.sync(app));
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if ("burning".equals(st)) {
                            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                            if (!askedNotify && Build.VERSION.SDK_INT >= 33
                                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                askedNotify = true;
                                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
                            } else {
                                askQuiet();
                            }
                        } else {
                            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        }
                    }
                });
            } catch (Exception e) {
                // A bad message from the page must never crash the app.
            }
        }
    }
}
