package hfiles.hshare;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.*;
import java.net.Inet4Address;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.*;
import android.security.keystore.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.JSONObject;

final class Sheet implements Link.UI {
    static final int ITEM=0x48465322;
    public static void menu(Context c,Menu m) {
        if(m!=null&&m.findItem(ITEM)==null)m.add(0,ITEM,99,"H Share").setOnMenuItemClickListener(item-> {
            Panels.show(c);return true;
        });
    }
    LinearLayout box,devices;
    final Dashboard dashboard;
    final Handler timer=new Handler(Looper.getMainLooper());
    final Runnable tick=this::scan;
    final Map<String,Long> seen=new HashMap<>();
    Inet4Address network;
    boolean starting,serviceStarted;
    long lastAnnouncement;
    WifiManager.MulticastLock lock;
    final List<Uri> selection=new ArrayList<>();
    final Map<String,View> peers=new HashMap<>();
    volatile Link link;
    volatile boolean busy,dead,visible;
    volatile String folder;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    int dp(int n) {
        return (int)(n*host.getResources().getDisplayMetrics().density);
    }
    LinearLayout column() {
        LinearLayout l=new LinearLayout(host);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    final Activity host;
    final String deviceName;
    final ScrollView root;
    final SharedPreferences settings;
    Sheet(Activity activity) {

        host=activity;
        deviceName=DeviceName.get(activity);
        settings=activity.getSharedPreferences("hfiles.hshare.Share",0);
        root=new ScrollView(host);
        root.setClickable(true);
        root.setFillViewport(true);
        root.setElevation(dp(6));
        root.setTag(this);
        root.setOnClickListener(v-> {
        });
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {
            }
            public void onViewDetachedFromWindow(View v) {
                if(visible&&!dead)host.getWindow().getDecorView().post(()-> {
                    if(visible&&!dead&&root.getParent()==null&&Panels.isOpen(host))Panels.show(host);
                });
            }
        });
        box=column();
        root.addView(box);
        folder=settings.getString("folder","Download/H Share");
        dashboard=new Dashboard(this);
        showQueue();
    }
    void editFolder() {
        EditText path=new EditText(host);
        path.setText(folder.substring("Download/".length()));
        new AlertDialog.Builder(host).setTitle("Folder inside Downloads").setView(path).setPositiveButton("Save",(d,i)-> {
            String n=path.getText().toString().trim();
            if(n.isEmpty()||n.startsWith("/")||n.contains("..")) {
                status("Enter a relative folder name");return;
            }
            folder="Download/"+n;dashboard.folder.setText(folder);settings.edit().putString("folder",folder).apply();
        }).setNegativeButton("Cancel",null).show();
    }
    boolean queueInternal(ClipData clip) {
        Set<Uri> seenUris=new HashSet<>(selection);
        for(int i=0;i<clip.getItemCount();i++) {
            Uri u=clip.getItemAt(i).getUri();
            if(u!=null && ("file".equals(u.getScheme())||"content".equals(u.getScheme()))&&seenUris.add(u))selection.add(u);
        }
        showQueue();
        return !selection.isEmpty();
    }
    boolean queue(ClipData clip) {
        if(clip==null)return false;
        boolean valid=false;
        for(int i=0;i<clip.getItemCount();i++) {
            Uri u=clip.getItemAt(i).getUri();
            if(u!=null&&"content".equals(u.getScheme())) {
                add(u);
                valid=true;
            }
        }
        showQueue();
        return valid;
    }
    void showQueue() {
        List<String> names=new ArrayList<>();
        for(int i=0;i<Math.min(5,selection.size());i++) {
            Uri u=selection.get(i);
            String name=u.getLastPathSegment();
            if("content".equals(u.getScheme())) {
                try(Cursor cursor=host.getContentResolver().query(u,new String[] {
                    OpenableColumns.DISPLAY_NAME
                },null,null,null)) {
                    if(cursor!=null&&cursor.moveToFirst())name=cursor.getString(0);
                }
                catch(Exception ignored) {
                }
            }
            names.add(name==null?"File":name);
        }
        dashboard.queued(names);
    }
    void add(Uri u) {
        if(u!=null&&"content".equals(u.getScheme())&&!selection.contains(u))selection.add(u);
    }
    public String folder() { return folder; }
    public ContentResolver resolver() { return host.getContentResolver(); }
    Inet4Address wifi() {
        ConnectivityManager cm=host.getSystemService(ConnectivityManager.class);
        for(Network n:cm.getAllNetworks()) {
            NetworkCapabilities caps=cm.getNetworkCapabilities(n);
            if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))continue;
            LinkProperties info=cm.getLinkProperties(n);
            if(info!=null)for(LinkAddress address:info.getLinkAddresses())
            if(address.getAddress() instanceof Inet4Address)return (Inet4Address)address.getAddress();
        }
        return null;
    }
    void scan() {
        timer.removeCallbacks(tick);
        if(dead)return;
        timer.postDelayed(tick,5000);
        if(starting)return;
        Inet4Address now;
        try {
            now=wifi();
        }
        catch(RuntimeException ex) {
            error(ex);
            return;
        }
        if(!Objects.equals(network,now)) {
            stopNetwork();
            network=now;
        }
        if(now==null) {
            status("Waiting for Wi-Fi…");
            return;
        }
        if(link==null) {
            if(visible)startSharing(now);
            return;
        }
        long time=SystemClock.elapsedRealtime();
        for(String key:new ArrayList<>(seen.keySet())) {
            if(time-seen.get(key)>90000) {
                devices.removeView(peers.remove(key));
                seen.remove(key);
                dashboard.updateCount();
            }
        }
        if(!busy&&time-lastAnnouncement>=20000) {
            lastAnnouncement=time;
            Link current=link;
            worker.execute(()-> {
                try {
                    current.announce();
                }
                catch(Exception ex) {
                    host.runOnUiThread(()-> {
                        if(!dead&&link==current)stopNetwork();
                    });
                }
            });
        }
    }
    void stopNetwork() {
        Link previous=link;
        link=null;
        if(previous!=null)new Thread(previous::close).start();
        if(lock!=null&&lock.isHeld())lock.release();
        lock=null;
        if(serviceStarted)host.stopService(new Intent(host,Active.class));
        serviceStarted=false;
        devices.removeAllViews();
        peers.clear();
        seen.clear();
        dashboard.updateCount();
        dashboard.activity(false,0);
    }
    void startSharing(Inet4Address address) {
        starting=true;
        status("Looking for devices on Wi-Fi…");
        try {
            host.startForegroundService(new Intent(host,Active.class));
            serviceStarted=true;
            lock=host.getApplicationContext().getSystemService(WifiManager.class).createMulticastLock("HShare");
            lock.acquire();
        }
        catch(RuntimeException e) {
            stopNetwork();
            starting=false;
            error(e);
            return;
        }
        worker.execute(()-> {
            try {
                KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
                String alias="HShareTLS_EC_v2";
                if(!store.containsAlias(alias)) {
                    KeyPairGenerator g=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                    // Conscrypt can submit the already hashed handshake to AndroidKeyStore.
                    g.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new java.security.spec.ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                    .setCertificateNotAfter(new java.util.Date(4102444800000L)).build());
                    g.generateKeyPair();
                }
                TlsIdentity identity=new TlsIdentity((PrivateKey)store.getKey(alias,null),(X509Certificate)store.getCertificate(alias));
                Link l=new Link(this,deviceName,new KeyManager[] {
                    identity
                },identity.cert,Link.PORT);
                String avatarId=l.me.getString("fingerprint");
                host.runOnUiThread(()-> {
                    if(!dead)dashboard.identify(avatarId);
                });
                link=l;if(dead) {
                    l.close();return;
                }
                l.start(address);
                l.discover(address);
                host.runOnUiThread(()-> {
                    if(dead)return;
                    starting=false;lastAnnouncement=SystemClock.elapsedRealtime();
                    status("Discoverable on Wi-Fi");
                });
            }
            catch(Exception e) {

                host.runOnUiThread(()-> {
                    if(dead)return;
                    starting=false;stopNetwork();error(e);
                });
            }
        });
    }
    public void status(String s) {
        host.runOnUiThread(()-> {
            if(!dead)dashboard.status.setText(s);
        });
    }
    public void activity(boolean running,int percent) {
        host.runOnUiThread(()-> {
            if(!dead)dashboard.activity(running,percent);
        });
    }
    void error(Exception e) {
        status(e.getClass().getSimpleName()+" · "+e.getMessage());
    }
    public void peer(String ip,JSONObject p) {
        host.runOnUiThread(()-> {
            if(dead||link==null)return;
            String key=ip+":"+p.optInt("port");
            if(!peers.containsKey(key)&&peers.size()>=100)return;
            seen.put(key,SystemClock.elapsedRealtime());
            String name=Link.displayName(p);
            View b=peers.get(key);
            String identity=name+"|"+p.optString("fingerprint");
            if(b!=null&&identity.equals(b.getTag()))return;
            if(b!=null)devices.removeView(b);
            b=dashboard.peer(name,ip,p.optString("fingerprint"),v-> {
                if(dead||!visible||busy||link==null||peers.get(key)!=v.getParent())return;
                if(selection.isEmpty()) {
                    status("Choose files before sending");return;
                }
                List<Uri> list=new ArrayList<>(selection);
                busy=true;
                link.cancelled=false;
                activity(true,-1);
                worker.execute(()->sendFiles(ip,p,list));
            });
            b.setTag(identity);peers.put(key,b);dashboard.updateCount();
        });
    }
    public void received(String name,String peer,String reason) {
        History.get(host).save(Collections.singletonList(new History.Entry(name,peer,true,reason)));
    }
    void openReceived() {
        if(dead||!Panels.isOpen(host))return;
        try {
            host.startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch(ActivityNotFoundException ex) {
            status("Open "+folder+" in Files");
        }
    }
    void sendFiles(String ip,JSONObject p,List<Uri> items) {
        Receipts<Uri> receipts=new Receipts<>();
        Map<String,Link.Source> src=new LinkedHashMap<>();
        JSONObject files=new JSONObject();
        Set<String> done=new HashSet<>();
        String failure="Skipped by receiver";
        boolean prepared=false;
        try {
            ContentResolver r=host.getContentResolver();
            Set<String> paths=new HashSet<>();
            for(Uri u:items) {
                if(link.cancelled||dead)throw new IOException("Cancelled");
                if("file".equals(u.getScheme())) {
                    Path selected=Paths.get(u.getPath());
                    if(selected.getParent()==null||Files.isSymbolicLink(selected))throw new IOException("Unsupported selection");
                    if(src.size()%100==0)status("Preparing "+selected.getFileName());
                    try(java.util.stream.Stream<Path> tree=Files.walk(selected)) {
                        Iterator<Path> iter=tree.iterator();
                        while(iter.hasNext()) {
                            if(link.cancelled||dead)throw new IOException("Cancelled");
                            Path file=iter.next();
                            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))continue;
                            if(src.size()>=Link.MAX_SELECTION)throw new IOException("Select up to 20,000 files");
                            String relative=selected.getParent().relativize(file).toString();
                            Link.checkPath(relative);
                            if(!paths.add(relative.toLowerCase(Locale.ROOT)))throw new IOException("Duplicate path: "+relative);
                            String key=Link.id();
                            String type=java.net.URLConnection.guessContentTypeFromName(relative);
                            files.put(key,new JSONObject().put("id",key).put("fileName",relative).put("size",Files.size(file))
                            .put("fileType",Objects.toString(type,"application/octet-stream")));
                            receipts.offer(key,u);
                            src.put(key,()->Files.newInputStream(file));
                        }
                    }
                    continue;
                }
                if(src.size()>=Link.MAX_SELECTION)throw new IOException("Select up to 20,000 files");
                String k=Link.id();
                try(Cursor c=r.query(u,new String[] {
                    OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE
                },null,null,null)) {
                    if(c==null||!c.moveToFirst()||c.isNull(1)||c.getLong(1)<0)throw new IOException("File size unavailable");
                    TransferStream.validateFileName(c.getString(0));
                    String original=c.getString(0), label=original;
                    for(int i=2;!paths.add(label.toLowerCase(Locale.ROOT));i++)label=i+"_"+original;
                    files.put(k,new JSONObject().put("id",k).put("fileName",label).put("size",c.getLong(1))
                    .put("fileType",Objects.toString(r.getType(u),"application/octet-stream")));
                }
                receipts.offer(k,u);
                src.put(k,()->r.openInputStream(u));
            }
            if(src.isEmpty())throw new IOException("No regular files in selection");
            prepared=true;
            link.send(ip,p,files,src,id-> {
                done.add(id);receipts.confirmed(id);
            });
        }
        catch(Exception e) {
            failure=Objects.toString(e.getMessage(),e.getClass().getSimpleName());
            if(failure.endsWith("HTTP 409")) {
                failure="Receiver conflict · Check for duplicate files or another active transfer.";
                status(failure);
            }
            else error(e);
        }
        finally {
            String peer=Link.displayName(p);
            List<History.Entry> log=new ArrayList<>();
            if(prepared) {
                for(String id:src.keySet())log.add(new History.Entry(files.optJSONObject(id).optString("fileName"),peer,false,done.contains(id)?null:failure));
            }
            else {
                for(Uri item:items)log.add(new History.Entry(Objects.toString(item.getLastPathSegment(),"File"),peer,false,failure));
            }
            History.get(host).save(log);
            Set<Uri> sent=receipts.complete();
            host.runOnUiThread(()-> {
                busy=false;
                if(dead)return;
                dashboard.activity(false,0);
                if(selection.removeAll(sent))showQueue();
            });
        }
    }
    public boolean accept(String message)throws Exception {
        if(!visible)return false;
        ArrayBlockingQueue<Boolean> answer=new ArrayBlockingQueue<>(1);
        AlertDialog[] dlg=new AlertDialog[1];
        host.runOnUiThread(()-> {
            if(dead||!visible||host.isFinishing()||host.isDestroyed()) {
                answer.offer(false);return;
            }
            dlg[0]=new AlertDialog.Builder(host).setTitle("Receive files?").setMessage(message)
            .setPositiveButton("Accept",(d,i)->answer.offer(true)).setNegativeButton("Decline",(d,i)->answer.offer(false))
            .setOnCancelListener(d->answer.offer(false)).show();
        });
        try {
            return Boolean.TRUE.equals(answer.poll(75,TimeUnit.SECONDS));
        }
        finally {
            host.runOnUiThread(()-> {
                if(dlg[0]!=null&&!host.isDestroyed()&&dlg[0].isShowing())dlg[0].dismiss();
            });
        }
    }
    void dispose() {
        visible=false;
        dead=true;
        root.setTag(null);
        if(root.getParent() instanceof ViewGroup)((ViewGroup)root.getParent()).removeView(root);
        timer.removeCallbacks(tick);
        worker.shutdownNow();
        stopNetwork();
    }
}
