package com.barzan.videoeditor;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.webkit.JavascriptInterface;

import org.json.JSONException;
import org.json.JSONObject;

/** window.VEApp: what bridge.js calls. Every call does nothing unless the editor's own site is showing. */
public class Bridge {
    private final MainActivity a;
    final Save save;
    final Update update;

    Bridge(MainActivity a) {
        this.a = a;
        save = new Save(a);
        update = new Update(a);
    }

    static long code(PackageInfo i) { return Build.VERSION.SDK_INT >= 28 ? i.getLongVersionCode() : i.versionCode; }

    long build() {
        try { return code(a.getPackageManager().getPackageInfo(a.getPackageName(), 0)); } catch (PackageManager.NameNotFoundException e) { return 0; }
    }

    @JavascriptInterface public String info() {
        try { return new JSONObject().put("build", build()).put("sdk", Build.VERSION.SDK_INT).toString(); } catch (JSONException e) { return "{}"; }
    }

    // a finished file, in pieces
    @JavascriptInterface public String open(String name, String type, double size, boolean share) {
        return a.ours && size >= 0 ? save.open(name, type, (long) size, share) : "{\"error\":\"io\"}";
    }
    @JavascriptInterface public String write(int id, String piece) { return a.ours ? save.write(id, piece) : "gone"; }
    @JavascriptInterface public String done(int id) { return a.ours ? save.done(id) : "{\"error\":\"gone\"}"; }
    @JavascriptInterface public void cancel(int id) { save.cancel(id); }
    @JavascriptInterface public boolean show(int id, String title) { return a.ours && save.show(id, title); }
    @JavascriptInterface public boolean text(String title, String text) { return a.ours && save.text(title, text); }

    // the window
    @JavascriptInterface public void keepOn(boolean on) { a.busy = on; a.keep(on); }
    @JavascriptInterface public void bars(String color, boolean light) {
        if (!a.ours) return;
        try { a.bars(Color.parseColor(color), light); } catch (IllegalArgumentException ignored) { }
    }
    @JavascriptInterface public void lang(String l) {
        if (a.ours && ("ku".equals(l) || "ar".equals(l) || "en".equals(l))) a.getPreferences(Context.MODE_PRIVATE).edit().putString("lang", l).apply();
    }

    // the app's own update
    @JavascriptInterface public String upState() { return update.state().toString(); }
    @JavascriptInterface public void upStart() { if (a.ours) update.start(); }
    @JavascriptInterface public void upStop() { update.stop(); }
    @JavascriptInterface public String upInstall() { return a.ours ? update.install() : "error"; }
}
