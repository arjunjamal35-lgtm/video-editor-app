package com.barzan.videoeditor;

import android.Manifest;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Finished files leave the page in small pieces (bridge.js), so a long 4K video never has to fit in memory:
 * open -> write ... write -> done. A file shows up in the gallery only when it is whole.
 */
class Save {
    static final String FOLDER = "Video Editor";

    private static class One {
        OutputStream out; Uri uri; File file; String type, where; long size, done; boolean share;
    }

    private final MainActivity a;
    private final Map<Integer, One> open = new HashMap<>(), kept = new HashMap<>();
    private int last;

    Save(MainActivity a) { this.a = a; }

    static String clean(String name) {
        String s = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").trim();
        while (s.startsWith(".")) s = s.substring(1);
        if (s.isEmpty()) s = "video";
        if (s.length() > 90) { int i = s.lastIndexOf('.'); String e = i > 0 && s.length() - i < 10 ? s.substring(i) : ""; s = s.substring(0, 80).trim() + e; }
        return s;
    }

    private static String answer(String k, Object v) {
        try { return new JSONObject().put(k, v).toString(); } catch (JSONException e) { return "{}"; }
    }

    /** {"id": n}, or {"error": "space" | "perm" | "io"} ("perm": Android asks now, the answer comes as the event "store") */
    synchronized String open(String name, String type, long size, boolean share) {
        One o = new One();
        o.type = type == null || !type.contains("/") ? Files.type(clean(name)) : type.split(";")[0].trim();
        o.size = size;
        o.share = share;
        name = clean(name);
        try {
            File room = share || Build.VERSION.SDK_INT >= 29 ? a.getCacheDir() : Environment.getExternalStorageDirectory();
            if (room.getUsableSpace() < size + 30L * 1024 * 1024) return answer("error", "space");
            if (share) {
                File d = Files.dir(a, "share");
                File[] old = d.listFiles();
                if (old != null && open.isEmpty()) for (File f : old) f.delete();
                o.file = new File(d, name);
                o.out = new BufferedOutputStream(new FileOutputStream(o.file), 1 << 16);
            } else if (Build.VERSION.SDK_INT >= 29) gallery(o, name);
            else {
                if (a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    a.runOnUiThread(new Runnable() { @Override public void run() { a.requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, MainActivity.STORE); } });
                    return answer("error", "perm");
                }
                File d = new File(Environment.getExternalStoragePublicDirectory(home(o.type)), FOLDER);
                if (!d.isDirectory() && !d.mkdirs()) throw new IOException("folder");
                o.file = free(d, name);
                o.where = d.getParentFile().getName() + "/" + FOLDER;
                o.out = new BufferedOutputStream(new FileOutputStream(o.file), 1 << 16);
            }
        } catch (IOException | RuntimeException e) {
            drop(o);
            return answer("error", "io");
        }
        open.put(++last, o);
        return answer("id", last);
    }

    static String home(String type) {
        return type.startsWith("video/") ? Environment.DIRECTORY_MOVIES : type.startsWith("audio/") ? Environment.DIRECTORY_MUSIC
            : type.startsWith("image/") ? Environment.DIRECTORY_PICTURES : Environment.DIRECTORY_DOWNLOADS;
    }

    private static File free(File d, String name) {
        File f = new File(d, name);
        int i = name.lastIndexOf('.');
        String stem = i > 0 ? name.substring(0, i) : name, end = i > 0 ? name.substring(i) : "";
        for (int n = 1; f.exists(); n++) f = new File(d, stem + " (" + n + ")" + end);
        return f;
    }

    private void gallery(One o, String name) throws IOException {
        String v = MediaStore.VOLUME_EXTERNAL_PRIMARY, h = home(o.type);
        Uri box = h.equals(Environment.DIRECTORY_MOVIES) ? MediaStore.Video.Media.getContentUri(v)
            : h.equals(Environment.DIRECTORY_MUSIC) ? MediaStore.Audio.Media.getContentUri(v)
            : h.equals(Environment.DIRECTORY_PICTURES) ? MediaStore.Images.Media.getContentUri(v) : MediaStore.Downloads.getContentUri(v);
        ContentResolver r = a.getContentResolver();
        try { o.uri = r.insert(box, row(name, o.type, h)); } catch (IllegalArgumentException e) { o.uri = null; }
        if (o.uri == null) { // a type the gallery doesn't take: the Downloads folder takes anything
            h = Environment.DIRECTORY_DOWNLOADS;
            o.uri = r.insert(MediaStore.Downloads.getContentUri(v), row(name, o.type, h));
        }
        if (o.uri == null) throw new IOException("insert");
        o.where = h + "/" + FOLDER;
        OutputStream s = r.openOutputStream(o.uri, "w");
        if (s == null) throw new IOException("open");
        o.out = new BufferedOutputStream(s, 1 << 16);
    }

    private static ContentValues row(String name, String type, String home) {
        ContentValues c = new ContentValues();
        c.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        c.put(MediaStore.MediaColumns.MIME_TYPE, type);
        c.put(MediaStore.MediaColumns.RELATIVE_PATH, home + "/" + FOLDER);
        c.put(MediaStore.MediaColumns.IS_PENDING, 1);
        return c;
    }

    /** "" or the fault; after a fault the unfinished file is gone */
    synchronized String write(int id, String piece) {
        One o = open.get(id);
        if (o == null) return "gone";
        try {
            byte[] b = Base64.decode(piece, Base64.DEFAULT);
            o.out.write(b);
            o.done += b.length;
            return "";
        } catch (IOException | RuntimeException e) {
            boolean space = String.valueOf(e.getMessage()).contains("ENOSPC");
            cancel(id);
            return space ? "space" : "io";
        }
    }

    /** {"where": "Movies/Video Editor"} or {"error": ...} */
    synchronized String done(int id) {
        final One o = open.remove(id);
        if (o == null) return answer("error", "gone");
        try {
            o.out.close();
            o.out = null;
            if (o.done != o.size) throw new IOException("size");
            if (o.uri != null) {
                ContentValues c = new ContentValues();
                c.put(MediaStore.MediaColumns.IS_PENDING, 0);
                a.getContentResolver().update(o.uri, c, null, null);
            } else if (!o.share) {
                MediaScannerConnection.scanFile(a, new String[] { o.file.getPath() }, new String[] { o.type },
                    new MediaScannerConnection.OnScanCompletedListener() { @Override public void onScanCompleted(String p, Uri u) { o.uri = u; } });
            }
        } catch (IOException | RuntimeException e) {
            boolean space = String.valueOf(e.getMessage()).contains("ENOSPC");
            drop(o);
            return answer("error", space ? "space" : "io");
        }
        kept.clear();
        kept.put(id, o);
        return answer("where", o.where == null ? "" : o.where);
    }

    private void drop(One o) {
        try { if (o.out != null) o.out.close(); } catch (IOException ignored) { }
        try { if (o.uri != null) a.getContentResolver().delete(o.uri, null, null); else if (o.file != null) o.file.delete(); } catch (RuntimeException ignored) { }
    }

    synchronized void cancel(int id) { One o = open.remove(id); if (o != null) drop(o); }
    synchronized void cancelAll() { for (One o : open.values()) drop(o); open.clear(); }

    /** opens the share window for a file written with share = true, or the player for a saved one */
    synchronized boolean show(int id, String title) {
        One o = kept.get(id);
        if (o == null) return false;
        Uri u = o.share ? Files.uri(o.file) : o.uri;
        if (u == null) return false;
        Intent i;
        if (o.share) {
            i = new Intent(Intent.ACTION_SEND).setType(o.type).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri("", u));
            i = Intent.createChooser(i, title);
        } else i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, o.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return start(i);
    }

    boolean text(String title, String text) {
        return start(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title));
    }

    private boolean start(Intent i) {
        try { a.startActivity(i); return true; } catch (RuntimeException e) { return false; }
    }
}
