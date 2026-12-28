package hfiles.hshare;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Shared N Touch artwork for the home shortcut and selection action. */
public final class ShareMark {
 public static Bitmap render(int size,boolean tile){
   Bitmap b=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
   Canvas c=new Canvas(b);c.scale(size/192f,size/192f);
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
   if(tile){
     p.setColor(0xffbcface);c.drawCircle(96,96,94,p);
   }else c.scale(1.20f,1.20f,96,96);
   p.setColor(0xff00c722);c.drawCircle(96,96,18,p);
   p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
   p.setStrokeWidth(tile?13:15);p.setColor(0xff006535);
   Path arc=new Path();arc.moveTo(66,60);arc.cubicTo(14,80,14,112,66,132);
   c.drawPath(arc,p);c.rotate(180,96,96);c.drawPath(arc,p);
   return b;
 }
 static View action(Context c,View.OnClickListener click){
   float density=c.getResources().getDisplayMetrics().density;
   int unit=Math.round(48*density);
   FrameLayout hit=new FrameLayout(c);
   hit.setMinimumHeight(unit);hit.setContentDescription("H Share");
   hit.setTooltipText("H Share");hit.setFocusable(true);hit.setOnClickListener(click);
   hit.setMinimumWidth(unit);
   int diameter=Math.round(32*density);
   ImageView icon=new ImageView(c);
   icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
   icon.setImageBitmap(render(Math.round(24*density),false));
   icon.setScaleType(ImageView.ScaleType.CENTER);
   GradientDrawable circle=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xffd8ffeb,0xffcaffdc});
   circle.setShape(GradientDrawable.OVAL);
   icon.setBackground(circle);
   GradientDrawable mask=new GradientDrawable();
   mask.setColor(Color.WHITE);
   mask.setShape(GradientDrawable.OVAL);
   icon.setForeground(new RippleDrawable(ColorStateList.valueOf(0x40005255),null,mask));
   icon.setDuplicateParentStateEnabled(true);
   hit.addView(icon,new FrameLayout.LayoutParams(diameter,diameter,Gravity.CENTER));
   return hit;
 }
}
