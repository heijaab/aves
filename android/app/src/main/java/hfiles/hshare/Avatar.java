package hfiles.hshare;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import java.util.Locale;

/** Same discovery ID, same artwork on every peer. No image downloads or network timers. */
final class Avatar extends View {
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Path path=new Path();
 private final Shader sky;
 private final int kind,phase,coat,trim;
 private final AvatarStyle style;
 private final int[] jewels;
 private static final int INK=0xff302238,CREAM=0xfffff4da,HONEY=0xffffbf39;
 private boolean visible;
 Avatar(Context context,String name,String id){
   super(context);
   setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
   String key=name.trim().toLowerCase(Locale.ROOT);
   String animal=key.substring(key.lastIndexOf(' ')+1);
   style=new AvatarStyle(id);
   phase=style.phase;
   switch(animal){
     case "bee":kind=1;break;
     case "bear":case "panda":case "koala":kind=0;break;
     case "kite":case "owl":case "hawk":case "eagle":case "falcon":case "robin":case "penguin":kind=2;break;
     case "rabbit":case "bunny":kind=4;break;
     case "fox":case "cat":case "lynx":case "tiger":case "kitten":kind=3;break;
     default:kind=style.animal;
   }
   coat=Color.HSVToColor(new float[]{style.fur,.45f,.99f});
   trim=Color.HSVToColor(new float[]{(style.fur+90)%360,.8f,.83f});
   jewels=new int[]{0x33ffffff,0xfffafaff,coat,0xff98ffe1};
   sky=new LinearGradient(10,5,85,95,Color.HSVToColor(new float[]{style.hue,.82f,.62f}),
       Color.HSVToColor(new float[]{style.accent,.72f,.91f}),Shader.TileMode.CLAMP);
   p.setStrokeCap(Paint.Cap.ROUND);
 }
 @Override public void onVisibilityAggregated(boolean shown){
   super.onVisibilityAggregated(shown);visible=shown;if(shown)invalidate();
 }
 private void oval(float x,float y,float w,float h,int color){
   p.setColor(color);p.setStyle(Paint.Style.FILL);canvas.drawOval(x-w,y-h,x+w,y+h,p);
 }
 private Canvas canvas;
 private void triangle(float x,float y,float a,float b,float u,float v,int color){
   path.rewind();path.moveTo(x,y);path.lineTo(a,b);path.lineTo(u,v);path.close();
   p.setStyle(Paint.Style.FILL);p.setColor(color);canvas.drawPath(path,p);
 }
 private void line(float x,float y,float a,float b,float width,int color){
   p.setColor(color);p.setStrokeWidth(width);canvas.drawLine(x,y,a,b,p);
 }
 @Override protected void onDraw(Canvas c){
   canvas=c;
   int save=c.save();
   c.scale(getWidth()/100f,getHeight()/100f);
   boolean moving=visible&&ValueAnimator.areAnimatorsEnabled();
   long ms=moving?((SystemClock.uptimeMillis()+phase)%style.tempo)*4200/style.tempo:0;
   float bob=(float)Math.sin(ms*Math.PI/1050);
   float blink=Math.min(1f,Math.abs(ms-3450)/100f);
   p.setStyle(Paint.Style.FILL);p.setShader(sky);p.setColor(Color.WHITE);c.drawCircle(50,50,49,p);p.setShader(null);
   p.setStyle(Paint.Style.STROKE);p.setColor(0xafffffff);p.setStrokeWidth(2);c.drawCircle(50,50,47,p);
   c.save();
   for(int i=0;i<16;i++){
     int gem=style.rim[i];oval(50,7,gem==0?1:1.9f,1.6f,jewels[gem]);c.rotate(22.5f,50,50);
   }
   c.restore();
   float star=3+bob;
   line(23-star,24,23+star,24,2,CREAM);line(23,24-star,23,24+star,2,CREAM);
   oval(78,27,2,2,0xbbffffff);
   c.translate(50,53+3*bob);c.rotate(4*bob);
   if(kind==1){
     float flap=5*(float)Math.sin(ms*Math.PI/150);
     for(int side=-1;side<=1;side+=2){
       oval(side*23,-3-flap,12,9,0xffd4f9ff);
       line(side*6,-16,side*12,-29,3,INK);oval(side*12,-29,3,3,INK);
     }
     oval(0,12,18,17,INK);oval(0,17,16,4,HONEY);
     oval(0,0,24,20,HONEY);
   }else{
     int fur=coat;
     for(int side=-1;side<=1;side+=2){
       if(kind==0){
         oval(side*21,-17,10,10,fur);oval(side*21,-17,6,6,0xff884633);
       }else if(kind==3){
         triangle(side*27,-29,side*6,-16,side*27,1,fur);
         triangle(side*23,-21,side*13,-13,side*23,-6,0xffffbcb5);
       }else if(kind==4){
         oval(side*12,-19,8,18,fur);oval(side*12,-20,4,13,0xffffa1aa);
       }
     }
     oval(0,1,29,25,fur);
     if(kind==2){
       oval(-10,1,14,15,CREAM);oval(10,1,14,15,CREAM);
       triangle(-6,5,6,5,0,13,0xfff99421);
     }else{
       oval(0,10,14,11,CREAM);oval(0,6,5,3,INK);
     }
   }
   if(style.mark==0)oval(0,-14,4,3,CREAM);
   if(style.mark==1)triangle(-5,-18,5,-18,0,-11,CREAM);
   if(style.mark==2)for(int j=-1;j<=1;j++)line(j*5,-17,j*5,-13,2,trim);
   if(style.accessory==0){
     triangle(-10,19,-10,30,1,24,trim);triangle(10,19,10,30,-1,24,trim);oval(0,24,3,3,CREAM);
   }else if(style.accessory==1){
     p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setColor(INK);
     c.drawCircle(-11,-2,8,p);c.drawCircle(11,-2,8,p);line(-3,-3,3,-3,2,INK);
   }else if(style.accessory==2){
     for(int j=-1;j<=1;j++)triangle(j*7,-20,j*9-4,-29,j*9+4,-20,HONEY);
     line(-10,-20,10,-20,4,HONEY);oval(0,-20,2,2,trim);
   }else{
     for(int j=0;j<5;j++){oval(18,-18,3,3,trim);c.rotate(72,18,-14);}
     oval(18,-14,3,3,HONEY);
   }
   for(int i=-1;i<=1;i+=2){
     oval(i*11,-2,3.6f,Math.max(1,5*blink),INK);
     if(blink>.75f)oval(i*11-1,-4,1.2f,1.2f,Color.WHITE);
     oval(i*17,6,4,2.5f,0xffff8c89);
   }
   if(kind!=2){
     p.setColor(INK);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.3f);
     c.drawArc(-5,kind==1?1:5,5,kind==1?10:14,20,140,false,p);
   }
   c.restoreToCount(save);canvas=null;
   if(moving)postInvalidateDelayed(50);
 }
}
