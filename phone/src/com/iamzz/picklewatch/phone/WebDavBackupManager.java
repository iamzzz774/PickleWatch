package com.iamzz.picklewatch.phone;

import android.content.Context;
import android.util.Base64;

import com.iamzz.picklewatch.phone.core.SessionRepository;
import com.iamzz.picklewatch.phone.core.SessionSummary;
import com.iamzz.picklewatch.phone.core.SessionValidator;
import com.iamzz.picklewatch.phone.core.WebDavEndpoint;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Single-file HTTPS WebDAV backup/restore with bounded ZIP parsing. */
final class WebDavBackupManager {
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 45_000;
    private static final long MAX_BACKUP_BYTES = 70L * 1024L * 1024L;
    private static final int MAX_ENTRIES = SessionRepository.MAX_RECORDS + 1;

    static final class Result {
        final boolean success;
        final String message;
        Result(boolean success, String message) { this.success = success; this.message = message; }
    }

    private WebDavBackupManager() { }

    static Result backup(Context context, SessionRepository repository,
                         String url, String user, String password) {
        File temporary = new File(context.getCacheDir(), "picklewatch-webdav-backup.tmp");
        try {
            URL target = validatedHttpsUrl(url);
            URL collection = collectionToCreate(url);
            if (collection != null) {
                int collectionStatus = createCollection(collection, user, password);
                if ((collectionStatus < 200 || collectionStatus >= 300)
                        && collectionStatus != HttpURLConnection.HTTP_BAD_METHOD) {
                    return new Result(false,
                            httpFailure("创建 PickleWatch 备份目录", collectionStatus));
                }
            }
            List<SessionSummary> sessions = repository.list(System.currentTimeMillis());
            writeArchive(temporary, sessions, PhoneSettingsStore.weight(context),
                    PhoneSettingsStore.weightUpdatedAt(context));
            int status = upload(target, user, password, temporary);
            if (status < 200 || status >= 300) {
                return new Result(false, httpFailure("上传", status));
            }
            return new Result(true, "已备份 " + sessions.size() + " 局记录");
        } catch (Exception exception) {
            return new Result(false, safeMessage(exception));
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    static Result restore(Context context, SessionRepository repository,
                          String url, String user, String password) {
        File temporary = new File(context.getCacheDir(), "picklewatch-webdav-restore.tmp");
        try {
            URL target = validatedHttpsUrl(url);
            int status = download(target, user, password, temporary);
            if (status != HttpURLConnection.HTTP_OK) {
                return new Result(false, httpFailure("下载", status));
            }
            ParsedArchive archive = readArchive(temporary, System.currentTimeMillis());
            int stored = 0, existing = 0, conflicts = 0;
            for (SessionSummary session : archive.sessions) {
                SessionRepository.StoreResult result = repository.store(session);
                if (result == SessionRepository.StoreResult.STORED) stored++;
                else if (result == SessionRepository.StoreResult.ALREADY_EXISTS) existing++;
                else conflicts++;
            }
            if (archive.weightKg != null) {
                PhoneSettingsStore.saveWeight(context, archive.weightKg.intValue(),
                        archive.weightUpdatedAt == null ? System.currentTimeMillis()
                                : archive.weightUpdatedAt.longValue());
            }
            return new Result(conflicts == 0, "恢复新增 " + stored + " 局，已有 " + existing
                    + " 局" + (conflicts == 0 ? "" : "，冲突/容量限制 " + conflicts + " 局"));
        } catch (Exception exception) {
            return new Result(false, safeMessage(exception));
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    private static URL validatedHttpsUrl(String value) throws Exception {
        return WebDavEndpoint.normalizeHttps(value).toURL();
    }

    private static URL collectionToCreate(String value) throws Exception {
        java.net.URI collection = WebDavEndpoint.collectionToCreate(value);
        return collection == null ? null : collection.toURL();
    }

    private static void writeArchive(File file, List<SessionSummary> sessions,
                                     int weightKg, long weightUpdatedAt) throws IOException {
        FileOutputStream fileOutput = new FileOutputStream(file, false);
        ZipOutputStream output = new ZipOutputStream(new BufferedOutputStream(fileOutput));
        try {
            Properties properties = new Properties();
            properties.setProperty("format", "picklewatch-backup-v1");
            properties.setProperty("createdAt", Long.toString(System.currentTimeMillis()));
            properties.setProperty("bodyWeightKg", Integer.toString(weightKg));
            properties.setProperty("bodyWeightUpdatedAt", Long.toString(weightUpdatedAt));
            output.putNextEntry(new ZipEntry("manifest.properties"));
            properties.store(output, "PickleWatch backup");
            output.closeEntry();
            for (SessionSummary session : sessions) {
                if (!SessionRepository.isSafeSessionId(session.id)) continue;
                output.putNextEntry(new ZipEntry("sessions/" + session.id + ".json"));
                output.write(session.rawJson.getBytes(StandardCharsets.UTF_8));
                output.write('\n');
                output.closeEntry();
            }
            output.finish(); output.flush(); fileOutput.getFD().sync();
        } finally { output.close(); }
        if (file.length() <= 0L || file.length() > MAX_BACKUP_BYTES) throw new IOException("备份文件大小异常");
    }

    private static ParsedArchive readArchive(File file, long nowMs) throws Exception {
        ArrayList<SessionSummary> sessions = new ArrayList<SessionSummary>();
        Set<String> ids = new HashSet<String>();
        Integer weight = null; Long weightUpdated = null;
        ZipInputStream input = new ZipInputStream(new BufferedInputStream(new FileInputStream(file)));
        long total = 0L; int entries = 0;
        try {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (entry.isDirectory() || ++entries > MAX_ENTRIES) throw new IOException("备份条目过多");
                String name = entry.getName();
                int limit = "manifest.properties".equals(name) ? 16 * 1024 : SessionRepository.MAX_SUMMARY_BYTES + 1;
                byte[] bytes = readBounded(input, limit);
                total += bytes.length;
                if (total > MAX_BACKUP_BYTES) throw new IOException("解压后的备份过大");
                if ("manifest.properties".equals(name)) {
                    Properties properties = new Properties();
                    properties.load(new java.io.ByteArrayInputStream(bytes));
                    if (!"picklewatch-backup-v1".equals(properties.getProperty("format")))
                        throw new IOException("不支持的备份格式");
                    weight = Integer.valueOf(PhoneSettingsStore.sanitizeWeight(
                            Integer.parseInt(properties.getProperty("bodyWeightKg", "70"))));
                    weightUpdated = Long.valueOf(Math.max(0L,
                            Long.parseLong(properties.getProperty("bodyWeightUpdatedAt", "0"))));
                } else if (name.startsWith("sessions/") && name.endsWith(".json")) {
                    String id = name.substring("sessions/".length(), name.length() - 5);
                    if (!SessionRepository.isSafeSessionId(id) || !ids.add(id)) throw new IOException("备份记录名非法或重复");
                    String json = new String(bytes, StandardCharsets.UTF_8).trim();
                    SessionSummary summary = SessionValidator.parseAndValidate(json, nowMs);
                    if (!id.equals(summary.id)) throw new IOException("备份记录 ID 不一致");
                    sessions.add(summary);
                } else throw new IOException("备份包含未知条目");
                input.closeEntry();
            }
        } finally { input.close(); }
        if (weight == null) throw new IOException("备份缺少清单");
        return new ParsedArchive(sessions, weight, weightUpdated);
    }

    private static int upload(URL url, String user, String password, File file) throws IOException {
        HttpURLConnection connection = open(url, "PUT", user, password);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/zip");
        connection.setFixedLengthStreamingMode(file.length());
        try {
            try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file));
                 BufferedOutputStream output =
                         new BufferedOutputStream(connection.getOutputStream())) {
                copy(input, output, MAX_BACKUP_BYTES);
                output.flush();
            }
            return connection.getResponseCode();
        } catch (IOException exception) {
            try {
                int status = connection.getResponseCode();
                if (status >= 400) return status;
            } catch (IOException ignored) {
                // Preserve the original transfer failure.
            }
            throw exception;
        } finally {
            connection.disconnect();
        }
    }

    private static int createCollection(
            URL url, String user, String password) throws IOException {
        int port = url.getPort() < 0 ? 443 : url.getPort();
        SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault()
                .createSocket(url.getHost(), port);
        try {
            socket.setSoTimeout(READ_TIMEOUT_MS);
            socket.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier()
                    .verify(url.getHost(), socket.getSession())) {
                throw new SSLHandshakeException("WebDAV 服务器证书主机名不匹配");
            }

            String host = url.getHost();
            if (host.indexOf(':') >= 0 && !host.startsWith("[")) host = "[" + host + "]";
            String hostHeader = port == 443 ? host : host + ":" + port;
            String target = url.getFile();
            if (target == null || target.isEmpty()) target = "/";
            StringBuilder request = new StringBuilder();
            request.append("MKCOL ").append(target).append(" HTTP/1.1\r\n")
                    .append("Host: ").append(hostHeader).append("\r\n")
                    .append("Connection: close\r\n")
                    .append("Content-Length: 0\r\n");
            if (user != null && !user.isEmpty()) {
                String credentials = user + ":" + (password == null ? "" : password);
                request.append("Authorization: Basic ")
                        .append(Base64.encodeToString(
                                credentials.getBytes(StandardCharsets.UTF_8),
                                Base64.NO_WRAP))
                        .append("\r\n");
            }
            request.append("\r\n");

            BufferedOutputStream output = new BufferedOutputStream(socket.getOutputStream());
            output.write(request.toString().getBytes(StandardCharsets.ISO_8859_1));
            output.flush();

            BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
            String statusLine = readHttpLine(input);
            int firstSpace = statusLine.indexOf(' ');
            int secondSpace = firstSpace < 0 ? -1 : statusLine.indexOf(' ', firstSpace + 1);
            String statusValue = secondSpace < 0
                    ? statusLine.substring(firstSpace + 1)
                    : statusLine.substring(firstSpace + 1, secondSpace);
            try {
                return Integer.parseInt(statusValue);
            } catch (RuntimeException exception) {
                throw new IOException("WebDAV 服务器响应格式不正确");
            }
        } finally {
            socket.close();
        }
    }

    private static String readHttpLine(BufferedInputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int value;
        while ((value = input.read()) != -1) {
            if (value == '\n') break;
            if (value != '\r') {
                if (output.size() >= 4096) throw new IOException("WebDAV 响应头过长");
                output.write(value);
            }
        }
        if (output.size() == 0) throw new IOException("WebDAV 服务器没有返回状态");
        return new String(output.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static int download(URL url, String user, String password, File file) throws IOException {
        HttpURLConnection connection = open(url, "GET", user, password);
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_OK) {
                long declared = connection.getContentLengthLong();
                if (declared > MAX_BACKUP_BYTES) throw new IOException("远端备份文件过大");
                try (BufferedInputStream input =
                             new BufferedInputStream(connection.getInputStream());
                     BufferedOutputStream output =
                             new BufferedOutputStream(new FileOutputStream(file, false))) {
                    copy(input, output, MAX_BACKUP_BYTES);
                    output.flush();
                }
            }
            return status;
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(URL url, String method, String user, String password) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestMethod(method); connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS); connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/zip");
        if (user != null && !user.isEmpty()) {
            String credentials = user + ":" + (password == null ? "" : password);
            connection.setRequestProperty("Authorization", "Basic "
                    + Base64.encodeToString(credentials.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        }
        return connection;
    }

    private static byte[] readBounded(ZipInputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(); byte[] buffer = new byte[4096]; int total = 0, count;
        while ((count = input.read(buffer)) != -1) { total += count; if (total > limit) throw new IOException("备份条目过大"); output.write(buffer, 0, count); }
        return output.toByteArray();
    }

    private static void copy(java.io.InputStream input, java.io.OutputStream output, long limit) throws IOException {
        byte[] buffer = new byte[8192]; long total = 0; int count;
        while ((count = input.read(buffer)) != -1) { total += count; if (total > limit) throw new IOException("传输内容过大"); output.write(buffer, 0, count); }
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage(); return message == null || message.trim().isEmpty() ? "WebDAV 操作失败" : message;
    }

    private static String httpFailure(String operation, int status) {
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED) {
            return "WebDAV " + operation + "失败：用户名或应用密码不正确（HTTP 401）";
        }
        if (status == HttpURLConnection.HTTP_FORBIDDEN) {
            return "WebDAV " + operation + "被拒绝：请检查应用密码和写入权限（HTTP 403）";
        }
        if ("下载".equals(operation) && status == HttpURLConnection.HTTP_NOT_FOUND) {
            return "WebDAV 备份文件不存在（HTTP 404）";
        }
        return "WebDAV " + operation + "失败：HTTP " + status;
    }

    private static final class ParsedArchive {
        final List<SessionSummary> sessions; final Integer weightKg; final Long weightUpdatedAt;
        ParsedArchive(List<SessionSummary> sessions, Integer weightKg, Long weightUpdatedAt) {
            this.sessions = sessions; this.weightKg = weightKg; this.weightUpdatedAt = weightUpdatedAt;
        }
    }
}
