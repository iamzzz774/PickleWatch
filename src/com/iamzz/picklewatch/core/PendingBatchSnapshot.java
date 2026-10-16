package com.iamzz.picklewatch.core;

import com.iamzz.picklewatch.protocol.BleBatchProtocol;
import com.iamzz.picklewatch.protocol.BleSyncProtocol;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** A bounded prefix of a frozen file/ID selection. No retry/skip and no file deletion here. */
public final class PendingBatchSnapshot {
    private PendingBatchSnapshot() { }
    public static final class Source {
        public final String id;
        public final File file;
        public Source(String id, File file) { this.id = id; this.file = file; }
    }
    public static BleBatchProtocol.Transfer capture(List<Source> sources) throws IOException {
        if (sources == null || sources.isEmpty()) throw new IOException("没有待同步记录");
        ArrayList<BleBatchProtocol.Entry> entries = new ArrayList<BleBatchProtocol.Entry>();
        for (Source source : sources) {
            if (entries.size() >= BleBatchProtocol.MAX_RECORDS) break;
            if (source == null || !PendingSessionRepository.isSafeSessionId(source.id)
                    || source.file == null || !source.file.getName().equals(source.id + ".json")
                    || !source.file.getAbsoluteFile().getParentFile().getCanonicalFile()
                    .equals(source.file.getCanonicalFile().getParentFile()))
                throw new IOException("待同步文件标识或路径无效，记录已保留");
            BleBatchProtocol.Entry entry = new BleBatchProtocol.Entry(source.id, read(source.file));
            if (!BleBatchProtocol.fits(entries, entry)) {
                // Preserve maximum-size legacy records without increasing the existing wire cap.
                if (entries.isEmpty()) return BleBatchProtocol.legacy(entry);
                break;
            }
            entries.add(entry);
        }
        try { return BleBatchProtocol.build(entries); }
        catch (IllegalArgumentException invalid) { throw new IOException("无法打包记录，记录已保留", invalid); }
    }
    public static byte[] read(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() < 1 || file.length() > BleSyncProtocol.MAX_SUMMARY_BYTES)
            throw new IOException("待同步汇总不存在或超出大小限制，记录已保留");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) file.length());
        FileInputStream input = new FileInputStream(file);
        try {
            byte[] buffer = new byte[4096]; int count;
            while ((count = input.read(buffer)) != -1) {
                if (bytes.size() + count > BleSyncProtocol.MAX_SUMMARY_BYTES) throw new IOException("汇总超出大小限制");
                bytes.write(buffer, 0, count);
            }
        } finally { input.close(); }
        return bytes.toByteArray();
    }
}
