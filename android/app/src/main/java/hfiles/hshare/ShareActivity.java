package hfiles.hshare;
import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
class Panels {
    static boolean isOpen(Activity a) {
        return !a.isFinishing()&&!a.isDestroyed();
    }
    static void show(Context c) {
        c.startActivity(new Intent(c,ShareActivity.class));
    }
    static void close(Activity a) {
        a.finish();
    }
}
public class ShareActivity extends Activity {
    private static final java.util.Map<String,java.util.List<String>> pending=new java.util.concurrent.ConcurrentHashMap<>();
    public static void launch(Activity host,java.util.List<String> uris) {
        String key=java.util.UUID.randomUUID().toString();
        pending.put(key,uris);
        try {
            host.startActivity(new Intent(host,ShareActivity.class).putExtra("queue",key));
        } catch(RuntimeException ex) {
            pending.remove(key);
            throw ex;
        }
    }
    Sheet s;
    protected void onCreate(Bundle b) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(b);
        if(getIntent().getBooleanExtra("cloud",false)) {
            if(b==null)pick(false);
            return;
        }
        s=new Sheet(this);
        String key=getIntent().getStringExtra("queue");
        java.util.List<String> items=key==null?null:pending.remove(key);
        if(items!=null) {
            for(String item:items)s.add(android.net.Uri.parse(item));
            s.showQueue();
        }
        if(getIntent().getClipData()!=null) {
            s.queue(getIntent().getClipData());
            s.showQueue();
        }
        if(getIntent().getData()!=null) {
            s.add(getIntent().getData());
            s.showQueue();
        }
        LinearLayout l=s.column();
        l.setOnApplyWindowInsetsListener((v,i)-> {
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        l.addView(s.root,new LinearLayout.LayoutParams(-1,0,1));
        Button add=new Button(this);
        add.setText("Add files");
        add.setOnClickListener(v->pick(true));
        l.addView(add);
        setContentView(l);
        s.visible=true;
        s.scan();
    }
    void pick(boolean multi) {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi),1);
        }
        catch(ActivityNotFoundException e) {
            Toast.makeText(this,"No document provider available",1).show();
            if(!multi)finish();
        }
    }
    protected void onActivityResult(int q,int r,Intent i) {
        super.onActivityResult(q,r,i);
        if(s==null) {
            if(r==RESULT_OK&&i!=null&&i.getData()!=null)try {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(i.getData(),getContentResolver().getType(i.getData())).addFlags(1));
            }
            catch(Exception e) {
                Toast.makeText(this,"No viewer available",1).show();
            }
            finish();
            return;
        }
        if(r!=RESULT_OK||i==null)return;
        s.add(i.getData());
        ClipData c=i.getClipData();
        if(c!=null)for(int j=0;j<c.getItemCount();j++)s.add(c.getItemAt(j).getUri());
        s.showQueue();
    }
    protected void onDestroy() {
        if(s!=null)s.dispose();
        super.onDestroy();
    }
}
