package com.iamzz.picklewatch.phone.core;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

/** Validates WebDAV endpoints and turns a collection URL into a backup-file URL. */
public final class WebDavEndpoint {
    public static final String DEFAULT_BACKUP_DIRECTORY = "PickleWatch/";
    public static final String DEFAULT_BACKUP_FILE = "picklewatch-backup.zip";

    private WebDavEndpoint() { }

    public static URI normalizeHttps(String value) throws IOException {
        URI uri = validatedUri(value);
        if (isCollection(uri)) {
            return uri.resolve(DEFAULT_BACKUP_DIRECTORY + DEFAULT_BACKUP_FILE);
        }
        return uri;
    }

    /** Returns the dedicated collection to create, or null for an explicit file URL. */
    public static URI collectionToCreate(String value) throws IOException {
        URI uri = validatedUri(value);
        return isCollection(uri) ? uri.resolve(DEFAULT_BACKUP_DIRECTORY) : null;
    }

    private static URI validatedUri(String value) throws IOException {
        if (value == null || value.trim().isEmpty()) {
            throw new IOException("请填写 WebDAV 地址");
        }
        final URI uri;
        try {
            uri = new URI(value.trim());
        } catch (URISyntaxException exception) {
            throw new IOException("WebDAV 地址格式不正确");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("WebDAV 地址必须使用 HTTPS");
        }
        if (uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null) {
            throw new IOException("WebDAV 地址格式不正确");
        }
        return uri;
    }

    private static boolean isCollection(URI uri) {
        String path = uri.getRawPath();
        return path == null || path.isEmpty() || path.endsWith("/");
    }
}
