package com.barzan.videoeditor;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Video Editor for Android: the site barzan-editor.vercel.app in its own window. The site is the app (new versions of it
 * arrive by themselves, and it opens without internet after the first time); this shell adds what a page can't do alone
 * inside an app: choosing files, the microphone, saving to the gallery, sharing, keeping the screen on, its own update.
 */
public class MainActivity extends Activity {
    static final String HOST = "barzan-editor.vercel.app", SITE = "https://" + HOST + "/";
    /** the oldest Chrome engine that has everything the editor writes files with */
    static final int ENGINE = 109;
    static final int PICK = 1, MIC = 2, STORE = 3;
    static final int GROUND = 0xFF17181B;

    private FrameLayout root;
    private WebView web;
    private LinearLayout cover;
    private View full;
    private WebChromeClient.CustomViewCallback fullDone;
    private ValueCallback<Uri[]> chooser;
    private PermissionRequest mic;
    private boolean failed, shown;
    private String script = "";
    private Bridge bridge;
    private ConnectivityManager.NetworkCallback net;
    volatile boolean ours, busy; // busy: a video is being made or a voice recorded: the page keeps working off screen

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        script = asset("bridge.js");
        bridge = new Bridge(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(GROUND);
        setContentView(root);
        makeWeb();
        int v = engine();
        if (v > 0 && v < ENGINE) { cover(2); return; }
        cover(0);
        web.loadUrl(SITE);
        try {
            net = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { runOnUiThread(new Runnable() { @Override public void run() { if (failed) load(); } }); }
            };
            ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(net);
        } catch (RuntimeException e) { net = null; }
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            return o.toString("UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    /** major version of the engine that shows the page, 0 when it can't be told */
    static int major(String version) {
        try { return Integer.parseInt(version.split("\\.")[0]); } catch (RuntimeException e) { return 0; }
    }

    private int engine() {
        try {
            PackageInfo i = WebView.getCurrentWebViewPackage();
            return i == null ? 0 : major(i.versionName);
        } catch (RuntimeException e) { return 0; }
    }

    static boolean site(String url) {
        if (url == null) return false;
        Uri u = Uri.parse(url);
        return "https".equals(u.getScheme()) && HOST.equals(u.getHost()) && u.getPort() == -1 && u.getUserInfo() == null;
    }

    /** the editor itself; the download page belongs in a browser */
    static boolean inside(String url) {
        if (!site(url)) return false;
        String p = Uri.parse(url).getPath();
        return p == null || !(p.startsWith("/download") || p.endsWith(".apk"));
    }

    // ---------- the page ----------
    private void makeWeb() {
        web = new WebView(this);
        web.setBackgroundColor(GROUND);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportZoom(false);
        s.setTextZoom(100);
        s.setUserAgentString(s.getUserAgentString() + " VideoEditorApp/" + bridge.build());
        web.addJavascriptInterface(bridge, "VEApp");
        web.setWebViewClient(new Page());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener(new android.webkit.DownloadListener() {
            @Override public void onDownloadStart(String url, String agent, String disposition, String type, long length) { outside(Uri.parse(url)); }
        });
        root.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    private void load() {
        failed = false;
        cover(0);
        web.loadUrl(SITE);
    }

    void js(final String code) {
        runOnUiThread(new Runnable() { @Override public void run() { if (web != null && ours) web.evaluateJavascript(code, null); } });
    }

    /** window.__ve.on(kind, data) in bridge.js */
    void event(String kind, JSONObject data) {
        js("window.__ve&&__ve.on(" + JSONObject.quote(kind) + "," + data + ")");
    }

    private void outside(Uri u) {
        String s = u.getScheme();
        if (!("https".equals(s) || "http".equals(s) || "mailto".equals(s) || "tel".equals(s))) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException ignored) { }
    }

    private class Page extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            if (!r.isForMainFrame()) return !site(r.getUrl().toString());
            if (inside(r.getUrl().toString())) return false;
            outside(r.getUrl());
            return true;
        }

        @Override
        public void onPageStarted(WebView v, String url, Bitmap icon) {
            bridge.save.cancelAll(); // a new page: whatever the old one was in the middle of is over
            bridge.keepOn(false);
            ours = site(url);
            if (ours) v.evaluateJavascript(script, null);
        }

        @Override
        public void onPageCommitVisible(WebView v, String url) {
            if (ours && !failed) { shown = true; cover(-1); }
        }

        @Override
        public void onPageFinished(WebView v, String url) {
            if (!ours) return;
            v.evaluateJavascript(script, null); // does nothing when it is there already
            if (!failed) { shown = true; cover(-1); bridge.update.check(false); }
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame()) { failed = true; cover(1); }
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            // Android took the page's memory away (a very large project): open it again, the project is saved
            if (v != web) return true;
            boolean seen = shown;
            closeFull();
            bridge.keepOn(false);
            bridge.save.cancelAll();
            if (chooser != null) { chooser.onReceiveValue(null); chooser = null; }
            ours = false;
            root.removeView(web);
            web.destroy();
            makeWeb();
            load();
            if (seen) Toast.makeText(MainActivity.this, word(5), Toast.LENGTH_LONG).show();
            return true;
        }
    }

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (chooser != null) chooser.onReceiveValue(null);
            chooser = cb;
            boolean many = p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
            for (Intent i : picks(p.getAcceptTypes(), many)) {
                try { startActivityForResult(i, PICK); return true; } catch (ActivityNotFoundException | SecurityException ignored) { }
            }
            chooser = null;
            cb.onReceiveValue(null);
            return true;
        }

        @Override
        public void onPermissionRequest(PermissionRequest r) {
            boolean sound = false;
            for (String x : r.getResources()) sound |= PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x);
            if (!sound || !site(r.getOrigin().toString())) { r.deny(); return; }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { allowMic(r); return; }
            if (mic != null) mic.deny();
            mic = r;
            requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, MIC);
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest r) { if (mic == r) mic = null; }

        @Override
        public void onShowCustomView(View v, CustomViewCallback cb) {
            if (full != null) { cb.onCustomViewHidden(); return; }
            full = v;
            fullDone = cb;
            v.setBackgroundColor(Color.BLACK);
            root.addView(v, new FrameLayout.LayoutParams(-1, -1));
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }

        @Override
        public void onHideCustomView() { closeFull(); }
    }

    private void closeFull() {
        if (full == null) return;
        root.removeView(full);
        full = null;
        root.setSystemUiVisibility(0);
        WebChromeClient.CustomViewCallback cb = fullDone;
        fullDone = null;
        if (cb != null) cb.onCustomViewHidden();
    }

    private static void allowMic(PermissionRequest r) { r.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE }); }

    // ---------- choosing files ----------
    /** what to open for accept="...", best first */
    static List<Intent> picks(String[] accept, boolean many) {
        Set<String> t = new LinkedHashSet<>();
        for (String a : accept == null ? new String[0] : accept)
            for (String x : a.split(",")) { x = x.trim().toLowerCase(java.util.Locale.ROOT); if (!x.isEmpty()) t.add(x); }
        boolean any = t.isEmpty(), pictures = !t.isEmpty();
        for (String x : t) {
            if (!x.contains("/")) any = true; // ".srt" and the like: many phones don't know such a type and would grey the file out
            if (!x.startsWith("video/") && !x.startsWith("image/")) pictures = false;
        }
        String[] types = t.toArray(new String[0]);
        List<Intent> l = new ArrayList<>();
        if (pictures && Build.VERSION.SDK_INT >= 33) {
            Intent i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            boolean v = false, m = false;
            for (String x : types) { v |= x.startsWith("video/"); m |= x.startsWith("image/"); }
            if (!(v && m)) i.setType(v ? "video/*" : "image/*");
            if (many) i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit());
            l.add(i);
        }
        for (String action : new String[] { Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT }) {
            Intent i = new Intent(action).addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(any || types.length != 1 ? "*/*" : types[0]);
            if (!any && types.length > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types);
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many);
            l.add(i);
        }
        return l;
    }

    static Uri[] chosen(int result, Intent data) {
        if (result != RESULT_OK || data == null) return null;
        List<Uri> l = new ArrayList<>();
        ClipData c = data.getClipData();
        if (c != null) for (int i = 0; i < c.getItemCount(); i++) { Uri u = c.getItemAt(i).getUri(); if (u != null) l.add(u); }
        if (l.isEmpty() && data.getData() != null) l.add(data.getData());
        // only files another app hands over: never a path, so a page can't be given this app's own files
        for (Uri u : l) if (!"content".equals(u.getScheme()) || Files.AUTHORITY.equals(u.getAuthority())) return null;
        return l.isEmpty() ? null : l.toArray(new Uri[0]);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PICK || chooser == null) return;
        ValueCallback<Uri[]> cb = chooser;
        chooser = null;
        cb.onReceiveValue(chosen(result, data));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (code == MIC && mic != null) {
            PermissionRequest r = mic;
            mic = null;
            if (ok) allowMic(r); else r.deny();
        } else if (code == STORE) {
            try { event("store", new JSONObject().put("ok", ok)); } catch (org.json.JSONException ignored) { }
        }
    }

    // ---------- back, pause, end ----------
    @Override
    public void onBackPressed() {
        if (full != null) { closeFull(); return; }
        if (web == null || !ours || failed || !shown) { moveTaskToBack(true); return; }
        final boolean[] done = { false };
        // the page says what "back" means now: step back in it, handled already, or leave
        web.evaluateJavascript("window.__ve?__ve.back():'exit'", new ValueCallback<String>() {
            @Override public void onReceiveValue(String r) {
                if (done[0] || web == null) return;
                done[0] = true;
                if ("\"page\"".equals(r) && web.canGoBack()) web.goBack();
                else if (!"\"done\"".equals(r)) moveTaskToBack(true);
            }
        });
        root.postDelayed(new Runnable() { @Override public void run() { if (!done[0]) { done[0] = true; moveTaskToBack(true); } } }, 1500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null && !busy) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (shown) bridge.update.resumed();
    }

    @Override
    protected void onDestroy() {
        if (net != null) try { ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(net); } catch (RuntimeException ignored) { }
        bridge.save.cancelAll();
        ours = false;
        if (web != null) { root.removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); }

    // ---------- what the page asks of the window ----------
    void keep(final boolean on) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        });
    }

    void bars(final int color, final boolean light) {
        runOnUiThread(new Runnable() { @Override public void run() {
            Window w = getWindow();
            w.setStatusBarColor(color);
            w.setNavigationBarColor(color);
            root.setBackgroundColor(color);
            View d = w.getDecorView();
            int f = d.getSystemUiVisibility(), l = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            d.setSystemUiVisibility(light ? f | l : f & ~l);
        } });
    }

    // ---------- the screen over the page: 0 opening, 1 no internet, 2 engine too old, -1 none ----------
    private static final String[][] WORDS = {
        { "ئینتەرنێت نییە", "لا يوجد إنترنت", "No internet" },
        { "جاری یەکەم ئەپەکە ئینتەرنێتی دەوێت. دوای ئەوە بێ ئینتەرنێتیش دەکرێتەوە.", "يحتاج التطبيق إلى الإنترنت أول مرة، وبعدها يفتح بدونه.", "The app needs the internet the first time. After that it opens without it." },
        { "دووبارە هەوڵ بدەرەوە", "حاول مجدداً", "Try again" },
        { "بەشێکی مۆبایلەکەت کۆنە", "جزء من هاتفك قديم", "A part of your phone is out of date" },
        { "«Android System WebView» لە Play Store نوێ بکەرەوە، پاشان ئەپەکە دووبارە بکەرەوە.", "حدّث «Android System WebView» من متجر Play ثم افتح التطبيق مجدداً.", "Update “Android System WebView” in the Play Store, then open the app again." },
        { "یادگەی مۆبایلەکە پڕ بوو، ئەپەکە دووبارە کرایەوە. پڕۆژەکەت هەڵگیراوە.", "امتلأت ذاكرة الهاتف فأُعيد فتح التطبيق. مشروعك محفوظ.", "The phone ran out of memory, so the app opened again. Your project is saved." },
        { "نوێکردنەوە لە Play Store", "التحديث من متجر Play", "Update in the Play Store" },
        { "بە هەر حاڵ بیکەرەوە", "افتح على أي حال", "Open anyway" },
    };

    String word(int i) {
        String l = getPreferences(MODE_PRIVATE).getString("lang", "");
        if (l.isEmpty()) l = "ar".equals(java.util.Locale.getDefault().getLanguage()) ? "ar" : "ku";
        return WORDS[i]["ar".equals(l) ? 1 : "en".equals(l) ? 2 : 0];
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.25f);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(10), 0, 0);
        return t;
    }

    private void button(String s, boolean main, final Runnable on) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(main ? 0xFF2A1206 : 0xFFF5F2ED);
        GradientDrawable g = new GradientDrawable();
        g.setColor(main ? 0xFFFFC54D : 0xFF2B2E34);
        g.setCornerRadius(dp(16));
        b.setBackground(g);
        b.setStateListAnimator(null);
        b.setPadding(dp(26), dp(13), dp(26), dp(13));
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { on.run(); } });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.topMargin = dp(main ? 26 : 12);
        cover.addView(b, p);
    }

    private void cover(int kind) {
        if (cover != null) { root.removeView(cover); cover = null; }
        if (kind < 0) return;
        cover = new LinearLayout(this);
        cover.setOrientation(LinearLayout.VERTICAL);
        cover.setGravity(Gravity.CENTER);
        cover.setBackgroundColor(GROUND);
        cover.setClickable(true);
        cover.setPadding(dp(32), dp(24), dp(32), dp(24));
        Runnable again = new Runnable() { @Override public void run() { load(); } };
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(getDrawable(R.drawable.logo));
        cover.addView(logo, new LinearLayout.LayoutParams(dp(96), dp(96)));
        if (kind == 0) {
            ProgressBar p = new ProgressBar(this);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(dp(34), dp(34));
            l.topMargin = dp(28);
            cover.addView(p, l);
        } else if (kind == 1) {
            cover.addView(text(word(0), 22, 0xFFF5F2ED, true));
            cover.addView(text(word(1), 16, 0xFFA7ABB4, false));
            button(word(2), true, again);
        } else {
            cover.addView(text(word(3), 22, 0xFFF5F2ED, true));
            cover.addView(text(word(4), 16, 0xFFA7ABB4, false));
            button(word(6), true, new Runnable() { @Override public void run() {
                PackageInfo i = WebView.getCurrentWebViewPackage();
                outside(Uri.parse("https://play.google.com/store/apps/details?id=" + (i == null ? "com.google.android.webview" : i.packageName)));
            } });
            button(word(7), false, again);
        }
        root.addView(cover, new FrameLayout.LayoutParams(-1, -1));
    }
}
