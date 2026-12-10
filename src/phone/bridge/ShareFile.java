package phone.bridge;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;

public class ShareFile extends ContentProvider {
    static String type(String name){
        int dot=name.lastIndexOf('.');
        String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot+1).toLowerCase(Locale.ROOT));
        return mime==null?"application/octet-stream":mime;
    }
    private File file(Uri uri){
        List<String> p=uri.getPathSegments();
        if(p.size()!=2 || !p.get(0).matches("[a-f0-9-]{36}") || !new File(p.get(1)).getName().equals(p.get(1)) || p.get(1).startsWith("."))
            throw new IllegalArgumentException();
        return new File(new File(new File(getContext().getCacheDir(),"documents"),p.get(0)),p.get(1));
    }
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return type(file(uri).getName());}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] projection,String s,String[] a,String order){
        File f=file(uri);String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor c=new MatrixCursor(columns);MatrixCursor.RowBuilder row=c.newRow();
        for(String col:columns)row.add(OpenableColumns.DISPLAY_NAME.equals(col)?f.getName():OpenableColumns.SIZE.equals(col)?Long.valueOf(f.length()):null);
        return c;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
