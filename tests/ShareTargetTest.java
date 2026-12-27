package ch.ruebel.immichupload;

public final class ShareTargetTest {
    public static void main(String[] args) {
        check("https://photos.example.org/s/custom-slug", "https://photos.example.org/api/shared-links/me?slug=custom-slug");
        check("https://photos.example.org/share/AbC_123-", "https://photos.example.org/api/shared-links/me?key=AbC_123-");
        check(" https://photos.example.org:443/immich/s/example/?ignored=1 ", "https://photos.example.org:443/immich/api/shared-links/me?slug=example");
        check("https://photos.example.org/share/%41bc", "https://photos.example.org/api/shared-links/me?key=Abc");
        reject("http://photos.example.org/s/test");
        reject("https://photos.example.org/s/");
        reject("https://photos.example.org/s/test/extra");
        reject("https://user@photos.example.org/s/test");
        reject("https://photos.example.org/s/test%2Fextra");
        ShareTarget password = new ShareTarget("https://photos.example.org/s/test");
        if (!password.url("/assets","a+b &").endsWith("slug=test&password=a%2Bb+%26"))
            throw new AssertionError("Password encoding");
        System.out.println("All ShareTarget tests passed");
    }
    private static void check(String link,String expected) {
        String actual=new ShareTarget(link).url("/shared-links/me","");
        if (!actual.equals(expected)) throw new AssertionError("Expected "+expected+"; got "+actual);
    }
    private static void reject(String link) {
        try { new ShareTarget(link); } catch (IllegalArgumentException expected) {return;}
        throw new AssertionError("Unexpectedly accepted "+link);
    }
}
