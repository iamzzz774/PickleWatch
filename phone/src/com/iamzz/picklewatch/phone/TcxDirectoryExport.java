package com.iamzz.picklewatch.phone;
import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import com.iamzz.picklewatch.phone.core.TcxFileContract;
import com.iamzz.picklewatch.phone.core.TcxSaveTransaction;
import java.io.*;
import java.util.*;

/** Scoped, one-shot tree permission; no broad storage or persistent grants. */
final class TcxDirectoryExport {
    private final ContentResolver resolver;
    TcxDirectoryExport(ContentResolver resolver) { this.resolver = resolver; }
    static String displayName(ContentResolver resolver, Uri uri) throws IOException {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c == null || !c.moveToFirst() || c.isNull(0)) throw new IOException("无法读取文件名");
            return c.getString(0);
        }
    }
    String save(final Uri tree, String name, byte[] bytes) throws IOException {
        final Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        return TcxSaveTransaction.save(new TcxSaveTransaction.Provider() {
            private Uri uri(String id) { return Uri.parse(id); }
            public Map<String,String> children() throws IOException {
                Map<String,String> result = new HashMap<String,String>();
                Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                try (Cursor c = resolver.query(children, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c == null) throw new IOException("无法检查目录碰撞，拒绝创建");
                    while (c.moveToNext()) {
                        if (c.isNull(0) || c.isNull(1)) throw new IOException("目录元数据不完整");
                        result.put(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString(), c.getString(1));
                    }
                }
                return result;
            }
            public String create(String name) throws IOException {
                Uri created = DocumentsContract.createDocument(resolver, parent, TcxFileContract.CREATE_MIME_TYPE, name);
                return created == null ? null : DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getDocumentId(created)).toString();
            }
            public String name(String id) throws IOException { return displayName(resolver, uri(id)); }
            public String rename(String id, String name) throws IOException {
                Uri renamed = DocumentsContract.renameDocument(resolver, uri(id), name);
                return renamed == null ? null : DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getDocumentId(renamed)).toString();
            }
            public void write(String id, byte[] bytes) throws IOException {
                try (OutputStream out = resolver.openOutputStream(uri(id), "wt")) {
                    if (out == null) throw new IOException("无法写入新建文件");
                    out.write(bytes);
                }
            }
            public InputStream read(String id) throws IOException { return resolver.openInputStream(uri(id)); }
            public void delete(String id) throws IOException {
                if (!DocumentsContract.deleteDocument(resolver, uri(id))) throw new IOException("清理失败");
            }
        }, name, bytes);
    }
}
