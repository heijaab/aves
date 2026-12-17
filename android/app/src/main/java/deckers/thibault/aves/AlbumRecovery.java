package deckers.thibault.aves;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class AlbumRecovery {
    private static final String AUTH="com.android.externalstorage.documents";
    private final Activity host;
    private final SharedPreferences prefs;
    private final Consumer<String> indexed;
    private final ExecutorService scans=Executors.newSingleThreadExecutor();
    private final ExecutorService viewers=Executors.newSingleThreadExecutor();
    private final ExecutorService thumbs=Executors.newFixedThreadPool(2);
    private Dialog dialog;
    public AlbumRecovery(Activity host,Consumer<String> indexed){
        this.host=host;this.indexed=indexed;
        prefs=host.getSharedPreferences("manual_folders",0);
    }
    public void close(){
        scans.shutdownNow();viewers.shutdownNow();thumbs.shutdownNow();
        if(dialog!=null)dialog.dismiss();
    }
    private void note(String text){
        host.runOnUiThread(()->{if(!host.isDestroyed())Toast.makeText(host,text,Toast.LENGTH_LONG).show();});
    }
    private static String path(String id)throws IOException{
        String[] pair=id.split(":",2);
        if(pair.length!=2||pair[1].isEmpty()||!(pair[0].equals("primary")||pair[0].matches("[a-fA-F0-9-]+")))throw new IOException();
        File base=pair[0].equals("primary")?Environment.getExternalStorageDirectory():new File("/storage",pair[0]);
        File f=new File(base,pair[1]);
        String p=f.getCanonicalPath();
        if(!p.startsWith(base.getCanonicalPath()+"/")||!p.equals(f.getAbsolutePath()))throw new IOException();
        return p;
    }
    private boolean blocked(String p)throws Exception{
        for(String key:prefs.getAll().keySet()){
            if(!key.startsWith("tree:"))continue;
            String root=path(DocumentsContract.getTreeDocumentId(Uri.parse(key.substring(5))));
            if(p.equals(root)||p.startsWith(root+"/"))return true;
        }
        return false;
    }
    static class Media {
        String path;Uri uri;boolean video;
        Media(String path,Uri uri,boolean video){this.path=path;this.uri=uri;this.video=video;}
    }
    private void list(Uri tree,String id,List<Media> items,int depth)throws Exception{
        if(depth>64||Thread.currentThread().isInterrupted())throw new IOException();
        if(blocked(path(id)))return;
        List<String> children=new ArrayList<>();
        List<Media> local=new ArrayList<>();
        Uri query=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        try(Cursor c=host.getContentResolver().query(query,new String[]{Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE},null,null,null)){
            if(c==null)throw new IOException();
            while(c.moveToNext()){
                String sub=c.getString(0),name=c.getString(1),type=c.getString(2);
                if(".nomedia".equalsIgnoreCase(name)){
                    if(depth==0)throw new IOException("marker");
                    return;
                }
                if(name==null||type==null||name.startsWith(".")||!sub.equals(id+"/"+name)||name.contains("/"))continue;
                if(Document.MIME_TYPE_DIR.equals(type))children.add(sub);
                else if(type.startsWith("image/")||type.startsWith("video/"))
                    local.add(new Media(path(sub),DocumentsContract.buildDocumentUriUsingTree(tree,sub),type.startsWith("video/")));
            }
        }
        items.addAll(local);
        for(String sub:children)list(tree,sub,items,depth+1);
    }
    public void start(Uri tree,boolean preview,boolean scan,Runnable done){
        viewers.execute(()->{
            try{
                if(!AUTH.equals(tree.getAuthority()))throw new IOException();
                String id=DocumentsContract.getTreeDocumentId(tree),root=path(id);
                if(blocked(root)){note("Unlock the folder or its parent first.");return;}
                List<Media> items=new ArrayList<>();
                list(tree,id,items,0);
                if(blocked(root))return;
                if(items.isEmpty()){
                    prefs.edit().remove("recentAlbum:"+root).apply();
                    note("No photos or videos found. Check the original folder and its .nomedia file.");
                    return;
                }
                prefs.edit().putString("recentAlbum:"+root,tree.toString()).apply();
                if(preview)host.runOnUiThread(()->show(root,items));
                if(scan)scans.execute(()->{
                    try{rescan(root,items);}
                    catch(Exception e){if(!host.isDestroyed())note("Indexing paused. Reopen Find missing album to retry.");}
                });
            }catch(Exception e){
                note("marker".equals(e.getMessage())?"This album still contains .nomedia. Unlock it in the version that hid it.":"Cannot read this album. Use Find missing album to grant access again.");
            }finally{host.runOnUiThread(done);}
        });
    }
    public void refresh(List<Number> known,List<String> visible,io.flutter.plugin.common.MethodChannel.Result reply){
        viewers.execute(()->{
            try{
                Set<Long> ids=new HashSet<>();
                for(Number id:known)ids.add(id.longValue());
                Set<String> present=new HashSet<>(visible);
                List<Uri> retry=new ArrayList<>();
                for(Map.Entry<String,?> entry:prefs.getAll().entrySet()){
                    if(!entry.getKey().startsWith("recentAlbum:"))continue;
                    String root=entry.getKey().substring("recentAlbum:".length());
                    if(!present.contains(root)&&!blocked(root))retry.add(Uri.parse((String)entry.getValue()));
                }
                for(Uri uri:retry)start(uri,false,true,()->{});
                int total=0;
                for(Uri base:new Uri[]{android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI}){
                    try(Cursor c=host.getContentResolver().query(base,new String[]{"_id"},null,null,null)){
                        if(c==null)continue;
                        while(c.moveToNext()){
                            long id=c.getLong(0);
                            if(ids.add(id)){
                                indexed.accept(ContentUris.withAppendedId(base,id).toString());
                                total++;
                            }
                        }
                    }
                }
                final int found=total;
                host.runOnUiThread(()->reply.success(found));
            }catch(Exception e){
                host.runOnUiThread(()->reply.error("refresh","Check photo and video access",null));
            }
        });
    }
    private void rescan(String root,List<Media> items)throws Exception{
        for(int start=0;start<items.size();start+=100){
            if(blocked(root)||Thread.currentThread().isInterrupted())return;
            int n=Math.min(100,items.size()-start);
            String[] paths=new String[n];
            for(int i=0;i<n;i++)paths[i]=items.get(start+i).path;
            CountDownLatch latch=new CountDownLatch(n);
            MediaScannerConnection.scanFile(host.getApplicationContext(),paths,null,(filename,uri)->{
                if(uri!=null&&!host.isDestroyed())indexed.accept(uri.toString());
                latch.countDown();
            });
            if(!latch.await(60,TimeUnit.SECONDS))throw new IOException();
        }
    }
    private int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
    private Button button(String text,Runnable onTap){
        Button b=new Button(host);b.setText(text);b.setAllCaps(false);b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0xff25273c);b.setOnClickListener(v->onTap.run());return b;
    }
    private void image(Media item,ImageView view,int limit){
        view.setTag(item);view.setImageDrawable(null);
        if(thumbs.isShutdown())return;
        thumbs.execute(()->{
            try{
                Bitmap bitmap;
                if(Build.VERSION.SDK_INT>=29&&limit<600){
                    bitmap=host.getContentResolver().loadThumbnail(item.uri,new android.util.Size(limit,limit),null);
                }else if(!item.video&&Build.VERSION.SDK_INT>=28){
                    bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(host.getContentResolver(),item.uri),(d,info,s)->{
                        int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                        double scale=Math.min(1,(double)limit/Math.max(w,h));
                        d.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                    });
                }else if(!item.video){
                    BitmapFactory.Options options=new BitmapFactory.Options();
                    options.inSampleSize=limit<600?8:2;
                    try(InputStream stream=host.getContentResolver().openInputStream(item.uri)){
                        bitmap=BitmapFactory.decodeStream(stream,null,options);
                    }
                }else return;
                host.runOnUiThread(()->{if(view.getTag()==item)view.setImageBitmap(bitmap);});
            }catch(Exception|OutOfMemoryError ignored){}
        });
    }
    private void show(String root,List<Media> items){
        if(host.isDestroyed()||host.isFinishing())return;
        try{if(blocked(root))return;}catch(Exception ignored){return;}
        if(dialog!=null)dialog.dismiss();
        Dialog sheet=new Dialog(host,android.R.style.Theme_Material_NoActionBar);
        dialog=sheet;sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout layout=new LinearLayout(host);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setFitsSystemWindows(true);
        layout.addView(button("‹  "+new File(root).getName()+"  •  "+items.size()+" items",sheet::dismiss));
        GridView grid=new GridView(host);grid.setNumColumns(3);grid.setHorizontalSpacing(3);grid.setVerticalSpacing(3);
        grid.setAdapter(new BaseAdapter(){
            public int getCount(){return items.size();}
            public Object getItem(int position){return items.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int i,View old,ViewGroup parent){
                FrameLayout cell=(FrameLayout)old;
                if(cell==null){
                    cell=new FrameLayout(host);cell.setLayoutParams(new AbsListView.LayoutParams(-1,dp(132)));
                    ImageView preview=new ImageView(host);preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    cell.addView(preview,new FrameLayout.LayoutParams(-1,-1));
                    TextView text=new TextView(host);text.setTextColor(Color.WHITE);text.setBackgroundColor(0x99000000);
                    text.setSingleLine();text.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                    cell.addView(text,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
                }
                Media m=items.get(i);
                ((TextView)cell.getChildAt(1)).setText((m.video?"▶ ":"")+new File(m.path).getName());
                image(m,(ImageView)cell.getChildAt(0),400);
                return cell;
            }
        });
        grid.setOnItemClickListener((parent,v,i,id)->{
            Media m=items.get(i);
            Dialog detail=new Dialog(host,android.R.style.Theme_Material_NoActionBar);
            detail.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            LinearLayout body=new LinearLayout(host);body.setOrientation(LinearLayout.VERTICAL);body.setFitsSystemWindows(true);
            body.addView(button("‹  "+new File(m.path).getName(),detail::dismiss));
            if(m.video){
                VideoView video=new VideoView(host);
                FrameLayout frame=new FrameLayout(host);
                frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
                body.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
                video.setMediaController(new MediaController(host));video.setVideoURI(m.uri);
                detail.setOnDismissListener(d->video.stopPlayback());video.start();
            }else{
                ImageView full=new ImageView(host);full.setScaleType(ImageView.ScaleType.FIT_CENTER);
                body.addView(full,new LinearLayout.LayoutParams(-1,0,1));image(m,full,2560);
            }
            detail.setContentView(body);detail.show();
            sheet.setOnDismissListener(d->detail.dismiss());
        });
        layout.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        sheet.setContentView(layout);sheet.show();
    }
}
