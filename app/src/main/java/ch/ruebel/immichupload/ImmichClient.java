package ch.ruebel.immichupload;

import android.content.ContentResolver;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.function.LongConsumer;

final class ImmichClient {
    static final class HttpError extends IOException {
        final int code;
        HttpError(int code) { super("Immich HTTP "+code+(code==413?" – Datei-Limit des Servers/Reverse-Proxys":code==401||code==403?" – Freigabelink, Passwort und Upload-Rechte prüfen":"")); this.code=code; }
        boolean retryable() { return code==408 || code==429 || code>=500; }
    }
    private final ShareTarget target;
    private final String password;
    private boolean slug, legacy;
    private int major;
    private String cookie="", albumId;
    String albumName="";
    private volatile HttpURLConnection active;
    private volatile boolean cancelled;
    ImmichClient(ShareTarget target,String password) { this.target=target; this.password=password; }
    void cancel() { cancelled=true; HttpURLConnection c=active; if(c!=null)c.disconnect(); }
    private HttpURLConnection open(String url,String method) throws IOException {
        if(cancelled||Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        active=c;
        if(cancelled) { c.disconnect(); throw new InterruptedIOException(); }
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(20000); c.setReadTimeout(90000);
        c.setRequestMethod(method); c.setRequestProperty("Accept","application/json");
        if(!cookie.isEmpty())c.setRequestProperty("Cookie",cookie);
        return c;
    }
    private String url(String path) { return target.url(path,slug,major<3?password:""); }
    private String response(HttpURLConnection c) throws IOException {
        int code=c.getResponseCode();
        if(code<200||code>=300)throw new HttpError(code);
        try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] b=new byte[16384]; int n;
            while((n=in.read(b))!=-1) { out.write(b,0,n); if(out.size()>64*1024*1024)throw new IOException("Serverantwort zu gross."); }
            return out.toString("UTF-8");
        }
    }
    private String request(String address,String method,JSONObject body,boolean login) throws Exception {
        HttpURLConnection c=open(address,method);
        try {
            if(body!=null) {
                byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
                c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            String result=response(c);
            if(login) {
                List<String> cookies=new ArrayList<>();
                for(Map.Entry<String,List<String>> e:c.getHeaderFields().entrySet())
                    if("Set-Cookie".equalsIgnoreCase(e.getKey()))
                        for(String val:e.getValue())cookies.add(val.split(";",2)[0]);
                cookie=String.join("; ",cookies);
            }
            return result;
        } finally {c.disconnect();active=null;}
    }
    void connect() throws Exception {
        JSONObject version=new JSONObject(request(target.api+"/server/version","GET",null,false));
        major=version.getInt("major");
        if(major<1)throw new IOException("Immich-Version nicht unterstützt.");
        legacy=major<3;
        JSONObject share;
        try { share=loadShare(); }
        catch(HttpError e) {
            if(e.code!=401&&e.code!=403&&e.code!=404)throw e;
            slug=true;cookie="";share=loadShare();
        }
        if(!share.optBoolean("allowUpload"))throw new IOException("Im öffentlichen Album sind Uploads nicht erlaubt.");
        JSONObject album=share.optJSONObject("album");
        if(album==null)throw new IOException("Der Link muss ein öffentliches Album sein.");
        albumId=album.getString("id");
        if(!albumId.matches("[a-fA-F0-9-]{36}"))throw new IOException("Ungültige Album-ID.");
        albumName=album.optString("albumName","Immich");
    }
    private JSONObject loadShare() throws Exception {
        if(!legacy&&!password.isEmpty())
            return new JSONObject(request(url("/shared-links/login"),"POST",new JSONObject().put("password",password),true));
        return new JSONObject(request(url("/shared-links/me"),"GET",null,false));
    }
    private static String field(String boundary,String key,String value) {
        return "--"+boundary+"\r\nContent-Disposition: form-data; name=\""+key+"\"\r\n\r\n"+value+"\r\n";
    }
    String upload(ContentResolver resolver,DcimScanner.Item item,String identity,String deviceId,LongConsumer progress) throws Exception {
        String boundary="ImmichAndroid"+UUID.randomUUID().toString().replace("-","");
        String filename=item.name.replaceAll("[\\p{Cntrl}\"\\\\]","_");
        String date=Instant.ofEpochMilli(item.modified>0?item.modified:System.currentTimeMillis()).toString();
        String fields=field(boundary,"fileCreatedAt",date)+field(boundary,"fileModifiedAt",date);
        if(legacy)fields+=field(boundary,"deviceAssetId",identity)+field(boundary,"deviceId",deviceId);
        String mime=item.mime!=null&&item.mime.matches("[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+")?item.mime:"application/octet-stream";
        if(mime.equals("application/octet-stream")) {
            String n=filename.toLowerCase(Locale.ROOT);
            if(n.endsWith(".mp4"))mime="video/mp4";
            else if(n.endsWith(".mov"))mime="video/quicktime";
        }
        byte[] prefix=(fields+"--"+boundary+"\r\nContent-Disposition: form-data; name=\"assetData\"; filename=\""+filename+"\"\r\nContent-Type: "+mime+"\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] suffix=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c=open(url("/assets"),"POST");
        JSONObject result;
        try {
            c.setDoOutput(true);c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            if(item.size>=0)c.setFixedLengthStreamingMode(item.size+prefix.length+suffix.length);
            else c.setChunkedStreamingMode(128*1024);
            try(InputStream in=resolver.openInputStream(item.uri);OutputStream out=c.getOutputStream()) {
                if(in==null)throw new IOException("Datei nicht lesbar. Kamera anschliessen.");
                out.write(prefix);byte[] buffer=new byte[256*1024];int n;long sent=0;
                while((n=in.read(buffer))!=-1) {
                    if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    out.write(buffer,0,n);sent+=n;progress.accept(sent);
                }
                if(item.size>=0&&sent!=item.size)throw new IOException("Dateigrösse hat sich geändert.");
                out.write(suffix);
            }
            result=new JSONObject(response(c));
        } finally {c.disconnect();active=null;}
        String id=result.getString("id");
        if(!id.matches("[a-fA-F0-9-]{36}"))throw new IOException("Ungültige Upload-Antwort.");
        if(legacy) {
            JSONObject body=new JSONObject().put("ids",new JSONArray().put(id));
            JSONArray added=new JSONArray(request(url("/albums/"+albumId+"/assets"),"PUT",body,false));
            JSONObject first=added.getJSONObject(0);
            if(!first.optBoolean("success")&&!"duplicate".equals(first.optString("error")))throw new IOException("Datei konnte nicht dem Album hinzugefügt werden.");
        }
        return id;
    }
}
