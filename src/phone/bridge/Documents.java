package phone.bridge;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

final class Documents {
    final Main host;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    Documents(Main host){this.host=host;}
    void open(String thread,String item,int index,String name,String page){
        final int screen=host.generation;
        final String code=host.prefs.getString("pair","");
        if(!new File(name).getName().equals(name)||name.startsWith(".")){host.toast("文件名无效");return;}
        ProgressDialog progress=new ProgressDialog(host);progress.setMessage("正在读取 "+name);progress.setCancelable(true);progress.show();
        java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean();
        progress.setOnCancelListener(d->cancel.set(true));
        worker.execute(()->{
            File folder=new File(new File(host.getCacheDir(),"documents"),UUID.randomUUID().toString());
            File result=new File(folder,name);
            try{
                if(!folder.mkdirs())throw new IOException("无法建立下载目录");
                boolean web=false;long size,offset=0;String revision="";
                try(OutputStream out=new BufferedOutputStream(new FileOutputStream(result))){
                    do{
                        if(cancel.get()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        JSONObject data=Sync.request(code,new JSONObject().put("op","file").put("thread",thread).put("item",item).put("page",page).put("index",index).put("offset",offset).put("revision",revision));
                        if(!name.equals(data.getString("name")))throw new IOException("文件已变化");
                        size=data.getLong("size");revision=data.getString("revision");web=data.getBoolean("web");
                        byte[] block=Base64.decode(data.getString("data"),Base64.DEFAULT);
                        if(block.length==0 && offset<size)throw new EOFException();
                        out.write(block);offset+=block.length;
                        final long done=offset,total=size;
                        host.runOnUiThread(()->{if(progress.isShowing())progress.setMessage("正在读取 "+name+" · "+(total==0?100:100*done/total)+"%");});
                    }while(offset<size);
                }
                final boolean html=web;
                host.runOnUiThread(()->{
                    if(!host.isDestroyed())progress.dismiss();
                    if(cancel.get()||screen!=host.generation||host.isDestroyed()){result.delete();folder.delete();return;}
                    if(html)preview(result);else office(result);
                });
            }catch(Exception e){
                result.delete();folder.delete();
                host.runOnUiThread(()->{if(!host.isDestroyed()){progress.dismiss();if(!cancel.get())host.toast("无法打开："+e.getLocalizedMessage());}});
            }
        });
    }
    void office(File file){
        Uri uri=new Uri.Builder().scheme("content").authority("phone.bridge.documents").appendPath(file.getParentFile().getName()).appendPath(file.getName()).build();
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,ShareFile.type(file.getName())).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        new AlertDialog.Builder(host).setTitle(file.getName()).setItems(new String[]{"用其他应用打开","保存到手机"},(d,i)->{
            if(i==1){save(file);return;}
            try{host.startActivity(Intent.createChooser(view,"打开文件"));}catch(ActivityNotFoundException e){save(file);}
        }).show();
    }
    void save(File f){
        host.prefs.edit().putString("saveDocument",f.getAbsolutePath()).apply();
        host.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(ShareFile.type(f.getName())).putExtra(Intent.EXTRA_TITLE,f.getName()),5);
    }
    void saved(Uri uri){
        final String path=host.prefs.getString("saveDocument","");
        host.prefs.edit().remove("saveDocument").apply();
        if(uri==null||path.isEmpty())return;
        worker.execute(()->{try(InputStream in=new FileInputStream(path);OutputStream out=host.getContentResolver().openOutputStream(uri,"wt")){
            if(out==null)throw new IOException();byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            host.runOnUiThread(()->host.toast("文件已保存"));
        }catch(Exception e){host.runOnUiThread(()->host.toast("保存失败"));}});
    }
    void preview(File bundle){
        final ZipFile zip;
        try{zip=new ZipFile(bundle);}catch(IOException e){host.toast("网页资源读取失败");return;}
        Dialog dlg=new Dialog(host,android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout page=new LinearLayout(host);page.setOrientation(1);
        LinearLayout toolbar=host.row(page);host.action(toolbar,"‹","关闭网页",v->dlg.dismiss());host.label(toolbar,bundle.getName(),17);
        WebView web=new WebView(host);page.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        String domain=UUID.randomUUID().toString()+".invalid";
        WebSettings conf=web.getSettings();conf.setAllowFileAccess(false);conf.setAllowContentAccess(false);conf.setBlockNetworkLoads(true);
        conf.setJavaScriptEnabled(true);conf.setDomStorageEnabled(true);conf.setBuiltInZoomControls(true);conf.setDisplayZoomControls(false);conf.setUseWideViewPort(true);conf.setLoadWithOverviewMode(true);
        web.setWebViewClient(new WebViewClient(){
            boolean allowed(Uri u){return "https".equals(u.getScheme())&&domain.equals(u.getAuthority());}
            public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !allowed(r.getUrl());}
            public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                Uri u=r.getUrl();String path=u.getPath();
                if(allowed(u)&&path!=null&&path.startsWith("/")&&"GET".equals(r.getMethod())){
                    ZipEntry entry=zip.getEntry(path.substring(1));
                    if(entry!=null)try{
                        Map<String,String> h=new HashMap<>();
                        h.put("Content-Security-Policy","default-src 'self' data: blob:; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; style-src 'self' 'unsafe-inline'; connect-src 'self'; object-src 'none'; form-action 'none'; frame-src 'self'; base-uri 'self'");
                        String mime=ShareFile.type(path);
                        if(path.endsWith(".mjs")||path.endsWith(".js"))mime="application/javascript";
                        return new WebResourceResponse(mime,null,200,"OK",h,zip.getInputStream(entry));
                    }catch(IOException|IllegalStateException ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",404,"Not found",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
        });
        dlg.setContentView(page);dlg.setOnDismissListener(d->{web.stopLoading();page.removeView(web);web.destroy();try{zip.close();}catch(IOException ignored){}bundle.delete();bundle.getParentFile().delete();});
        dlg.show();web.loadUrl("https://"+domain+"/"+Uri.encode(bundle.getName()));
    }
}
