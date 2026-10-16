package com.iamzz.picklewatch.phone.core;
import java.io.*;
import java.util.*;

/** Provider-independent transaction exercised with fault-injecting providers on JVM. */
public final class TcxSaveTransaction {
    public interface Provider {
        Map<String,String> children() throws IOException;
        String create(String name) throws IOException;
        String name(String id) throws IOException;
        String rename(String id, String name) throws IOException;
        void write(String id, byte[] bytes) throws IOException;
        InputStream read(String id) throws IOException;
        void delete(String id) throws IOException;
    }
    public static String save(Provider p, String base, byte[] bytes) throws IOException {
        Map<String,String> before = p.children();
        String expected = TcxFileContract.uniqueName(base, new HashSet<String>(before.values()));
        String owned = null;
        try {
            String created = p.create(expected);
            if (created == null || before.containsKey(created)) throw new IOException("提供方未创建独立新文件，拒绝写入");
            owned = created;
            if (!expected.equals(p.name(owned))) {
                Map<String,String> now = p.children();
                for (Map.Entry<String,String> e : now.entrySet())
                    if (!owned.equals(e.getKey()) && expected.equals(e.getValue()))
                        throw new IOException("目标文件名已存在，拒绝覆盖");
                String renamed = p.rename(owned, expected);
                if (renamed == null) throw new IOException("提供方不支持精确重命名");
                if (!owned.equals(renamed) && now.containsKey(renamed)) { owned = null; throw new IOException("重命名返回已有文件，拒绝写入或删除"); }
                owned = renamed;
            }
            TcxFileContract.requireExact(expected, p.name(owned));
            p.write(owned, bytes);
            try (InputStream in = p.read(owned)) {
                if (in == null) throw new IOException("无法读回文件");
                for (byte b : bytes) if (in.read() != (b & 255)) throw new IOException("文件内容校验失败");
                if (in.read() != -1) throw new IOException("文件内容校验失败");
            }
            TcxFileContract.requireExact(expected, p.name(owned));
            return expected;
        } catch (IOException | RuntimeException failure) {
            if (owned != null) {
                try { p.delete(owned); }
                catch (Exception cleanup) { failure.addSuppressed(cleanup); throw new IOException(failure.getMessage() + "；新建候选清理失败，请在所选目录检查", failure); }
            }
            throw failure;
        }
    }
}
