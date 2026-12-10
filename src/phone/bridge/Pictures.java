package phone.bridge;

import android.app.*;
import android.graphics.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.concurrent.*;

final class Pictures {
    final Main host;
    final ExecutorService thumbs=Executors.newFixedThreadPool(2);
    final ExecutorService large=Executors.newSingleThreadExecutor();
    final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(8*1024*1024){
        protected int sizeOf(String key,Bitmap bitmap){return bitmap.getByteCount();}
    };
    Pictures(Main host){this.host=host;}
    void close(){thumbs.shutdownNow();large.shutdownNow();cache.evictAll();}
    void add(LinearLayout parent,String thread,String item,int index,String label){
        String code=host.prefs.getString("pair","");
        String key=thread+":"+item+":"+index;
        FrameLayout tile=new FrameLayout(host);
        tile.setBackground(host.shape(0xffe8eee9,14));tile.setClipToOutline(true);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,host.dp(160));
        size.topMargin=host.dp(8);parent.addView(tile,size);
        TextView caption=new TextView(host);caption.setGravity(17);caption.setText(label);tile.addView(caption);
        ImageView pic=new ImageView(host);pic.setContentDescription(label);pic.setScaleType(ImageView.ScaleType.FIT_CENTER);tile.addView(pic);
        tile.setOnClickListener(v->show(code,thread,item,index,label));
        // Queue a thumbnail only when its slot approaches the visible window.
        ViewTreeObserver.OnPreDrawListener listener=new ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){
                if(!tile.isShown() || !tile.getGlobalVisibleRect(new Rect()))return true;
                tile.getViewTreeObserver().removeOnPreDrawListener(this);
                Bitmap cached=cache.get(key);
                if(cached!=null){preview(tile,pic,caption,cached);return true;}
                thumbs.execute(()->{
                    try{
                        Bitmap image=fetch(code,thread,item,index,false);cache.put(key,image);
                        host.runOnUiThread(()->{if(tile.isAttachedToWindow()){preview(tile,pic,caption,image);}});
                    }catch(Exception e){host.runOnUiThread(()->caption.setText(label+" · "+e.getLocalizedMessage()));}
                });
                return true;
            }
        };
        tile.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){v.getViewTreeObserver().addOnPreDrawListener(listener);}
            public void onViewDetachedFromWindow(View v){if(v.getViewTreeObserver().isAlive())v.getViewTreeObserver().removeOnPreDrawListener(listener);}
        });
        if(tile.isAttachedToWindow())tile.getViewTreeObserver().addOnPreDrawListener(listener);
    }
    void preview(FrameLayout tile, ImageView picture, TextView caption, Bitmap bitmap){
        android.view.ViewGroup.LayoutParams size=tile.getLayoutParams();
        if(tile.getWidth()>0){
            size.height=Math.max(host.dp(48),Math.min(host.dp(390),Math.round(tile.getWidth()*bitmap.getHeight()/(float)bitmap.getWidth())));
            tile.setLayoutParams(size);
        }
        picture.setImageBitmap(bitmap);caption.setVisibility(View.GONE);
    }
    Bitmap fetch(String code,String thread,String item,int index,boolean full)throws Exception{
        JSONObject data=Sync.request(code,new JSONObject().put("op","image").put("thread",thread)
            .put("item",item).put("index",index).put("full",full));
        byte[] bytes=Base64.decode(data.getString("jpeg"),Base64.DEFAULT);
        Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
        if(image==null)throw new Exception("图片无法解码");
        return image;
    }
    void show(String code,String thread,String item,int index,String label){
        Dialog dialog=new Dialog(host,android.R.style.Theme_Material_NoActionBar);
        FrameLayout frame=new FrameLayout(host);frame.setBackgroundColor(0xff101513);
        Zoom image=new Zoom(host);frame.addView(image);
        TextView progress=new TextView(host);progress.setTextColor(-1);progress.setGravity(17);progress.setText("正在读取大图…");frame.addView(progress);
        TextView title=new TextView(host);title.setText(label);title.setTextColor(-1);title.setGravity(Gravity.CENTER);
        title.setSingleLine();title.setPadding(host.dp(68),0,host.dp(68),0);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setBackgroundColor(0xd9171b19);frame.addView(title,new FrameLayout.LayoutParams(-1,host.dp(48),Gravity.TOP));
        TextView back=new TextView(host);back.setText("‹  返回");back.setTextColor(-1);back.setTextSize(18);host.pad(back,12);
        frame.addView(back,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT));back.setOnClickListener(v->dialog.dismiss());
        image.setContentDescription(label);dialog.setContentView(frame);dialog.show();
        large.execute(()->{try{
            Bitmap bitmap=fetch(code,thread,item,index,true);
            host.runOnUiThread(()->{if(dialog.isShowing()){progress.setVisibility(View.GONE);image.bitmap=bitmap;image.invalidate();}});
        }catch(Exception e){host.runOnUiThread(()->progress.setText(e.getLocalizedMessage()));}});
    }
    static class Zoom extends View {
        Bitmap bitmap;float factor=1,x,y;final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final ScaleGestureDetector scale;
        final GestureDetector pan;
        Zoom(Main host){
            super(host);
            scale=new ScaleGestureDetector(host,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                public boolean onScale(ScaleGestureDetector d){
                    float next=Math.max(1,Math.min(8,factor*d.getScaleFactor()));
                    float ratio=next/factor;
                    x=(1-ratio)*(d.getFocusX()-getWidth()/2f)+ratio*x;
                    y=(1-ratio)*(d.getFocusY()-getHeight()/2f)+ratio*y;factor=next;invalidate();return true;
                }
            });
            pan=new GestureDetector(host,new GestureDetector.SimpleOnGestureListener(){
                public boolean onDown(android.view.MotionEvent e){return true;}
                public boolean onDoubleTap(android.view.MotionEvent e){factor=factor>1?1:2.5f;x=y=0;invalidate();return true;}
                public boolean onScroll(android.view.MotionEvent a,android.view.MotionEvent b,float dx,float dy){
                    if(!scale.isInProgress()){x-=dx;y-=dy;invalidate();}return true;}
            });
        }
        protected void onDraw(Canvas c){
            if(bitmap==null)return;
            float fit=Math.min(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight())*factor;
            float w=fit*bitmap.getWidth(),h=fit*bitmap.getHeight(),mx=Math.max(0,(w-getWidth())/2),my=Math.max(0,(h-getHeight())/2);
            x=Math.max(-mx,Math.min(mx,x));y=Math.max(-my,Math.min(my,y));
            float l=(getWidth()-w)/2+x,t=(getHeight()-h)/2+y;
            c.drawBitmap(bitmap,null,new RectF(l,t,l+w,t+h),paint);
        }
        public boolean onTouchEvent(android.view.MotionEvent e){scale.onTouchEvent(e);pan.onTouchEvent(e);return true;}
    }
}
