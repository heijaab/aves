package deckers.thibault.aves;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import io.flutter.plugin.common.*;

public final class PhotoRenderer implements MethodChannel.MethodCallHandler {
    private final Context app;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    public PhotoRenderer(Context c){app=c;}
    @Override public void onMethodCall(MethodCall call,MethodChannel.Result reply){
        worker.execute(()->{
            try{
                Object result;
                if(call.method.equals("studio"))result=studio(call);
                else if(call.method.equals("preview")){
                    Bitmap b=background((String)call.arguments,1280);
                    try(ByteArrayOutputStream out=new ByteArrayOutputStream()){
                        b.compress(Bitmap.CompressFormat.JPEG,93,out);
                        result=out.toByteArray();
                    }finally{b.recycle();}
                }else{ui.post(reply::notImplemented);return;}
                ui.post(()->reply.success(result));
            }catch(Exception|OutOfMemoryError e){
                ui.post(()->reply.error("editor",e.getClass().getSimpleName(),null));
            }
        });
    }
    private Bitmap background(String uri,int limit)throws Exception{
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.getContentResolver(),Uri.parse(uri)),(d,info,src)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double ratio=Math.min(1,(double)limit/Math.max(w,h));
            d.setTargetSize(Math.max(1,(int)(w*ratio)),Math.max(1,(int)(h*ratio)));
        });
    }
    private File allowed(String path)throws Exception{
        File f=new File(path).getCanonicalFile();
        if(!f.isFile()||!f.getPath().equals(path)||path.endsWith(".hgv3")||path.endsWith(".hgt"))throw new IOException();
        for(String k:app.getSharedPreferences("manual_folders",0).getAll().keySet()){
            if(!k.startsWith("tree:"))continue;
            String[] pair=DocumentsContract.getTreeDocumentId(Uri.parse(k.substring(5))).split(":",2);
            String base=pair[0].equals("primary")?Environment.getExternalStorageDirectory().getAbsolutePath():"/storage/"+pair[0];
            if(path.startsWith(base+"/"+pair[1]+"/"))throw new SecurityException();
        }
        return f;
    }
    private Bitmap decode(File f,int limit)throws Exception{
        if(Build.VERSION.SDK_INT>=28){
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f),(d,info,source)->{
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                double ratio=Math.min(1,(double)limit/Math.max(w,h));
                d.setTargetSize(Math.max(1,(int)(w*ratio)),Math.max(1,(int)(h*ratio)));
            });
        }
        return legacyDecode(f,limit);
    }
    private Bitmap legacyDecode(File f,int limit)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=1;o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(f.getPath(),o);o.inJustDecodeBounds=false;
        while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>limit)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeFile(f.getPath(),o);if(b==null)throw new IOException();return b;
    }
    private String studio(MethodCall call)throws Exception{
        if(Build.VERSION.SDK_INT<29)throw new UnsupportedOperationException();
        String path=call.argument("path");
        List<Number> values=call.argument("matrix");
        float[] color=new float[20];
        for(int i=0;i<20;i++)color[i]=values.get(i).floatValue();
        List<Number> crop=call.argument("crop");
        int turns=call.<Integer>argument("turns");
        boolean flip=call.<Boolean>argument("flip");
        Bitmap src=decode(allowed(path),4096),dst=null;
        try{
            float w=src.getWidth(),h=src.getHeight();
            float left=crop.get(0).floatValue()*w,top=crop.get(1).floatValue()*h;
            int cw=Math.max(1,Math.round(crop.get(2).floatValue()*w));
            int ch=Math.max(1,Math.round(crop.get(3).floatValue()*h));
            dst=Bitmap.createBitmap(turns%2==0?cw:ch,turns%2==0?ch:cw,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(dst);
            canvas.translate(dst.getWidth()/2f,dst.getHeight()/2f);
            canvas.rotate(90*turns);
            canvas.scale(flip?-1:1,1);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            paint.setColorFilter(new ColorMatrixColorFilter(color));
            canvas.drawBitmap(src,-left-cw/2f,-top-ch/2f,paint);
            List<List<Number>> strokes=call.argument("strokes");
            if(strokes!=null&&!strokes.isEmpty()){
                canvas.translate(-left-cw/2f,-top-ch/2f);
                Paint erase=new Paint(Paint.ANTI_ALIAS_FLAG);
                erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                erase.setStrokeCap(Paint.Cap.ROUND);
                for(List<Number> stroke:strokes){
                    erase.setStrokeWidth(stroke.get(0).floatValue()*Math.min(w,h));
                    float x=stroke.get(1).floatValue()*w,y=stroke.get(2).floatValue()*h;
                    canvas.drawPoint(x,y,erase);
                    for(int i=3;i+1<stroke.size();i+=2){
                        float nx=stroke.get(i).floatValue()*w,ny=stroke.get(i+1).floatValue()*h;
                        canvas.drawLine(x,y,nx,ny,erase);x=nx;y=ny;
                    }
                }
                String uri=call.argument("backdrop");
                if(uri==null){
                    Number backdropColor=call.argument("color");
                    canvas.drawColor(backdropColor.intValue(),PorterDuff.Mode.DST_OVER);
                }else{
                    Bitmap bg=background(uri,3072);
                    try{
                        float scale=Math.max(w/bg.getWidth(),h/bg.getHeight());
                        float dx=(w-bg.getWidth()*scale)/2,dy=(h-bg.getHeight()*scale)/2;
                        Paint behind=new Paint(Paint.FILTER_BITMAP_FLAG);
                        behind.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OVER));
                        canvas.drawBitmap(bg,null,new RectF(dx,dy,w-dx,h-dy),behind);
                    }finally{bg.recycle();}
                }
            }
            return publish(dst,"Edit-");
        }finally{src.recycle();if(dst!=null)dst.recycle();}
    }
    private String publish(Bitmap edited,String prefix)throws Exception{
        ContentResolver resolver=app.getContentResolver();Uri uri=null;
        try{
            ContentValues data=new ContentValues();
            String name=prefix+System.currentTimeMillis()+".png";
            data.put(MediaStore.Images.Media.DISPLAY_NAME,name);
            data.put(MediaStore.Images.Media.MIME_TYPE,"image/png");
            data.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/H Gallery");
            data.put(MediaStore.Images.Media.IS_PENDING,1);
            uri=Objects.requireNonNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,data));
            try(OutputStream stream=resolver.openOutputStream(uri)){
                if(!edited.compress(Bitmap.CompressFormat.PNG,100,Objects.requireNonNull(stream)))throw new IOException();
            }
            data.clear();data.put(MediaStore.Images.Media.IS_PENDING,0);
            if(resolver.update(uri,data,null,null)!=1)throw new IOException();
            return "Pictures/H Gallery/"+name;
        }catch(Exception e){if(uri!=null)resolver.delete(uri,null,null);throw e;}
    }
}
