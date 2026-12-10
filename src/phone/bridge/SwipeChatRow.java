package phone.bridge;

import android.view.*;
import android.widget.*;
import org.json.JSONObject;

/** Horizontal dragging reveals actions. Vertical dragging stays with the chat list. */
final class SwipeChatRow extends FrameLayout {
    final ChatIndex index;
    final JSONObject chat;
    final LinearLayout front, actions;
    final int width, slop;
    float startX, startY, origin;
    boolean open, dragging;

    SwipeChatRow(ChatIndex index,JSONObject chat){
        super(index.h);
        this.index=index;this.chat=chat;
        Main h=index.h;width=h.dp(164);slop=ViewConfiguration.get(h).getScaledTouchSlop();
        actions=new LinearLayout(h);
        addView(actions,new FrameLayout.LayoutParams(width,-1,Gravity.RIGHT));
        TextView pin=action(chat.optBoolean("pinned")?"取消置顶":"置顶",Main.GREEN);
        pin.setOnClickListener(v->{settle(false);h.pinChat(chat);});
        TextView delete=action("永久删除",0xffa63535);
        delete.setOnClickListener(v->{settle(false);h.confirmDelete(chat);});
        actions.setVisibility(INVISIBLE);

        front=new LinearLayout(h);front.setGravity(Gravity.CENTER_VERTICAL);
        front.setBackgroundColor(Main.PAPER);addView(front,new FrameLayout.LayoutParams(-1,-2));
        front.setOnClickListener(v->{if(open)settle(false);else index.open(chat);});
        front.setOnLongClickListener(v->{index.menu(chat);return true;});
    }

    TextView action(String text,int color){
        Main h=index.h;TextView v=h.label(actions,text,14);h.bold(v);v.setTextColor(-1);
        v.setGravity(Gravity.CENTER);v.setBackgroundColor(color);v.setFocusable(true);
        v.setLayoutParams(new LinearLayout.LayoutParams(0,-1,1));return v;
    }

    @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                index.touchRow(this);dragging=false;
                front.animate().cancel();startX=e.getX();startY=e.getY();origin=front.getTranslationX();break;
            case MotionEvent.ACTION_MOVE:
                float dx=e.getX()-startX, dy=e.getY()-startY;
                if(e.getPointerCount()==1 && (dx<0 || open) && Math.abs(dx)>slop && Math.abs(dx)>Math.abs(dy)*1.3){
                    dragging=true;actions.setVisibility(VISIBLE);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    front.setTranslationX(offset(dx));return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if(!dragging && origin!=(open?-width:0))settle(open);break;
        }
        return false;
    }
    float offset(float dx){return Math.max(-width,Math.min(0,origin+dx));}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!dragging)return super.onTouchEvent(e);
        float dx=e.getX()-startX;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_MOVE:front.setTranslationX(offset(dx));break;
            case MotionEvent.ACTION_UP:
                dragging=false;settle(open?dx<index.h.dp(30):dx<=-index.h.dp(30));break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging=false;settle(open);break;
        }
        return true;
    }
    void settle(boolean reveal){
        open=reveal;
        if(reveal){index.touchRow(this);index.openRow=this;actions.setVisibility(VISIBLE);}
        else if(index.openRow==this)index.openRow=null;
        front.animate().cancel();
        front.animate().translationX(reveal?-width:0).setDuration(140).withEndAction(()->{
            if(!open && !dragging)actions.setVisibility(INVISIBLE);
        }).start();
    }
}
