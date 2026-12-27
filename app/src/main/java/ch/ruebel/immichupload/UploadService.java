package ch.ruebel.immichupload;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class UploadService extends Service {
    static final String START="ch.ruebel.START", STOP="ch.ruebel.STOP", CHANNEL="uploads";
    static volatile boolean running=false;
    private volatile boolean stop;
    private volatile Thread worker;
    private volatile ImmichClient client;
    private PowerManager.WakeLock wake;
    private static final int NOTIFICATION=101;
    private int done,total,failed,skipped;
    private long lastUpdate;
    private String current="";
    private android.content.SharedPreferences prefs, history;
    @Override public void onCreate() {
        super.onCreate();
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        history=getSharedPreferences("uploaded",MODE_PRIVATE);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Immich-Uploads",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&STOP.equals(intent.getAction())) {stopWork();return START_NOT_STICKY;}
        if(worker!=null)return START_NOT_STICKY;
        if(intent==null||!START.equals(intent.getAction())) {stopSelf();return START_NOT_STICKY;}
        running=true;stop=false;
        prefs.edit().putBoolean("inProgress",true).apply();
        Notification n=notification("DCIM wird vorbereitet …",0);
        if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTIFICATION,n);
        String link=intent.getStringExtra("link"), folder=intent.getStringExtra("folder");
        String password=intent.getStringExtra("password");
        boolean photos=intent.getBooleanExtra("photos",false);
        String device=prefs.getString("device",null);
        if(device==null){device=UUID.randomUUID().toString();prefs.edit().putString("device",device).apply();}
        final String deviceId=device;
        worker=new Thread(()->runUpload(link,folder,password==null?"":password,photos,deviceId),"ImmichUpload");
        worker.start();
        return START_NOT_STICKY;
    }
    private Notification notification(String status,int percent) {
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent cancel=PendingIntent.getService(this,1,new Intent(this,UploadService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Auto Immich · "+done+"/"+total).setContentText(status)
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100,percent,total==0).addAction(new Notification.Action.Builder(null,"Stoppen",cancel).build()).build();
    }
    private void status(String message,int filePercent,boolean progress) {
        int overall=total==0?0:Math.min(100,(int)((100L*(done+failed)+filePercent)/total));
        prefs.edit().putString("status",message).putInt("total",total).putInt("done",done)
            .putInt("failed",failed).putInt("skipped",skipped).putInt("progress",overall)
            .putInt("fileProgress",filePercent).putString("current",current).apply();
        if(progress&&!stop)getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(message,overall));
    }
    private void runUpload(String link,String folder,String password,boolean photos,String deviceId) {
        String finalStatus="Upload beendet.";
        try {
            wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AutoImmich:Upload");
            wake.acquire(6*60*60*1000L);
            status("DCIM wird durchsucht …",0,true);
            List<DcimScanner.Item> files=new DcimScanner(getContentResolver(),Uri.parse(folder)).scan(photos);
            total=files.size();
            if(total==0){finalStatus="Keine unterstützten Dateien in DCIM gefunden.";return;}
            ShareTarget target=new ShareTarget(link);
            client=new ImmichClient(target,password);
            status("Öffentliches Album wird geprüft …",0,true);
            client.connect();
            String destination=client.albumName;
            for(DcimScanner.Item item:files) {
                if(stop)break;
                current=item.name;
                String identity=hash(item.uri+"|"+item.name+"|"+item.size+"|"+item.modified);
                String journal=hash(target.api+"|"+(target.slug?"slug:":"")+target.key+"|"+identity);
                if(item.modified>0&&item.size>=0&&history.getBoolean(journal,false)) {
                    skipped++;done++;status("Bereits hochgeladen: "+item.name,0,true);continue;
                }
                boolean ok=false;
                String error="";
                for(int attempt=1;attempt<=3&&!stop;attempt++) {
                    try {
                        status("Upload: "+item.name,0,true);
                        lastUpdate=0;
                        client.upload(getContentResolver(),item,identity,deviceId,sent->{
                            long now=SystemClock.elapsedRealtime();
                            if(now-lastUpdate<700)return;
                            lastUpdate=now;
                            int pct=item.size>0?Math.min(99,(int)(100.0*sent/item.size)):0;
                            status("Upload: "+item.name+" · "+human(sent),pct,true);
                        });
                        history.edit().putBoolean(journal,true).commit();
                        ok=true;break;
                    } catch(Exception e) {
                        if(stop)break;
                        error=safe(e);
                        if(e instanceof ImmichClient.HttpError&&!((ImmichClient.HttpError)e).retryable())break;
                        if(e instanceof SecurityException||e instanceof FileNotFoundException)break;
                        if(attempt<3){
                            status("Erneuter Versuch "+(attempt+1)+"/3: "+error,0,true);
                            Thread.sleep(attempt*5000L);
                        }
                    }
                }
                if(stop)break;
                if(ok){done++;status("Gespeichert: "+item.name,0,true);}
                else {failed++;prefs.edit().putString("lastError",item.name+": "+error).apply();status("Fehler: "+item.name+" · "+error,0,true);}
            }
            finalStatus=stop?"Upload gestoppt. Erneut starten zum Fortsetzen.":failed>0?
                "Beendet mit "+failed+" Fehler(n). Erneut starten zum Wiederholen.":
                "Fertig · "+(done-skipped)+" neu, "+skipped+" übersprungen · "+destination;
        } catch(Exception e) {
            finalStatus=stop?"Upload gestoppt. Erneut starten zum Fortsetzen.":safe(e);
        } finally {
            if(stop)finalStatus="Upload gestoppt. Erneut starten zum Fortsetzen.";
            current="";status(finalStatus,0,false);
            prefs.edit().putBoolean("inProgress",false).apply();
            if(wake!=null&&wake.isHeld())wake.release();
            client=null;worker=null;running=false;
            stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
        }
    }
    private static String safe(Exception e) {
        if(e instanceof ImmichClient.HttpError)return e.getMessage();
        if(e instanceof SecurityException||e instanceof FileNotFoundException)return "Dateizugriff fehlgeschlagen. USB und Ordnerfreigabe prüfen.";
        if(e instanceof java.net.SocketTimeoutException)return "Zeitüberschreitung beim Server.";
        if(e instanceof javax.net.ssl.SSLException)return "HTTPS-Zertifikat konnte nicht geprüft werden.";
        if(e instanceof java.net.UnknownHostException)return "Server nicht erreichbar.";
        if(e instanceof java.net.ConnectException||e instanceof java.net.SocketException)return "Netzwerkverbindung fehlgeschlagen.";
        if(e instanceof IOException && e.getMessage()!=null && !e.getMessage().contains("://") && !e.getMessage().contains("?"))return e.getMessage();
        if(e instanceof IllegalArgumentException)return "Ungültiger Freigabelink oder Ordner.";
        return "Upload fehlgeschlagen ("+e.getClass().getSimpleName()+").";
    }
    private static String human(long size) {return String.format(Locale.ROOT,"%.1f MB",size/1048576.0);}
    private static String hash(String s) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();
    }
    private void stopWork() {
        stop=true;
        ImmichClient c=client;if(c!=null)c.cancel();
        Thread t=worker;if(t!=null)t.interrupt();
    }
    @Override public void onTimeout(int startId,int fgsType) {
        stopWork();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy() {stopWork();super.onDestroy();}
    @Override public IBinder onBind(Intent i) {return null;}
}
