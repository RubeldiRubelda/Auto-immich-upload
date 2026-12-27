package ch.ruebel.immichupload;

import java.net.URI;
import java.net.URLEncoder;

final class ShareTarget {
    final String api, key;
    final boolean slug, cleartext;

    ShareTarget(String input) {
        URI uri = URI.create(input.trim());
        cleartext = "http".equalsIgnoreCase(uri.getScheme());
        if ((!cleartext && !"https".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null || uri.getUserInfo() != null)
            throw new IllegalArgumentException("Bitte einen gültigen HTTP- oder HTTPS-Freigabelink verwenden.");
        if (cleartext && !isPrivateIpv4(uri.getHost()))
            throw new IllegalArgumentException("HTTP ist nur für private IPv4-Adressen im LAN oder VPN erlaubt. Verwende sonst HTTPS.");
        String rawPath = uri.getRawPath();
        int shareIndex = rawPath.lastIndexOf("/share/");
        int slugIndex = rawPath.lastIndexOf("/s/");
        slug = slugIndex > shareIndex;
        int index = Math.max(shareIndex, slugIndex);
        if (index < 0) throw new IllegalArgumentException("Der Link muss /share/ oder /s/ enthalten.");
        String rawKey = rawPath.substring(index + (slug ? 3 : 7));
        key = URI.create("https://example.invalid/" + rawKey).getPath().substring(1).replaceFirst("/$", "");
        if (!key.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Ungültiger Freigabelink.");
        api = (cleartext ? "http://" : "https://") + uri.getRawAuthority() + rawPath.substring(0,index) + "/api";
    }

    // No DNS lookup: accept only unambiguous private IPv4 literals.
    // 100.64/10 also covers Tailscale's normal IPv4 address range.
    private static boolean isPrivateIpv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] ip = new int[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("0|[1-9][0-9]{0,2}")) return false;
            ip[i] = Integer.parseInt(parts[i]);
            if (ip[i] > 255) return false;
        }
        return ip[0] == 10
            || (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31)
            || (ip[0] == 192 && ip[1] == 168)
            || (ip[0] == 100 && ip[1] >= 64 && ip[1] <= 127);
    }

    String url(String endpoint, String password) {
        return api + endpoint + "?" + (slug ? "slug" : "key") + "=" + encode(key) +
            (password.isEmpty() ? "" : "&password=" + encode(password));
    }
    static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
    }
}
