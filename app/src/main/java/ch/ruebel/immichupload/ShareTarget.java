package ch.ruebel.immichupload;

import java.net.URI;
import java.net.URLEncoder;

final class ShareTarget {
    final String api, key;
    final boolean slug;

    ShareTarget(String input) {
        URI uri = URI.create(input.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
            throw new IllegalArgumentException("Bitte einen HTTPS-Freigabelink verwenden.");
        String rawPath = uri.getRawPath();
        int shareIndex = rawPath.lastIndexOf("/share/");
        int slugIndex = rawPath.lastIndexOf("/s/");
        slug = slugIndex > shareIndex;
        int index = Math.max(shareIndex, slugIndex);
        if (index < 0) throw new IllegalArgumentException("Der Link muss /share/ oder /s/ enthalten.");
        String rawKey = rawPath.substring(index + (slug ? 3 : 7));
        key = URI.create("https://example.invalid/" + rawKey).getPath().substring(1).replaceFirst("/$", "");
        if (!key.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Ungültiger Freigabelink.");
        api = "https://" + uri.getRawAuthority() + rawPath.substring(0,index) + "/api";
    }

    String url(String endpoint, String password) {
        return api + endpoint + "?" + (slug ? "slug" : "key") + "=" + encode(key) +
            (password.isEmpty() ? "" : "&password=" + encode(password));
    }
    static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
    }
}
