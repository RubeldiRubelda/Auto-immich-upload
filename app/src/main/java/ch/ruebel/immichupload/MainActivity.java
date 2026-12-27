package ch.ruebel.immichupload;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int PICK=42, BG=0xff101820, CARD=0xff1c2a34, FG=0xffeff8f8, MUTED=0xffb4c8cf, ACCENT=0xff82e0bd;
    private SharedPreferences prefs;
    private LinearLayout root;
    private TextView source,status,counter,detail,error;
    private EditText link,password;
    private CheckBox photos;
    private Button pick,start,stop,reset;
    private ProgressBar bar,fileBar;
    private String folder="";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){render();handler.postDelayed(this,500);}};
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        folder=prefs.getString("folder","");
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(24),dp(20),dp(24));root.setBackgroundColor(BG);
        scroll.addView(root);setContentView(scroll);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(20)+i.left,dp(24)+i.top,dp(20)+i.right,dp(24)+i.bottom);
            }else v.setPadding(dp(20),dp(24)+insets.getSystemWindowInsetTop(),dp(20),dp(24)+insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
        text(root,"AUTO IMMICH",13,ACCENT,true);text(root,"Kamera-Upload",32,FG,true);
        TextView sub=text(root,"DJI · USB / SD → Immich",16,MUTED,false);space(root,24);
        LinearLayout settings=panel();text(settings,"Zielalbum",20,FG,true);
        text(settings,"Immich-Freigabelink (HTTPS / lokales HTTP)",13,MUTED,false);
        link=edit(settings,"https://immich.example/s/…",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        link.setText(prefs.getString("link",""));
        password=edit(settings,"Passwort (optional)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        text(settings,"Das Album muss Uploads erlauben. Das Passwort wird nicht dauerhaft gespeichert.",12,MUTED,false);
        space(root,14);LinearLayout storage=panel();text(storage,"Kameraspeicher",20,FG,true);
        source=text(storage,folder.isEmpty()?"Noch kein DCIM-Ordner ausgewählt":"DCIM gespeichert",14,MUTED,false);
        pick=button(storage,"DCIM auswählen",false);
        pick.setOnClickListener(v->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent,PICK);
        });
        photos=new CheckBox(this);photos.setText("Auch Fotos hochladen");photos.setTextColor(FG);
        photos.setChecked(prefs.getBoolean("photos",false));storage.addView(photos);
        text(storage,"Wähle DCIM für alle Videos oder einen DJI-Unterordner für eine Auswahl. DJI-Vorschaudateien (.LRF) bleiben aus.",12,MUTED,false);
        space(root,14);LinearLayout upload=panel();text(upload,"Upload",20,FG,true);
        counter=text(upload,"0 / 0 Dateien",24,ACCENT,true);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);upload.addView(bar,new LinearLayout.LayoutParams(-1,dp(12)));
        status=text(upload,"Bereit",15,FG,false);
        detail=text(upload,"",12,MUTED,false);
        fileBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);fileBar.setMax(100);upload.addView(fileBar,new LinearLayout.LayoutParams(-1,dp(8)));
        error=text(upload,"",12,0xffffb6a9,false);
        start=button(upload,"Bulk-Upload starten",true);start.setOnClickListener(v->confirm());
        stop=button(upload,"Upload stoppen",false);stop.setOnClickListener(v->startService(new Intent(this,UploadService.class).setAction(UploadService.STOP)));
        reset=button(upload,"Upload-Verlauf zurücksetzen",false);reset.setOnClickListener(v->new AlertDialog.Builder(this)
            .setTitle("Upload-Verlauf löschen?").setMessage("Dateien werden beim nächsten Durchlauf erneut geprüft und gesendet. Auf Immich wird nichts gelöscht.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Zurücksetzen",(d,w)->getSharedPreferences("uploaded",MODE_PRIVATE).edit().clear().apply()).show());
        text(root,"Lass die Kamera angeschlossen. Der Upload läuft mit einer Benachrichtigung weiter, auch wenn du die App verlässt.",12,MUTED,false);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);
        render();
    }
    private void confirm(){
        final String url=link.getText().toString().trim();
        final ShareTarget target;
        try{target=new ShareTarget(url);}catch(IllegalArgumentException e){Toast.makeText(this,e.getMessage()!=null&&e.getMessage().startsWith("HTTP ist")?e.getMessage():"Bitte gültigen Immich-Freigabelink eingeben.",Toast.LENGTH_LONG).show();return;}
        if(folder.isEmpty()){Toast.makeText(this,"Zuerst den DCIM-Ordner auswählen.",Toast.LENGTH_SHORT).show();return;}
        new AlertDialog.Builder(this).setTitle("Öffentlicher Album-Upload")
            .setMessage("Alle "+(photos.isChecked()?"Videos und Fotos":"Videos")+" im ausgewählten DCIM-Bereich werden an das gewählte öffentliche Album gesendet. Personen mit dem Freigabelink können die Inhalte sehen."+
                (target.cleartext?"\n\nHTTP ist nicht TLS-verschlüsselt. Starte nur in deinem vertrauenswürdigen LAN oder bei aktivem VPN.":""))
            .setNegativeButton("Abbrechen",null).setPositiveButton("Upload starten",(d,w)->{
                prefs.edit().putString("link",url).putString("folder",folder).putBoolean("photos",photos.isChecked())
                    .putString("lastError","").putString("status","Upload wird gestartet …").putInt("progress",0).apply();
                Intent i=new Intent(this,UploadService.class).setAction(UploadService.START)
                    .putExtra("link",url).putExtra("folder",folder).putExtra("password",password.getText().toString()).putExtra("photos",photos.isChecked());
                try{startForegroundService(i);}catch(RuntimeException e){Toast.makeText(this,"Android konnte den Hintergrunddienst nicht starten.",Toast.LENGTH_LONG).show();}
                render();
            }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri uri=data.getData();
            try{
                if ((data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) throw new SecurityException("Read permission missing");
                getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                folder=uri.toString();prefs.edit().putString("folder",folder).apply();source.setText("DCIM gewählt · "+android.provider.DocumentsContract.getTreeDocumentId(uri));
            }catch(SecurityException e){Toast.makeText(this,"Ordnerfreigabe fehlgeschlagen.",Toast.LENGTH_LONG).show();}
        }
    }
    private void render(){
        boolean active=UploadService.running;
        pick.setEnabled(!active);link.setEnabled(!active);password.setEnabled(!active);photos.setEnabled(!active);
        start.setEnabled(!active);stop.setEnabled(active);reset.setEnabled(!active);
        source.setText(folder.isEmpty()?"Noch kein DCIM-Ordner ausgewählt":"Ausgewählt: "+android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(folder)));
        counter.setText(prefs.getInt("done",0)+" / "+prefs.getInt("total",0)+" Dateien");
        bar.setProgress(prefs.getInt("progress",0));fileBar.setProgress(prefs.getInt("fileProgress",0));
        status.setText(!active&&prefs.getBoolean("inProgress",false)?"Unterbrochen – erneut starten zum Fortsetzen.":prefs.getString("status","Bereit"));
        detail.setText(prefs.getInt("skipped",0)+" übersprungen · "+prefs.getInt("failed",0)+" Fehler · "+prefs.getInt("progress",0)+" %");
        error.setText(prefs.getString("lastError",""));
    }
    @Override protected void onResume(){super.onResume();handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private LinearLayout panel(){LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);p.setPadding(dp(16),dp(16),dp(16),dp(16));p.setBackground(shape(CARD,16));root.addView(p,new LinearLayout.LayoutParams(-1,-2));return p;}
    private void space(LinearLayout p,int n){p.addView(new View(this),new LinearLayout.LayoutParams(1,dp(n)));}
    private TextView text(LinearLayout p,String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(0,dp(4),0,dp(4));p.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;}
    private EditText edit(LinearLayout p,String hint,int type){EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(type);e.setHint(hint);e.setTextColor(FG);e.setHintTextColor(MUTED);p.addView(e,new LinearLayout.LayoutParams(-1,dp(54)));return e;}
    private Button button(LinearLayout p,String s,boolean primary){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(primary?BG:FG);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?ACCENT:0xff344751));p.addView(b,new LinearLayout.LayoutParams(-1,dp(54)));return b;}
}
