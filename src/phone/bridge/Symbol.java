package phone.bridge;

import android.graphics.*;
import android.view.View;

final class Symbol extends View {
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final String kind;
    Symbol(Main host,String kind,int color){
        super(host);this.kind=kind;pen.setColor(color);pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.7f);pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
    }
    void path(Canvas canvas,float... coords){
        Path p=new Path();p.moveTo(coords[0],coords[1]);for(int i=2;i<coords.length;i+=2)p.lineTo(coords[i],coords[i+1]);canvas.drawPath(p,pen);
    }
    protected void onDraw(Canvas c){
        c.save();c.translate(getPaddingLeft(),getPaddingTop());
        c.scale((getWidth()-getPaddingLeft()-getPaddingRight())/28f,(getHeight()-getPaddingTop()-getPaddingBottom())/28f);
        if(kind.equals("folder")){
            path(c,3,22,3,7,10,7,13,10,24,10,24,22,3,22);path(c,4,12,23,12);
        }else if(kind.equals("chat")){
            Path p=new Path();p.moveTo(7,20);p.cubicTo(0,16,3,5,14,5);p.cubicTo(28,5,28,22,13,22);p.lineTo(10,21);p.lineTo(5,24);p.close();c.drawPath(p,pen);
        }else if(kind.equals("pin")){
            path(c,15,3,23,11,19,12,16,17,12,16,7,22);path(c,8,12,12,8,13,5);
        }else if(kind.equals("bell")){
            path(c,4,20,6,17,7,11,8,8,11,6,14,5,18,6,20,9,21,17,24,20,4,20);c.drawArc(11,18,17,24,12,156,false,pen);
        }else{
            c.drawRoundRect(4,5,24,23,4,4,pen);path(c,9,11,19,11);path(c,9,16,16,16);
        }
        c.restore();
    }
}
