package hfiles.hshare;

import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import java.util.*;

final class Dashboard {
    final Sheet page;
    final FrameLayout portrait;
    void identify(String id) {
        if(id==null||!id.matches("(?i)[a-f0-9]{64}")||id.equals(portrait.getTag()))return;
        portrait.setTag(id);
        portrait.removeAllViews();
        portrait.addView(new Avatar(page.host,page.deviceName,id),new FrameLayout.LayoutParams(-1,-1));
        page.settings.edit().putString("avatar_id",id).apply();
    }
    final int ink,muted,card,accent,soft;
    final TextView status,count,clear,folder,empty;
    final LinearLayout queue,transfer;
    final ProgressBar progress;
    final TextView percent;
    int dp(int n) {
        return page.dp(n);
    }
    GradientDrawable shape(int color,int radius) {
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }
    void tap(View v,View.OnClickListener click) {
        v.setOnClickListener(click);
        v.setFocusable(true);
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x2673bdb6),null,shape(Color.WHITE,16)));
    }
    TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(page.host);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        return t;
    }
    LinearLayout row() {
        LinearLayout l=new LinearLayout(page.host);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    void grow(LinearLayout row,View view) {
        row.addView(view,new LinearLayout.LayoutParams(0,-2,1));
    }
    void add(View v,int margin) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(margin);
        page.box.addView(v,lp);
    }
    TextView heading(String title,String end) {
        LinearLayout r=row();
        r.setMinimumHeight(dp(48));
        grow(r,text(title,18,ink,true));
        TextView action=text(end,14,accent,true);
        action.setMinHeight(dp(48));
        action.setPadding(dp(12),0,dp(8),0);
        r.addView(action);
        add(r,10);
        return action;
    }
    LinearLayout item(String title,String detail,String badge) {
        LinearLayout r=row();
        r.setPadding(dp(14),dp(12),dp(12),dp(12));
        r.setBackground(shape(card,17));
        TextView icon=text(badge,16,accent,true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(soft,22));
        r.addView(icon,dp(44),dp(44));
        LinearLayout content=page.column();
        content.setPadding(dp(12),0,dp(8),0);
        TextView name=text(title,16,ink,true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        content.addView(name);
        content.addView(text(detail,13,muted,false));
        grow(r,content);
        return r;
    }
    Dashboard(Sheet s) {
        page=s;
        boolean dark=(s.host.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        ink=dark?0xffeef7f6:0xff172e34;
        muted=dark?0xffaec2c4:0xff52676e;
        card=dark?0xff1c2c30:Color.WHITE;
        accent=dark?0xff7de5cf:0xff006c60;
        soft=dark?0xff234743:0xffdbf5ee;
        s.root.setBackgroundColor(dark?0xff0e191d:0xfff2f6f7);
        s.box.setPadding(dp(16),dp(10),dp(16),dp(32));
        LinearLayout header=row();
        grow(header,text("H Share",25,ink,true));
        TextView menu=text("⋮",26,ink,true);
        menu.setGravity(Gravity.CENTER);
        menu.setContentDescription("H Share options");
        header.addView(menu,dp(48),dp(48));
        add(header,0);
        tap(menu,v-> {
            PopupMenu popup=new PopupMenu(s.host,v);
            popup.getMenu().add("File history").setOnMenuItemClickListener(x-> {
                History.get(s.host).show(s);return true;
            });
            popup.getMenu().add("Change receive folder").setOnMenuItemClickListener(x-> {
                s.editFolder();return true;
            });
            popup.getMenu().add("Close H Share").setOnMenuItemClickListener(x-> {
                Panels.close(s.host);return true;
            });
            popup.show();
        });
        LinearLayout banner=row();
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[] {
            0xff112e50,0xff095065,0xff00786c
        });
        gradient.setCornerRadius(dp(23));
        banner.setBackground(gradient);
        banner.setPadding(dp(20),dp(18),dp(14),dp(18));
        LinearLayout identity=s.column();
        TextView caption=text("DISCOVERABLE AS",11,0xff9befdf,true);
        caption.setLetterSpacing(.08f);
        identity.addView(caption);
        TextView alias=text(s.deviceName,28,Color.WHITE,true);
        alias.setLetterSpacing(-.025f);
        alias.setTypeface(Typeface.DEFAULT_BOLD);
        alias.setPadding(0,dp(4),0,dp(5));
        identity.addView(alias);
        status=text("Looking for devices…",14,0xffd0efee,false);
        identity.addView(status);
        grow(banner,identity);
        portrait=new FrameLayout(s.host);
        // The discovery fingerprint is unavailable on first launch without Wi-Fi.
        String cached=s.settings.getString("avatar_id",null);
        if(cached!=null&&cached.matches("(?i)[a-f0-9]{64}")) {
            identify(cached);
        } else {
            String seed=UUID.nameUUIDFromBytes(s.deviceName.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString().replace("-","");
            String preview=seed+new StringBuilder(seed).reverse();
            portrait.addView(new Avatar(s.host,s.deviceName,preview),new FrameLayout.LayoutParams(-1,-1));
        }
        banner.addView(portrait,dp(68),dp(68));
        add(banner,8);
        transfer=row();
        transfer.setPadding(dp(14),0,dp(4),0);
        transfer.setBackground(shape(card,15));
        progress=new ProgressBar(s.host,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(accent));
        grow(transfer,progress);
        percent=text("",13,ink,true);
        percent.setPadding(dp(10),0,dp(10),0);
        transfer.addView(percent);
        TextView cancel=text("Cancel",14,accent,true);
        cancel.setPadding(dp(8),0,dp(8),0);
        cancel.setMinHeight(dp(48));
        tap(cancel,v-> {
            Link l=s.link;if(l!=null) {
                new Thread(l::cancel).start();s.status("Cancelled");
            }
        });
        transfer.addView(cancel);
        add(transfer,8);
        transfer.setVisibility(View.GONE);
        count=heading("Nearby devices","0 nearby");
        empty=text("Open H Share or LocalSend on another device connected to this Wi-Fi.",15,muted,false);
        empty.setPadding(dp(16),dp(16),dp(16),dp(16));
        empty.setBackground(shape(card,16));
        add(empty,0);
        s.devices=s.column();
        add(s.devices,0);
        clear=heading("Send queue","Clear");
        tap(clear,v-> {
            s.selection.clear();s.showQueue();
        });
        queue=s.column();
        add(queue,0);
        LinearLayout dest=item("Receive folder",s.folder,"↓");
        dest.addView(text("›",24,muted,true));
        folder=(TextView)((LinearLayout)dest.getChildAt(1)).getChildAt(1);
        tap(dest,v->s.editFolder());
        add(dest,18);
        TextView open=text("Open folder",15,accent,true);
        open.setMinHeight(dp(50));
        open.setGravity(Gravity.CENTER);
        open.setBackground(shape(soft,17));
        Bitmap folderIcon=Bitmap.createBitmap(dp(22),dp(22),Bitmap.Config.ARGB_8888);
        Canvas fc=new Canvas(folderIcon);
        fc.scale(folderIcon.getWidth()/24f,folderIcon.getHeight()/24f);
        Paint fp=new Paint(Paint.ANTI_ALIAS_FLAG);
        fp.setColor(accent);
        Path outline=new Path();
        outline.moveTo(2,18);
        outline.lineTo(2,6);
        outline.quadTo(2,4,4,4);
        outline.lineTo(9,4);
        outline.lineTo(11,6);
        outline.lineTo(19,6);
        outline.quadTo(21,6,21,8);
        outline.lineTo(21,9);
        outline.lineTo(6,9);
        outline.close();
        fc.drawPath(outline,fp);
        Path front=new Path();
        front.moveTo(3,20);
        front.lineTo(7,11);
        front.lineTo(24,11);
        front.lineTo(20,20);
        front.close();
        fc.drawPath(front,fp);
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(new BitmapDrawable(s.host.getResources(),folderIcon),null,null,null);
        open.setCompoundDrawablePadding(dp(9));
        open.setPadding(dp(18),0,dp(18),0);
        LinearLayout openRow=row();
        openRow.setGravity(Gravity.CENTER);
        openRow.setBackground(shape(soft,17));
        openRow.addView(open);
        open.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        openRow.setContentDescription("Open folder");
        tap(openRow,v->s.openReceived());
        add(openRow,9);
    }
    void updateCount() {
        int n=page.peers.size();
        count.setText(n+" nearby");
        empty.setVisibility(n==0?View.VISIBLE:View.GONE);
    }
    LinearLayout peer(String name,String ip,String avatarId,View.OnClickListener send) {
        LinearLayout v=row();
        v.setPadding(dp(12),dp(12),dp(12),dp(12));
        v.setBackground(shape(card,20));
        FrameLayout badge=new FrameLayout(page.host);
        badge.addView(new Avatar(page.host,name,avatarId),new FrameLayout.LayoutParams(dp(50),dp(50),Gravity.CENTER));
        View presence=new View(page.host);
        GradientDrawable dot=shape(0xff23c98a,8);
        dot.setStroke(dp(2),card);
        presence.setBackground(dot);
        badge.addView(presence,new FrameLayout.LayoutParams(dp(15),dp(15),Gravity.BOTTOM|Gravity.END));
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        v.addView(badge,dp(50),dp(50));
        LinearLayout identity=page.column();
        identity.setPadding(dp(11),0,dp(6),0);
        TextView title=text(name,17,ink,true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-.018f);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(title);
        TextView address=text(ip,13,muted,false);
        address.setFontFeatureSettings("tnum");
        address.setTextDirection(View.TEXT_DIRECTION_LTR);
        address.setPadding(0,dp(2),0,0);
        identity.addView(address);
        grow(v,identity);
        Button action=new Button(page.host);
        action.setAllCaps(false);
        action.setText("Send");
        action.setTextColor(Color.WHITE);
        action.setTextSize(14);
        action.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        action.setSingleLine();
        action.setGravity(Gravity.CENTER);
        action.setMinHeight(dp(48));
        action.setMinWidth(dp(92));
        action.setPadding(dp(14),dp(6),dp(14),dp(6));
        action.setStateListAnimator(null);
        action.setBackgroundTintList(null);
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38ffffff),shape(0xff006c64,32),null));
        Bitmap icon=Bitmap.createBitmap(dp(18),dp(18),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(icon);
        canvas.scale(icon.getWidth()/24f,icon.getHeight()/24f);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        Path plane=new Path();
        plane.moveTo(2,10);
        plane.lineTo(22,2);
        plane.lineTo(14,22);
        plane.lineTo(10.8f,14.6f);
        plane.lineTo(18,6);
        plane.lineTo(9.4f,13.2f);
        plane.close();
        canvas.drawPath(plane,paint);
        BitmapDrawable glyph=new BitmapDrawable(page.host.getResources(),icon);
        glyph.setBounds(0,0,dp(18),dp(18));
        action.setCompoundDrawablesRelative(glyph,null,null,null);
        action.setCompoundDrawablePadding(dp(6));
        action.setContentDescription("Send to "+name+" "+ip);
        action.setOnClickListener(send);
        v.addView(action);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(6);
        page.devices.addView(v,lp);
        return v;
    }
    void queued(List<String> names) {
        queue.removeAllViews();
        queue.setBackground(shape(card,16));
        queue.setPadding(dp(16),dp(8),dp(12),dp(8));
        clear.setVisibility(names.isEmpty()?View.GONE:View.VISIBLE);
        if(names.isEmpty()) {
            TextView hint=text("Select photos or videos in H Gallery or tap Add files.",15,muted,false);
            hint.setPadding(0,dp(7),0,dp(7));
            queue.addView(hint);
            return;
        }
        for(int i=0;i<names.size();i++) {
            Uri u=page.selection.get(i);
            LinearLayout line=row();
            TextView title=text(names.get(i),15,ink,true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            grow(line,title);
            TextView remove=text("×",22,muted,false);
            remove.setGravity(Gravity.CENTER);
            remove.setContentDescription("Remove "+names.get(i));
            tap(remove,v-> {
                page.selection.remove(u);page.showQueue();
            });
            line.addView(remove,dp(48),dp(48));
            queue.addView(line);
        }
        int more=page.selection.size()-names.size();
        if(more>0)queue.addView(text("+ "+more+" more",14,muted,false));
    }
    void activity(boolean running,int value) {
        transfer.setVisibility(running?View.VISIBLE:View.GONE);
        progress.setIndeterminate(value<0);
        if(value>=0)progress.setProgress(value);
        percent.setText(value<0?"":value+"%");
    }
}
