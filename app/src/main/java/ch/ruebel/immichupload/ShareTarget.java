package ch.ruebel.immichupload;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

final class ShareTarget {
    final String api, key;
    ShareTarget(String input) {
        URI uri = URI.create(input.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
            throw new IllegalArgumentException("Bitte einen HTTPS-Freigabelink verwenden.");
        String path = uri.getRawPath();
        int index = path.lastIndexOf("/share/");
        if (index < 0) throw new IllegalArgumentException("Der Link muss /share/ enthalten.");
        key = URI.create("https://example.invalid/" + path.substring(index + 7)).getPath().substring(1).replaceFirst("/$", "");
        if (!key.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Ungültiger Freigabelink.");
        api = "https://" + uri.getRawAuthority() + path.substring(0,index) + "/api";
    }
    String url(String endpoint, boolean slug, String password) {
        return api + endpoint + "?" + (slug ? "slug" : "key") + "=" + encode(key) +
            (password.isEmpty() ? "" : "&password=" + encode(password));
    }
    static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
    }
}
