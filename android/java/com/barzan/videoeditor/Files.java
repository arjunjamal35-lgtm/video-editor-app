package com.barzan.videoeditor;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

/** Hands one file (a video being shared, or the downloaded update) to the app Android opens for it. Read only. */
public class Files extends ContentProvider {
    static final String AUTHORITY = "com.barzan.videoeditor.files";
    static final String APK = "application/vnd.android.package-archive";

    static File dir(Context c, String kind) {
        File d = new File(c.getCacheDir(), kind);
        d.mkdirs();
        return d;
    }

    /** f must lie in dir("share") or dir("update") */
    static Uri uri(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(f.getParentFile().getName()).appendPath(f.getName()).build();
    }

    private File find(Uri u) throws FileNotFoundException {
        List<String> p = u.getPathSegments();
        if (p.size() != 2 || !(p.get(0).equals("share") || p.get(0).equals("update"))) throw new FileNotFoundException();
        File d = dir(getContext(), p.get(0)), f = new File(d, p.get(1));
        try {
            if (!f.getCanonicalFile().getParentFile().equals(d.getCanonicalFile()) || !f.isFile()) throw new FileNotFoundException();
        } catch (IOException e) { throw new FileNotFoundException(); }
        return f;
    }

    static String type(String name) {
        int i = name.lastIndexOf('.');
        String e = i < 0 ? "" : name.substring(i + 1).toLowerCase(java.util.Locale.ROOT);
        if (e.equals("apk")) return APK;
        String t = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
        return t == null ? "application/octet-stream" : t;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return type(String.valueOf(u.getLastPathSegment())); }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(find(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri u, String[] want, String sel, String[] args, String sort) {
        String[] cols = want == null ? new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE } : want;
        MatrixCursor c = new MatrixCursor(cols, 1);
        try {
            File f = find(u);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++)
                row[i] = OpenableColumns.DISPLAY_NAME.equals(cols[i]) ? f.getName() : OpenableColumns.SIZE.equals(cols[i]) ? (Object) f.length() : null;
            c.addRow(row);
        } catch (FileNotFoundException ignored) { }
        return c;
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
