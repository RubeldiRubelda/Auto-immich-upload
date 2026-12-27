package ch.ruebel.immichupload;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.IOException;
import java.util.*;
import static android.provider.DocumentsContract.Document.*;

final class DcimScanner {
    static final class Item {
        final Uri uri;
        final String name, mime;
        final long size, modified;
        Item(Uri uri, String name, String mime, long size, long modified) {
            this.uri=uri; this.name=name; this.mime=mime; this.size=size; this.modified=modified;
        }
    }
    private final ContentResolver resolver;
    private final Uri tree;
    private static final String[] COLS={COLUMN_DOCUMENT_ID,COLUMN_DISPLAY_NAME,COLUMN_MIME_TYPE,COLUMN_SIZE,COLUMN_LAST_MODIFIED};
    DcimScanner(ContentResolver resolver, Uri tree) { this.resolver=resolver; this.tree=tree; }
    private List<Item> children(String parent) throws IOException {
        List<Item> result=new ArrayList<>();
        Uri uri=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent);
        try(Cursor c=resolver.query(uri,COLS,null,null,null)) {
            if(c==null) throw new IOException("USB-Speicher nicht verfügbar.");
            while(c.moveToNext()) {
                if(Thread.currentThread().isInterrupted()) throw new IOException("Abgebrochen");
                result.add(new Item(DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)),
                    c.getString(1),c.getString(2),c.isNull(3)?-1:c.getLong(3),c.isNull(4)?0:c.getLong(4)));
            }
        }
        return result;
    }
    List<Item> scan(boolean photos) throws IOException {
        String root=DocumentsContract.getTreeDocumentId(tree);
        String name;
        try(Cursor c=resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree,root),new String[]{COLUMN_DISPLAY_NAME},null,null,null)) {
            if(c==null||!c.moveToFirst()) throw new IOException("DCIM nicht erreichbar. Kamera erneut anschliessen.");
            name=c.getString(0);
        }
        // A granted external-storage subtree such as DCIM/DJI_001 is valid,
        // but never attempt to access its parent without a separate grant.
        boolean insideDcim=false;
        if ("com.android.externalstorage.documents".equals(tree.getAuthority())) {
            int volumeSeparator=root.indexOf(':');
            if(volumeSeparator>=0) {
                String relative=root.substring(volumeSeparator+1);
                insideDcim=relative.regionMatches(true,0,"DCIM/",0,5);
            }
        }
        if(!"DCIM".equalsIgnoreCase(name)&&!insideDcim) {
            String dcim=null;
            for(Item item:children(root)) if(MIME_TYPE_DIR.equals(item.mime)&&"DCIM".equalsIgnoreCase(item.name)) {
                dcim=DocumentsContract.getDocumentId(item.uri); break;
            }
            if(dcim==null) throw new IOException("Bitte den DCIM-Ordner der DJI-Kamera auswählen.");
            root=dcim;
        }
        List<Item> files=new ArrayList<>();
        Deque<String> dirs=new ArrayDeque<>(); Set<String> visited=new HashSet<>(); dirs.add(root);
        while(!dirs.isEmpty()) {
            String dir=dirs.removeFirst();
            if(!visited.add(dir)) continue;
            for(Item item:children(dir)) {
                if(MIME_TYPE_DIR.equals(item.mime)) { dirs.add(DocumentsContract.getDocumentId(item.uri)); continue; }
                String n=item.name==null?"":item.name.toLowerCase(Locale.ROOT);
                if(n.matches(".*\\.(mp4|mov|m4v|avi|mkv|mts|m2ts|3gp)$") ||
                    (photos&&n.matches(".*\\.(jpg|jpeg|png|heic|heif|dng|webp)$"))) files.add(item);
            }
        }
        files.sort(Comparator.comparing((Item i)->i.name,String.CASE_INSENSITIVE_ORDER).thenComparing(i->i.uri.toString()));
        return files;
    }
}
