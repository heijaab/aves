package hfiles.hshare;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.view.*;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;

final class History extends SQLiteOpenHelper {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static History instance;
    static synchronized History get(Context c) {
        if(instance==null)instance=new History(c.getApplicationContext());
        return instance;
    }
    private History(Context c) {
        super(c,"hshare_history.db",null,1);
    }
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE log(id INTEGER PRIMARY KEY,stamp INTEGER,name TEXT,peer TEXT,incoming INTEGER,reason TEXT)");
    }
    public void onUpgrade(SQLiteDatabase db,int from,int to) {
    }
    static final class Entry {
        final long stamp=System.currentTimeMillis();
        final String name,peer,reason;
        final boolean incoming;
        Entry(String n,String p,boolean in,String why) {
            name=n;
            peer=p;
            incoming=in;
            reason=why;
        }
    }
    void run(Runnable job) {
        IO.execute(()-> {
            try {
                job.run();
            }
            catch(RuntimeException e) {
                android.util.Log.w("HShare","History unavailable");
            }
        });
    }
    void save(List<Entry> entries) {
        if(entries.isEmpty())return;
        run(()-> {
            SQLiteDatabase db=getWritableDatabase();
            db.beginTransaction();
            try {
                for(Entry e:entries)db.execSQL("INSERT INTO log(stamp,name,peer,incoming,reason) VALUES(?,?,?,?,?)",
                new Object[] {
                    e.stamp,e.name,e.peer,e.incoming?1:0,e.reason
                });
                db.execSQL("DELETE FROM log WHERE id <= (SELECT max(id)-20000 FROM log)");
                db.setTransactionSuccessful();
            }
            finally {
                db.endTransaction();
            }
        });
    }
    void show(Sheet s) {
        Activity a=s.host;
        LinearLayout body=s.column();
        RadioGroup tabs=new RadioGroup(a);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for(String title:new String[] {
            "Successful","Failed"
        }) {
            RadioButton tab=new RadioButton(a);
            tab.setText(title);
            tab.setId(View.generateViewId());
            tabs.addView(tab,new RadioGroup.LayoutParams(0,s.dp(48),1));
        }
        tabs.setPadding(s.dp(12),0,s.dp(12),0);
        body.addView(tabs);
        ListView list=new ListView(a);
        body.addView(list,new LinearLayout.LayoutParams(-1,s.dp(330)));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("File history").setView(body)
        .setPositiveButton("Done",null).setNeutralButton("Clear history",null).show();
        int success=tabs.getChildAt(0).getId();
        RadioGroup.OnCheckedChangeListener load=(group,id)-> {
            boolean ok=id==success;
            list.setAdapter(null);
            run(()-> {
                ArrayList<String> rows=new ArrayList<>();
                DateFormat time=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
                try(Cursor c=getReadableDatabase().rawQuery("SELECT name,peer,incoming,stamp,reason FROM log WHERE reason IS "+(ok?"NULL":"NOT NULL")+" ORDER BY id DESC",null)) {
                    while(c.moveToNext())rows.add(c.getString(0)+"\n"+(c.getInt(2)==1?"From ":"To ")+c.getString(1)+" · "+time.format(new Date(c.getLong(3)))+(ok?"":"\n"+c.getString(4)));
                }
                catch(RuntimeException e) {
                    rows.add("History unavailable");
                }
                if(rows.isEmpty())rows.add(ok?"No successful transfers yet":"No failed transfers");
                a.runOnUiThread(()-> {
                    if(!dialog.isShowing()||tabs.getCheckedRadioButtonId()!=id)return;
                    list.setAdapter(new ArrayAdapter<String>(dialog.getContext(),android.R.layout.simple_list_item_1,rows) {
                        public View getView(int i,View old,ViewGroup parent) {
                            TextView t=(TextView)super.getView(i,old,parent);
                            t.setSingleLine(false);t.setTextSize(14);t.setPadding(s.dp(20),s.dp(12),s.dp(20),s.dp(12));return t;
                        }
                    });
                });
            });
        };
        tabs.setOnCheckedChangeListener(load);
        tabs.check(success);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->new AlertDialog.Builder(a)
        .setTitle("Clear all transfer history?").setMessage("Your files will stay on this device.")
        .setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,i)-> {
            run(()->getWritableDatabase().delete("log",null,null));
            load.onCheckedChanged(tabs,tabs.getCheckedRadioButtonId());
        }).show());
    }
}
