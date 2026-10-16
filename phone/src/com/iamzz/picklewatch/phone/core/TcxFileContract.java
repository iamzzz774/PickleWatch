package com.iamzz.picklewatch.phone.core;

/** Names are verified from provider metadata, never inferred from MIME. */
public final class TcxFileContract {
    public static final String MIME_TYPE = "application/vnd.garmin.tcx+xml";
    public static final String CREATE_MIME_TYPE = "application/octet-stream";
    private TcxFileContract() { }
    public static String fileName(long startedAtMs) { return "PickleWatch-" + startedAtMs + ".tcx"; }
    public static String dayFileName(long dayStartMs) { return "PickleWatch-day-" + dayStartMs + ".tcx"; }
    public static String uniqueName(String base, java.util.Set<String> existing) {
        if (!base.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,80}\\.tcx")) throw new IllegalArgumentException("Invalid TCX name");
        for (int i = 0; i < 10000; i++) {
            String name = i == 0 ? base : base.substring(0, base.length()-4) + "-" + i + ".tcx";
            if (!existing.contains(name)) return name;
        }
        throw new IllegalStateException("Too many collisions");
    }
    public static void requireExact(String expected, String actual) throws java.io.IOException {
        if (!expected.equals(actual)) throw new java.io.IOException("文件名校验失败：" + actual + "，需要 " + expected);
    }
}
