package com.iamzz.picklewatch.phone.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Portable records only. Preserve immutable watch JSON separately from edited scores. */
public final class LocalArchive {
    private static final int LIMIT = 70 * 1024 * 1024;
    private static final String INDEX = "manifest.properties";
    private static final String FORMAT = "picklewatch-local-v1";
    private LocalArchive() {}

    public static long copy(InputStream in, OutputStream out, int limit) throws IOException {
        if (in == null || out == null) throw new IOException();
        byte[] buffer = new byte[16384];
        long count = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            count += n;
            if (count > limit || n == 0) throw new IOException();
            out.write(buffer, 0, n);
        }
        return count;
    }

    public static void transfer(InputStream in, OutputStream out) throws IOException {
        if (copy(in, out, LIMIT) == 0) throw new IOException();
    }

    public static int write(File file, SessionRepository repo, long now) throws IOException {
        return export(file, repo, now).count;
    }

    public static final class Result {
        public final int count, skipped;
        Result(int count, int skipped) { this.count = count; this.skipped = skipped; }
    }

    public static Result export(File file, SessionRepository repo, long now) throws IOException {
        List<String> ids = repo.healthIds();
        int count = 0;
        if (ids.isEmpty()) return new Result(0, 0);
        Properties index = new Properties();
        index.setProperty("format", FORMAT);

        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(file)))) {
            for (String id : ids) {
                SessionSummary s = repo.find(id, now);
                if (s == null) continue;
                count++;
                zip.putNextEntry(new ZipEntry("sessions/" + s.id + ".json"));
                zip.write(s.rawJson.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                index.setProperty("score." + s.id, s.scoreUs + ":" + s.scoreOpponent);
            }
            index.setProperty("count", Integer.toString(count));
            index.setProperty("skipped", Integer.toString(ids.size() - count));
            zip.putNextEntry(new ZipEntry(INDEX));
            index.store(zip, "PickleWatch: score.ID = us:opponent (displayed score)");
            zip.closeEntry();
        }
        if (file.length() > LIMIT) throw new IOException();
        try (ZipFile check = new ZipFile(file)) {
            if (check.size() != count + 1) throw new IOException();
            Enumeration<? extends ZipEntry> entries = check.entries();
            while (entries.hasMoreElements()) bytes(check, entries.nextElement(), 256 * 1024);
        }
        return new Result(count, ids.size() - count);
    }

    private static byte[] bytes(ZipFile zip, ZipEntry entry, int max) throws IOException {
        if (entry == null || entry.getSize() < 1 || entry.getSize() > max) throw new IOException();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream in = zip.getInputStream(entry)) { copy(in, data, max); }
        byte[] result = data.toByteArray();
        CRC32 crc = new CRC32(); crc.update(result);
        if (result.length != entry.getSize() || entry.getCrc() != crc.getValue()) throw new IOException();
        return result;
    }

    public static String merge(File file, SessionRepository repo, long now) throws Exception {
        if (file.length() > LIMIT) throw new IOException();
        int added = 0, same = 0, skipped = 0;
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.size() < 2 || zip.size() > SessionRepository.MAX_RECORDS + 1) throw new IOException();
            Properties index = new Properties();
            index.load(new ByteArrayInputStream(bytes(zip, zip.getEntry(INDEX), 256 * 1024)));
            boolean local = FORMAT.equals(index.getProperty("format"));
            if (!local && !"picklewatch-backup-v1".equals(index.getProperty("format"))) throw new IOException();
            if (local && Integer.parseInt(index.getProperty("count")) != zip.size()-1) throw new IOException();
            Set<String> seen = new HashSet<>();
            long total = 0;
            // First pass validates every record before any writes; second pass bounds heap use.
            for (int pass = 0; pass < 2; pass++) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (pass == 0 && !seen.add(name)) throw new IOException();
                    if (INDEX.equals(name)) continue;
                    if (!name.startsWith("sessions/") || !name.endsWith(".json")) throw new IOException();
                    byte[] raw = bytes(zip, entry, SessionRepository.MAX_SUMMARY_BYTES + 1);
                    if (pass == 0 && (total += raw.length) > LIMIT) throw new IOException();
                    String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString().trim();
                    SessionSummary s = SessionValidator.parseAndValidate(json, now);
                    if (!SessionRepository.isSafeSessionId(s.id) || !name.equals("sessions/" + s.id + ".json")) throw new IOException();
                    int us = s.scoreUs, them = s.scoreOpponent;
                    if (local) {
                        String score = index.getProperty("score." + s.id, "");
                        if (!score.matches("[0-9]{1,5}:[0-9]{1,5}")) throw new IOException();
                        us = Integer.parseInt(score.split(":")[0]);
                        them = Integer.parseInt(score.split(":")[1]);
                        if (!SessionRepository.validScore(us) || !SessionRepository.validScore(them)) throw new IOException();
                    }
                    if (pass == 0) continue;
                    try {
                        SessionRepository.StoreResult result = repo.importNew(s, us, them, now);
                        if (result == SessionRepository.StoreResult.STORED) added++;
                        else if (result == SessionRepository.StoreResult.ALREADY_EXISTS) same++;
                        else skipped++;
                    } catch (IOException failure) { skipped++; }
                }
            }
        }
        return "新增 " + added + " 条，已有 " + same + " 条，冲突或写入失败 " + skipped + " 条";
    }
}