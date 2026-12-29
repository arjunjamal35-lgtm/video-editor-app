package com.barzan.videoeditor;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * The app updates itself (the same way as in Kurd Nakhsha): it asks this app's own releases on GitHub for the newest
 * build, downloads the APK here (the page shows the bar), then opens Android's "update this app?" window. Android installs
 * it only when it is signed with the same key as this app.
 *
 * state: none | new | downloading | ready | error (net, space, file)
 */
class Update {
    static final long MAX = 200L * 1024 * 1024, AGAIN = 3L * 3600 * 1000;

    private final MainActivity a;
    private final Object lock = new Object();
    private Thread worker, asking;
    private volatile boolean stop;
    private volatile String state = "none", error = "";
    private volatile long done, total, build;
    private volatile JSONObject news;
    private long asked = -AGAIN;
    private boolean allow; // Android's "allow this app" page was opened

    Update(MainActivity a) { this.a = a; }

    static String feed() { return "https://github.com/" + Repo.NAME + "/releases/latest/download/app.json"; }
    static String apk(long build) { return "https://github.com/" + Repo.NAME + "/releases/download/app-" + build + "/Video-Editor.apk"; }

    private File file() { return new File(Files.dir(a, "update"), "Video-Editor.apk"); }

    JSONObject state() {
        JSONObject r = new JSONObject();
        try {
            r.put("state", state).put("error", error).put("done", done).put("total", total).put("build", build).put("allow", allow);
            if (news != null && news.optJSONObject("notes") != null) r.put("notes", news.optJSONObject("notes"));
        } catch (JSONException ignored) { }
        return r;
    }

    private void tell() { a.event("update", state()); }
    private void set(String s, String e) { state = s; error = e; tell(); }

    // ---------- is there a newer one? ----------
    void check(boolean force) {
        synchronized (lock) {
            if (worker != null || asking != null) { tell(); return; }
            long now = SystemClock.elapsedRealtime();
            if (!force && now - asked < AGAIN) { tell(); return; }
            asked = now;
            asking = new Thread("ve-check") {
                @Override public void run() {
                    try { ask(); } catch (IOException | JSONException | RuntimeException e) { asked = -AGAIN; }
                    synchronized (lock) { asking = null; }
                }
            };
            asking.start();
        }
    }

    private void ask() throws IOException, JSONException {
        HttpURLConnection c = connect(feed());
        try {
            if (c.getResponseCode() != 200) throw new IOException("http");
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[4096];
                for (int n; (n = in.read(buf)) > 0 && o.size() < 65536; ) o.write(buf, 0, n);
            }
            JSONObject j = new JSONObject(o.toString("UTF-8"));
            long b = j.getLong("build");
            synchronized (lock) {
                if (worker != null) return;
                if (b <= mine()) { file().delete(); news = null; build = 0; set("none", ""); return; }
                news = j;
                build = b;
                // the whole file may still be here from before (Android closes the app when "allow this app" is switched on)
                set(good(file(), j) ? "ready" : "new", "");
            }
        } finally { c.disconnect(); }
    }

    private long mine() {
        try { return Bridge.code(a.getPackageManager().getPackageInfo(a.getPackageName(), 0)); } catch (PackageManager.NameNotFoundException e) { return Long.MAX_VALUE; }
    }

    // ---------- the download ----------
    void start() {
        synchronized (lock) {
            if (worker != null || news == null || "ready".equals(state)) { tell(); return; }
            stop = false;
            done = 0;
            total = news.optLong("size");
            final JSONObject j = news;
            worker = new Thread("ve-update") { @Override public void run() { download(j); } };
            worker.start();
            set("downloading", "");
        }
    }

    void stop() { stop = true; Thread t = worker; if (t != null) t.interrupt(); }

    private void download(JSONObject j) {
        File out = file(), part = new File(out.getPath() + ".part");
        String end = "error", err = "net";
        try {
            out.delete();
            part.delete();
            String[] tag = new String[1];
            for (int tries = 0; ; ) {
                long before = part.length();
                try { fetch(apk(j.getLong("build")), part, tag); break; } catch (IOException e) {
                    if (stop) throw e;
                    String m = String.valueOf(e.getMessage());
                    if (m.startsWith("http 4") || m.equals("space") || m.equals("size")) throw e;
                    if (part.length() > before) tries = 0; // it moved on: the connection is only weak
                    if (++tries > 5) throw e;
                    Thread.sleep(1500L * tries); // then go on from where it stopped
                }
            }
            if (good(part, j) && part.renameTo(out)) { end = "ready"; err = ""; } else { part.delete(); err = "file"; }
        } catch (InterruptedException | IOException | JSONException | RuntimeException e) {
            part.delete();
            if (stop) { end = "new"; err = ""; }
            else if ("space".equals(e.getMessage())) err = "space";
        }
        synchronized (lock) { worker = null; set(end, err); }
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "VideoEditor-Android");
        c.setRequestProperty("Accept-Encoding", "identity");
        return c;
    }

    private void fetch(String url, File part, String[] tag) throws IOException {
        long have = part.length();
        HttpURLConnection c = connect(url);
        try {
            if (have > 0 && tag[0] != null) { // go on, but only in the same file
                c.setRequestProperty("Range", "bytes=" + have + "-");
                c.setRequestProperty("If-Range", tag[0]);
            }
            int code = c.getResponseCode();
            if (code != 200 && code != 206) throw new IOException("http " + code);
            boolean append = code == 206;
            if (!append) have = 0;
            String t = c.getHeaderField("ETag");
            tag[0] = t != null && t.startsWith("\"") ? t : null;
            long len = -1;
            try { len = Long.parseLong(String.valueOf(c.getHeaderField("Content-Length"))); } catch (NumberFormatException ignored) { }
            long all = len > 0 ? have + len : 0;
            if (all > MAX) throw new IOException("size");
            if (part.getParentFile().getUsableSpace() < all - have + 20L * 1024 * 1024) throw new IOException("space");
            if (all > 0) total = all;
            done = have;
            long last = SystemClock.elapsedRealtime();
            try (InputStream in = new BufferedInputStream(c.getInputStream(), 1 << 16); FileOutputStream o = new FileOutputStream(part, append)) {
                byte[] buf = new byte[1 << 15];
                for (int n; (n = in.read(buf)) > 0; ) {
                    if (stop) throw new IOException("stopped");
                    o.write(buf, 0, n);
                    have += n;
                    done = have;
                    if (have > MAX) throw new IOException("size");
                    long now = SystemClock.elapsedRealtime();
                    if (now - last > 200) { last = now; tell(); }
                }
            }
            if (all > 0 && have < all) throw new IOException("cut");
        } finally { c.disconnect(); }
    }

    /** the whole file, of this app, newer than the installed one and signed with the same key */
    private boolean good(File f, JSONObject j) {
        if (!f.isFile()) return false;
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) d.update(buf, 0, n);
            }
            StringBuilder h = new StringBuilder();
            for (byte b : d.digest()) h.append(String.format("%02x", b));
            if (!h.toString().equalsIgnoreCase(j.optString("sha256"))) return false;
            PackageManager pm = a.getPackageManager();
            int want = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo n = pm.getPackageArchiveInfo(f.getPath(), want), me = pm.getPackageInfo(a.getPackageName(), want);
            if (n == null || !a.getPackageName().equals(n.packageName) || Bridge.code(n) <= Bridge.code(me)) return false;
            Set<Signature> x = keys(n), y = keys(me);
            return x.isEmpty() || y.isEmpty() || x.equals(y); // some phones don't tell the key of a file: Android checks it itself
        } catch (Exception e) { return false; }
    }

    private static Set<Signature> keys(PackageInfo i) {
        Signature[] s = Build.VERSION.SDK_INT < 28 ? i.signatures : i.signingInfo == null ? null : i.signingInfo.getApkContentsSigners();
        return s == null ? new HashSet<>() : new HashSet<>(Arrays.asList(s));
    }

    // ---------- Android's install window ----------
    /** "opened", "allow" (Android's page for allowing this app was opened) or "error" */
    String install() {
        File f = file();
        if (!"ready".equals(state) || !f.isFile()) { asked = -AGAIN; set(news == null ? "none" : "new", ""); return "error"; }
        try {
            if (!a.getPackageManager().canRequestPackageInstalls()) {
                allow = true;
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
                tell();
                return "allow";
            }
            allow = false;
            a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Files.uri(f), Files.APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
            return "opened";
        } catch (RuntimeException e) { return "error"; }
    }

    /** the app is on screen again */
    void resumed() {
        if (allow && "ready".equals(state) && a.getPackageManager().canRequestPackageInstalls()) install();
        else check(false);
    }
}
