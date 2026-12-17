package deckers.thibault.aves;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;
import ai.onnxruntime.*;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import com.google.mlkit.vision.label.*;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import io.flutter.plugin.common.*;

public final class OfflineAI implements MethodChannel.MethodCallHandler {
    private final Context app;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final HashMap<String,OrtSession> sessions=new HashMap<>();
    private final List<float[]> people=new ArrayList<>();
    private final Map<String,float[]> images=new HashMap<>();
    private TextRecognizer reader;
    private FaceDetector detector;
    private ImageLabeler labeler;
    private JSONObject vocab;
    private final Map<String,Integer> merges=new HashMap<>();
    public OfflineAI(Context c){app=c.getApplicationContext();}
    @Override public void onMethodCall(MethodCall call,MethodChannel.Result reply){
        worker.execute(()->{
            try{
                Object result;
                String arg=call.arguments instanceof String?(String)call.arguments:"";
                switch(call.method){
                    case "preview": case "foreground":{
                        boolean auto=call.method.equals("foreground");
                        Bitmap source=auto?decode(allowed(arg),1440):background(arg,1280);
                        Bitmap preview=null;
                        try(ByteArrayOutputStream stream=new ByteArrayOutputStream()){
                            preview=auto?cut(source):source;
                            if(!preview.compress(Bitmap.CompressFormat.PNG,100,stream))throw new IOException();
                            result=stream.toByteArray();
                        }finally{if(preview!=null&&preview!=source)preview.recycle();source.recycle();}
                        break;
                    }
                    case "studio": result=studio(call);break;
                    case "clear": release();result=null;break;
                    case "search": result=search(arg);break;
                    case "scan": result=scan(arg);break;
                    case "cut": case "enhance": result=edit(arg,call.method.equals("cut"));break;
                    default:ui.post(reply::notImplemented);return;
                }
                ui.post(()->reply.success(result));
            }catch(Exception|LinkageError|OutOfMemoryError e){
                ui.post(()->reply.error("local",diagnosis(call.method,e),null));
            }
        });
    }
    private static String diagnosis(String stage,Throwable e){
        while(e.getCause()!=null && e.getCause()!=e)e=e.getCause();
        StackTraceElement[] trace=e.getStackTrace();
        return stage+" • "+e.getClass().getSimpleName()+(trace.length==0?"":" at "+trace[0].getMethodName()+" "+trace[0].getLineNumber());
    }
    private void release(){
        for(OrtSession s:sessions.values())try{s.close();}catch(Exception ignored){}
        sessions.clear();images.clear();people.clear();vocab=null;merges.clear();
        if(reader!=null)reader.close();if(detector!=null)detector.close();if(labeler!=null)labeler.close();
        reader=null;detector=null;labeler=null;
    }
    private OrtSession session(String name)throws Exception{
        OrtSession s=sessions.get(name);
        if(s==null){
            OrtEnvironment env=OrtEnvironment.getEnvironment();
            try(android.content.res.AssetFileDescriptor fd=app.getAssets().openFd("hg/"+name+".onnx");
                FileInputStream in=new FileInputStream(fd.getFileDescriptor());
                OrtSession.SessionOptions opts=new OrtSession.SessionOptions()){
                opts.setIntraOpNumThreads(2);opts.setInterOpNumThreads(1);
                opts.setMemoryPatternOptimization(false);
                ByteBuffer model=in.getChannel().map(FileChannel.MapMode.READ_ONLY,fd.getStartOffset(),fd.getLength());
                s=env.createSession(model.order(ByteOrder.nativeOrder()),opts);
                sessions.put(name,s);
            }catch(Exception mapped){
                File model=File.createTempFile("hg-", ".onnx",app.getCacheDir());
                try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()){
                    try(InputStream source=app.getAssets().open("hg/"+name+".onnx");
                        OutputStream out=new FileOutputStream(model)){
                        byte[] buf=new byte[131072];int n;
                        while((n=source.read(buf))!=-1)out.write(buf,0,n);
                    }
                    opts.setIntraOpNumThreads(2);opts.setInterOpNumThreads(1);
                    s=env.createSession(model.getAbsolutePath(),opts);
                    sessions.put(name,s);
                }finally{model.delete();}
            }
        }
        return s;
    }
    private float[] infer(String name,float[] data,int channels,int side)throws Exception{
        OrtSession s=session(name);
        try(OnnxTensor t=OnnxTensor.createTensor(OrtEnvironment.getEnvironment(),FloatBuffer.wrap(data),new long[]{1,channels,side,side});
            OrtSession.Result r=s.run(Collections.singletonMap(s.getInputNames().iterator().next(),t))){
            FloatBuffer b=((OnnxTensor)r.get(0)).getFloatBuffer();
            float[] result=new float[b.remaining()];b.get(result);return result;
        }
    }
    private static float[] norm(float[] x){
        double n=0;for(float f:x)n+=f*f;
        float d=(float)Math.sqrt(Math.max(n,1e-12));for(int i=0;i<x.length;i++)x[i]/=d;
        return x;
    }
    private static double dot(float[] a,float[] b){
        double sum=0;for(int i=0;i<a.length;i++)sum+=a[i]*b[i];return sum;
    }
    private int[] pixels(Bitmap b,int w,int h){
        Bitmap small=Bitmap.createScaledBitmap(b,w,h,true);
        int[] out=new int[w*h];small.getPixels(out,0,w,0,0,w,h);
        if(small!=b)small.recycle();return out;
    }
    private float[] rgb(Bitmap b,int side,float[] mean,float[] scale){
        int[] p=pixels(b,side,side);float[] x=new float[p.length*3];
        for(int c=0;c<3;c++)for(int i=0;i<p.length;i++)
            x[c*p.length+i]=(((p[i]>>(16-c*8))&255)-mean[c])/scale[c];
        return x;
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
    private static int gray(int p){return (77*Color.red(p)+150*Color.green(p)+29*Color.blue(p))>>8;}
    private double sharpness(Bitmap b){
        int[] p=pixels(b,192,192);long sum=0;
        for(int y=1;y<191;y++)for(int x=1;x<191;x++){
            int i=y*192+x,v=4*gray(p[i])-gray(p[i-1])-gray(p[i+1])-gray(p[i-192])-gray(p[i+192]);
            sum+=v*v;
        }
        return sum/36100.0;
    }
    private long dhash(Bitmap b){
        int[] p=pixels(b,9,8);long h=0;
        for(int y=0;y<8;y++)for(int x=0;x<8;x++){int i=y*9+x;h=(h<<1)|(gray(p[i])>gray(p[i+1])?1:0);}
        return h;
    }
    private String digest(File f)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(FileInputStream in=new FileInputStream(f)){
            byte[] data=new byte[65536];int n;while((n=in.read(data))!=-1)md.update(data,0,n);
        }
        return android.util.Base64.encodeToString(md.digest(),2);
    }
    private int person(Bitmap b,Face face)throws Exception{
        FaceLandmark a=face.getLandmark(FaceLandmark.LEFT_EYE),z=face.getLandmark(FaceLandmark.RIGHT_EYE);
        if(a==null||z==null)return -1;
        PointF l=a.getPosition(),r=z.getPosition();if(l.x>r.x){PointF temp=l;l=r;r=temp;}
        if(r.x-l.x<9)return -1;
        Matrix matrix=new Matrix();
        matrix.setPolyToPoly(new float[]{l.x,l.y,r.x,r.y},0,new float[]{38.3f,51.7f,73.5f,51.5f},0,2);
        Bitmap crop=Bitmap.createBitmap(112,112,Bitmap.Config.ARGB_8888);
        new Canvas(crop).drawBitmap(b,matrix,new Paint(Paint.FILTER_BITMAP_FLAG));
        float[] v=norm(infer("face",rgb(crop,112,new float[3],new float[]{1,1,1}),3,112));
        crop.recycle();
        int best=-1;double score=.46;
        for(int i=0;i<people.size();i++){double sim=dot(v,people.get(i));if(sim>score){score=sim;best=i;}}
        if(best<0){best=people.size();people.add(v);}
        return best+1;
    }
    private Map<String,Object> scan(String path)throws Exception{
        File f=allowed(path);Bitmap b;
        try{b=decode(f,1280);}catch(Exception failed){
            b=legacyDecode(f,1280);
        }
        try{

            Map<String,Object> row=new HashMap<>();
            row.put("digest",digest(f));row.put("blur",sharpness(b)<85);
            row.put("hash",dhash(b));row.put("ratio",(double)b.getWidth()/b.getHeight());
            List<String> tags=new ArrayList<>(), warnings=new ArrayList<>();
            List<Integer> ids=new ArrayList<>();
            row.put("tags",tags);row.put("people",ids);row.put("text","");row.put("warnings",warnings);
            try{
                if(labeler==null)labeler=ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);
                for(ImageLabel t:Tasks.await(labeler.process(InputImage.fromBitmap(b,0))))
                    if(t.getConfidence()>=.64f)tags.add(t.getText());
            }catch(Exception|LinkageError e){warnings.add(diagnosis("Labels",e));}
            try{
                if(reader==null)reader=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
                row.put("text",Tasks.await(reader.process(InputImage.fromBitmap(b,0))).getText());
            }catch(Exception|LinkageError e){warnings.add(diagnosis("OCR",e));}
            try{
                if(detector==null)detector=FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build());
                for(Face face:Tasks.await(detector.process(InputImage.fromBitmap(b,0)))){
                    int id=person(b,face);if(id>0)ids.add(id);
                }
            }catch(Exception|LinkageError e){warnings.add(diagnosis("Faces",e));}
            try{
            int w=b.getWidth(),h=b.getHeight(),side=Math.min(w,h);
            Bitmap center=Bitmap.createBitmap(b,(w-side)/2,(h-side)/2,side,side);
            float[] v=rgb(center,224,new float[]{122.77f,116.75f,104.09f},new float[]{68.5f,66.63f,70.32f});
            if(center!=b)center.recycle();
            images.put(path,norm(infer("vision",v,3,224)));
            }catch(Exception|LinkageError e){warnings.add(diagnosis("Visual search",e));}
            return row;
        }finally{b.recycle();}
    }

    private long[] tokens(String query)throws Exception{
        if(vocab==null){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=app.getAssets().open("hg/tokenizer.json")){
                byte[] buf=new byte[65536];int n;while((n=in.read(buf))>0)out.write(buf,0,n);
            }
            JSONObject model=new JSONObject(out.toString("UTF-8")).getJSONObject("model");
            JSONArray ranks=model.getJSONArray("merges");
            for(int i=0;i<ranks.length();i++){
                Object v=ranks.get(i);
                merges.put(v instanceof JSONArray?((JSONArray)v).getString(0)+" "+((JSONArray)v).getString(1):v.toString(),i);
            }
            vocab=model.getJSONObject("vocab");
        }
        char[] byteMap=new char[256];int next=256;
        for(int i=0;i<256;i++)byteMap[i]=(char)((i>=33&&i<=126)||(i>=161&&i<=172)||i>=174?i:next++);
        long[] ids=new long[77];int n=0;ids[n++]=49406;
        Matcher words=Pattern.compile("'s|'t|'re|'ve|'m|'ll|'d|\\p{L}+|\\p{N}|[^\\s\\p{L}\\p{N}]+").matcher(query.toLowerCase(Locale.ROOT));
        while(words.find()&&n<76){
            List<String> pieces=new ArrayList<>();
            for(byte b:words.group().getBytes(StandardCharsets.UTF_8))pieces.add(String.valueOf(byteMap[b&255]));
            int last=pieces.size()-1;pieces.set(last,pieces.get(last)+"</w>");
            while(pieces.size()>1){
                int best=Integer.MAX_VALUE,pos=-1;
                for(int i=0;i+1<pieces.size();i++){
                    Integer rank=merges.get(pieces.get(i)+" "+pieces.get(i+1));
                    if(rank!=null&&rank<best){best=rank;pos=i;}
                }
                if(pos<0)break;
                pieces.set(pos,pieces.get(pos)+pieces.remove(pos+1));
            }
            for(String piece:pieces)if(n<76)ids[n++]=vocab.getInt(piece);
        }
        ids[n++]=49407;return Arrays.copyOf(ids,n);
    }
    private float[] embed(String query)throws Exception{
        long[] ids=tokens(query);
        try(OnnxTensor input=OnnxTensor.createTensor(OrtEnvironment.getEnvironment(),new long[][]{ids});
            OrtSession.Result result=session("text").run(Collections.singletonMap("input_ids",input))){
            return norm(((float[][])result.get(0).getValue())[0]);
        }
    }
    private Map<String,Double> search(String query)throws Exception{
        Map<String,Double> scores=new HashMap<>();
        if(images.isEmpty())return scores;
        float[] raw=embed(query),caption=embed("a photo of "+query);
        double best=-1,sum=0;
        for(Map.Entry<String,float[]> e:images.entrySet()){
            double score=.55*dot(raw,e.getValue())+.45*dot(caption,e.getValue());
            if(!Double.isFinite(score))continue;
            scores.put(e.getKey(),score);best=Math.max(best,score);sum+=score;
        }
        double threshold=Math.max(.225,best-.047);
        if(scores.size()>20)threshold=Math.max(threshold,Math.min(best-.012,sum/scores.size()+.015));
        Iterator<Double> it=scores.values().iterator();
        while(it.hasNext())if(it.next()<threshold)it.remove();
        return scores;
    }
    private static int clip(float v){return Math.min(255,Math.max(0,Math.round(v)));}
    private Bitmap cut(Bitmap b)throws Exception{
        float[] data=rgb(b,320,new float[]{123.675f,116.28f,103.53f},new float[]{58.395f,57.12f,57.375f});
        float[] mask=infer("mask",data,3,320);
        float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
        for(float x:mask){lo=Math.min(lo,x);hi=Math.max(hi,x);}
        if(hi-lo<.01f)throw new IOException("No foreground");
        int[] alpha=new int[mask.length];
        for(int i=0;i<mask.length;i++)alpha[i]=Color.argb(clip(255*(mask[i]-lo)/(hi-lo)),255,255,255);
        Bitmap matte=Bitmap.createBitmap(alpha,320,320,Bitmap.Config.ARGB_8888);
        Bitmap out=b.copy(Bitmap.Config.ARGB_8888,true);out.setHasAlpha(true);
        Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        new Canvas(out).drawBitmap(matte,null,new Rect(0,0,b.getWidth(),b.getHeight()),paint);
        matte.recycle();return out;
    }
    private Bitmap enhance(Bitmap b)throws Exception{
        int w=b.getWidth(),h=b.getHeight();
        Bitmap out=Bitmap.createScaledBitmap(b,w*3,h*3,true).copy(Bitmap.Config.ARGB_8888,true);
        int[] src=pixels(b,w,h);
        float[] y=new float[224*224];
        for(int top=0;top<h;top+=208)for(int left=0;left<w;left+=208){
            for(int j=0;j<224;j++)for(int i=0;i<224;i++){
                int xx=Math.max(0,Math.min(w-1,left+i-8)),yy=Math.max(0,Math.min(h-1,top+j-8));
                y[j*224+i]=gray(src[yy*w+xx])/255f;
            }
            float[] sr=infer("detail",y,1,224);
            int tw=Math.min(w-left,208)*3,th=Math.min(h-top,208)*3;
            int[] tile=new int[tw*th];out.getPixels(tile,0,tw,left*3,top*3,tw,th);
            for(int j=0;j<th;j++)for(int i=0;i<tw;i++){
                int k=j*tw+i,p=tile[k];float d=sr[(j+24)*672+i+24]*255-gray(p);
                tile[k]=Color.argb(Color.alpha(p),clip(Color.red(p)+d),clip(Color.green(p)+d),clip(Color.blue(p)+d));
            }
            out.setPixels(tile,0,tw,left*3,top*3,tw,th);
        }
        return out;
    }
    private Bitmap background(String uri,int limit)throws Exception{
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.getContentResolver(),Uri.parse(uri)),(d,info,src)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double ratio=Math.min(1,(double)limit/Math.max(w,h));
            d.setTargetSize(Math.max(1,(int)(w*ratio)),Math.max(1,(int)(h*ratio)));
        });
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
        boolean auto=Boolean.TRUE.equals(call.argument("auto"));
        Bitmap src=decode(allowed(path),auto?3072:4096),dst=null;
        try{
            if(auto){
                Bitmap subject=cut(src);
                src.recycle();src=subject;
            }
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
            if(strokes!=null&&(auto||!strokes.isEmpty())){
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
    private String edit(String path,boolean remove)throws Exception{
        if(Build.VERSION.SDK_INT<29)throw new UnsupportedOperationException();
        Bitmap src=decode(allowed(path),remove?3072:1280);
        Bitmap edited=null;
        try{
            edited=remove?cut(src):enhance(src);
            return publish(edited,remove?"Cutout-":"Enhanced-");
        }finally{src.recycle();if(edited!=null)edited.recycle();}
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
