package com.iamzz.picklewatch.phone;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Read-only provider restricted to generated TCX and ZIP files. */
public final class TcxExportProvider extends ContentProvider {
    static final String AUTHORITY = "com.iamzz.picklewatch.phone.tcx";
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return resolve(uri) == null ? null : "zip".equals(uri.getPathSegments().get(0)) ? "application/zip" : com.iamzz.picklewatch.phone.core.TcxFileContract.MIME_TYPE; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("read only");
        File file = resolve(uri);
        if (file == null || !file.isFile()) throw new FileNotFoundException("file missing");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        File file = resolve(uri); if (file == null || !file.isFile()) return null;
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1); MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(file.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
            else row.add(null);
        }
        return cursor;
    }

    private File resolve(Uri uri) {
        if (getContext() == null || uri == null || !"content".equals(uri.getScheme())
                || !AUTHORITY.equals(uri.getAuthority())) return null;
        java.util.List<String> segments = uri.getPathSegments();
        if (segments.size() != 2) return null;
        boolean archive = "zip".equals(segments.get(0));
        if (archive) {
            if (!segments.get(1).matches("PickleWatch-[0-9a-f-]{36}[.]zip")) return null;
        } else if (!"tcx".equals(segments.get(0))
                || !segments.get(1).matches("[A-Za-z0-9][A-Za-z0-9._-]{0,80}[.]tcx")) return null;
        try {
            File root = new File(getContext().getCacheDir(), archive ? "zip_exports" : "tcx_exports").getCanonicalFile();
            File candidate = new File(root, segments.get(1)).getCanonicalFile();
            return root.equals(candidate.getParentFile()) ? candidate : null;
        } catch (IOException exception) { return null; }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}