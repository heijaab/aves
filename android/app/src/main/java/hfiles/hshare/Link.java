package hfiles.hshare;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateException;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.JSONObject;

final class Link implements Closeable {
    static final int PORT=53317, ALT=53318;
    static final String API="/api/localsend/v2/";
    interface Source {
        InputStream open() throws IOException;
    }
    interface UI {
        void peer(String ip, JSONObject info);
        boolean accept(String message) throws Exception;
        void status(String text);
        default void received(String name,String peer,String reason) {
        }
        default void activity(boolean running,int percent) {
        }
        String folder();
        android.content.ContentResolver resolver();
    }
    final UI ui;
    final KeyManager[] keys;
    final JSONObject me;
    final ExecutorService pool=new ThreadPoolExecutor(0,12,15,TimeUnit.SECONDS,new SynchronousQueue<>());
    final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
    volatile SSLServerSocket server;
    volatile MulticastSocket udp;
    volatile boolean closed, cancelled;
    volatile HttpsURLConnection sending;
    volatile Offer current;
    static String id() {
        return UUID.randomUUID().toString();
    }
    static String fingerprint(X509Certificate cert)throws Exception {
        StringBuilder s=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()))s.append(String.format(Locale.US,"%02X",b));
        return s.toString();
    }
    Link(UI u,String name,KeyManager[] km,X509Certificate cert,int port)throws Exception {
        ui=u;
        keys=km;
        me=new JSONObject().put("alias",name).put("version","2.2").put("deviceType","mobile")
        .put("fingerprint",fingerprint(cert)).put("port",port).put("protocol","https").put("download",false);
    }
    void start()throws Exception {
        start(null);
    }
    void start(InetAddress address)throws Exception {
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(keys,null,null);
        SSLServerSocketFactory factory=ctx.getServerSocketFactory();
        try {
            server=(SSLServerSocket)factory.createServerSocket(me.getInt("port"),50,address);
        }
        catch(BindException occupied) {
            server=(SSLServerSocket)factory.createServerSocket(0,50,address);
        }
        me.put("port",server.getLocalPort());
        server.setEnabledProtocols(Arrays.stream(server.getSupportedProtocols())
        .filter(v->v.equals("TLSv1.2")||v.equals("TLSv1.3")).toArray(String[]::new));
        if(closed) {
            server.close();
            return;
        }
        pool.execute(()-> {
            while(!closed)try {
                Socket s=server.accept();
                sockets.add(s);
                try {
                    pool.execute(()->serve(s));
                }
                catch(RejectedExecutionException e) {
                    sockets.remove(s);s.close();
                }
            }
            catch(IOException e) {
                break;
            }
        });
    }
    static MulticastSocket bindDiscovery(int port)throws IOException {
        MulticastSocket socket=new MulticastSocket(null);
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            return socket;
        }
        catch(IOException e) {
            socket.close();
            throw e;
        }
    }
    static MulticastSocket discoverySocket()throws IOException {
        try {
            return bindDiscovery(PORT);
        }
        catch(SocketException busy) {
            try {
                return bindDiscovery(ALT);
            }
            catch(SocketException alsoBusy) {
                return bindDiscovery(0);
            }
        }
    }
    void discover(InetAddress address)throws Exception {
        MulticastSocket m=discoverySocket();
        udp=m;
        if(closed) {
            m.close();
            return;
        }
        m.setTimeToLive(1);
        InetAddress group=InetAddress.getByName("224.0.0.167");
        NetworkInterface wifi=NetworkInterface.getByInetAddress(address);
        if(wifi==null)throw new IOException("Waiting for Wi-Fi");
        m.setNetworkInterface(wifi);
        m.joinGroup(new InetSocketAddress(group,m.getLocalPort()),wifi);
        pool.execute(()-> {
            while(!closed)try {
                DatagramPacket p=new DatagramPacket(new byte[4096],4096);
                m.receive(p);
                JSONObject o=new JSONObject(new String(p.getData(),0,p.getLength(),StandardCharsets.UTF_8));
                if(!address.equals(p.getAddress())&&peer(p.getAddress(),o)&&o.optBoolean("announce",true)) {
                    pool.execute(()-> {
                        try {
                            post(p.getAddress().getHostAddress(),o,"register",me,null,0,false);
                        }
                        catch(Exception ignored) {
                        }
                    });
                }
            }
            catch(Exception ignored) {
                if(m.isClosed())break;
            }
        });
        for(int i=0;i<3&&!closed;i++) {
            if(i>0)Thread.sleep(600);
            announce();
        }
    }
    void announce()throws Exception {
        if(closed)return;
        byte[] data=new JSONObject(me.toString()).put("announce",true).toString().getBytes("UTF-8");
        InetAddress group=InetAddress.getByName("224.0.0.167");
        udp.send(new DatagramPacket(data,data.length,group,PORT));
        if(udp.getLocalPort()!=PORT)udp.send(new DatagramPacket(data,data.length,group,ALT));
    }
    boolean peer(InetAddress address,JSONObject o)throws Exception {
        if(!(address instanceof Inet4Address)||!address.isSiteLocalAddress()||!"https".equals(o.optString("protocol"))||
        !o.optString("fingerprint").matches("(?i)[a-f0-9]{64}")||me.getString("fingerprint").equalsIgnoreCase(o.optString("fingerprint"))||
        o.getInt("port")<1||o.getInt("port")>65535)return false;
        ui.peer(address.getHostAddress(),o);
        return true;
    }
    static String enc(String s)throws Exception {
        return URLEncoder.encode(s,"UTF-8");
    }
    JSONObject post(String ip,JSONObject peer,String path,JSONObject json,Source file,long size,boolean track)throws Exception {
        String pin=peer.getString("fingerprint");
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(keys,new TrustManager[] {
            new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
                public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException {
                    throw new CertificateException();
                }
                public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException {
                    try {
                        c[0].checkValidity();if(!pin.equalsIgnoreCase(fingerprint(c[0])))throw new CertificateException("Peer certificate changed");
                    }
                    catch(Exception e) {
                        throw new CertificateException(e);
                    }
                }
            }
        },null);
        HttpsURLConnection h=(HttpsURLConnection)new URL("https",ip,peer.getInt("port"),API+path).openConnection(Proxy.NO_PROXY);
        h.setSSLSocketFactory(ctx.getSocketFactory());
        h.setHostnameVerifier((host,session)-> {
            try {
                return ip.equals(host)&&pin.equalsIgnoreCase(fingerprint((X509Certificate)session.getPeerCertificates()[0]));
            }
            catch(Exception e) {
                return false;
            }
        });
        h.setInstanceFollowRedirects(false);
        h.setConnectTimeout(5000);
        h.setReadTimeout(track?95000:6000);
        h.setDoOutput(true);
        h.setRequestMethod("POST");
        h.setRequestProperty("Connection","close");
        byte[] data=json==null?new byte[0]:json.toString().getBytes("UTF-8");
        h.setRequestProperty("Content-Type",file==null?"application/json":"application/octet-stream");
        h.setFixedLengthStreamingMode(file==null?data.length:size);
        if(track)sending=h;
        try {
            if(closed||(track&&cancelled))throw new IOException("Cancelled");
            try(OutputStream out=h.getOutputStream()) {
                if(file==null)out.write(data);
                else try(InputStream src=file.open()) {
                    TransferStream.send(src,out,size,progress(uploadLabel),()->cancelled);
                }
            }
            int code=h.getResponseCode();
            if(code!=200)throw new IOException(code==403?"Declined":"Peer returned HTTP "+code);
            if(!path.startsWith("prepare-upload"))return null;
            try(InputStream in=h.getInputStream()) {
                ByteArrayOutputStream buf=new ByteArrayOutputStream();
                for(int b;(b=in.read())>=0;) {
                    if(buf.size()>262144)throw new IOException();
                    buf.write(b);
                }
                return new JSONObject(buf.toString("UTF-8"));
            }
        }
        finally {
            if(track)sending=null;
            h.disconnect();
        }
    }
    TransferStream.Progress progress(String label) {
        return new TransferStream.Progress() {
            long last;
            public void onProgress(long n,long total) {
                long now=System.nanoTime();
                if(now-last>200000000L||n==total) {
                    last=now;
                    ui.status(label);
                    ui.activity(true,(int)(100.0*n/total));
                }
            }
        };
    }
    static final int BATCH=512, MAX_SELECTION=20000;
    private volatile String uploadLabel="Sending";
    // Count serialized UTF-8 metadata as well as files. Leave space for peer info.
    static List<List<String>> batches(JSONObject files,Map<String,Source> sources)throws Exception {
        if(sources.isEmpty()||sources.size()>MAX_SELECTION)throw new IOException("Select 1 to 20,000 files");
        List<List<String>> groups=new ArrayList<>();
        List<String> group=null;
        int used=0;
        for(String key:sources.keySet()) {
            int bytes=new JSONObject().put(key,files.getJSONObject(key)).toString().getBytes("UTF-8").length;
            if(bytes>240*1024)throw new IOException("File details too large");
            if(group==null||group.size()==BATCH||used+bytes>240*1024) {
                group=new ArrayList<>();
                groups.add(group);
                used=0;
            }
            group.add(key);
            used+=bytes;
        }
        return groups;
    }
    void send(String ip,JSONObject peer,JSONObject files,Map<String,Source> sources)throws Exception {
        send(ip,peer,files,sources,id-> {
        });
    }
    void send(String ip,JSONObject peer,JSONObject files,Map<String,Source> sources,java.util.function.Consumer<String> confirmed)throws Exception {
        List<List<String>> groups=batches(files,sources);
        int count=0,index=0,visited=0;
        for(List<String> group:groups) {
            String session=null;
            String prefix=groups.size()>1?"Batch "+(++index)+"/"+groups.size()+" · ":"";
            try {
                if(cancelled||closed)throw new IOException("Cancelled");
                JSONObject part=new JSONObject();
                for(String k:group)part.put(k,files.getJSONObject(k));
                ui.activity(true,-1);
                ui.status(prefix+"Waiting for acceptance…");
                JSONObject result=post(ip,peer,"prepare-upload",new JSONObject().put("info",me).put("files",part),null,0,true);
                session=enc(result.getString("sessionId"));
                JSONObject tokens=result.getJSONObject("files");
                for(String k:group) {
                    if(cancelled||closed)throw new IOException("Cancelled");
                    visited++;
                    if(!tokens.has(k))continue;
                    JSONObject file=part.getJSONObject(k);
                    uploadLabel=prefix+"Sending "+visited+"/"+sources.size()+" · "+file.getString("fileName");
                    ui.status(uploadLabel);
                    post(ip,peer,"upload?sessionId="+session+"&fileId="+enc(k)+"&token="+enc(tokens.getString(k)),null,sources.get(k),file.getLong("size"),true);
                    confirmed.accept(k);
                    count++;
                }
            }
            catch(Exception e) {
                if(session!=null)try {
                    post(ip,peer,"cancel?sessionId="+session,null,null,0,false);
                }
                catch(Exception ignored) {
                }
                if(groups.size()==1)throw e;
                throw new IOException("Sent "+count+"/"+sources.size()+" · "+prefix+(cancelled?"Cancelled":e.getMessage()),e);
            }
        }
        ui.status("Sent "+count+" of "+sources.size()+" files");
    }
    static class Offer {
        final String session=id();
        final Map<String,String> tokens=new ConcurrentHashMap<>();
        final Set<Socket> active=ConcurrentHashMap.newKeySet();
        JSONObject files;
        String ip,alias;
        String dir;
        volatile boolean stopped;
        volatile long touched=System.nanoTime();
        void stop() {
            stopped=true;
            for(Socket s:active)try {
                s.close();
            }
            catch(IOException ignored) {
            }
        }
    }
    void cancel() {
        cancelled=true;
        Offer o=current;
        if(o!=null)o.stop();
        HttpsURLConnection h=sending;
        if(h!=null)h.disconnect();
    }
    public void close() {
        closed=true;
        if(udp!=null)udp.close();
        try {
            if(server!=null)server.close();
        }
        catch(IOException ignored) {
        }
        for(Socket s:sockets)try {
            s.close();
        }
        catch(IOException ignored) {
        }
        pool.shutdownNow();
        cancel();
    }
    static String line(InputStream in)throws IOException {
        StringBuilder s=new StringBuilder();
        while(s.length()<8192) {
            int b=in.read();
            if(b<0)throw new EOFException();
            if(b==10)return s.toString().trim();
            s.append((char)b);
        }
        throw new IOException("Header too long");
    }
    static class Chunks extends InputStream {
        final InputStream in;
        long left;
        boolean end;
        Chunks(InputStream i) {
            in=i;
        }
        public int read()throws IOException {
            byte[] b=new byte[1];
            return read(b,0,1)<0?-1:b[0]&255;
        }
        public int read(byte[] b,int off,int len)throws IOException {
            if(end)return -1;
            if(left==0) {
                left=Long.parseLong(line(in).split(";")[0],16);
                if(left<0)throw new IOException();
                if(left==0) {
                    end=true;
                    return -1;
                }
            }
            int n=in.read(b,off,(int)Math.min(left,len));
            if(n<0)throw new EOFException();
            left-=n;
            if(left==0&&!line(in).isEmpty())throw new IOException();
            return n;
        }
    }
    static void reply(Socket s,int code,JSONObject obj)throws Exception {
        byte[] b=(obj==null?"{}":obj.toString()).getBytes("UTF-8");
        OutputStream out=s.getOutputStream();
        out.write(("HTTP/1.1 "+code+(code==200?" OK":" Error")+"\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: "+b.length+"\r\n\r\n").getBytes("US-ASCII"));
        out.write(b);
        out.flush();
    }
    void serve(Socket s) {
        try {
            s.setSoTimeout(30000);
            InetAddress address=s.getInetAddress();
            if(!address.isSiteLocalAddress()&&!address.isLoopbackAddress())return;
            String ip=address.getHostAddress();
            try {
                ((SSLSocket)s).startHandshake();
            }
            catch(IOException e) {
                if(!closed)ui.status("Incoming TLS failed · "+e.getMessage());
                return;
            }
            InputStream in=new BufferedInputStream(s.getInputStream(),65536);
            String[] request=line(in).split(" ");
            URI uri=URI.create(request[1]);
            Map<String,String> q=new HashMap<>();
            if(uri.getRawQuery()!=null)for(String pair:uri.getRawQuery().split("&")) {
                String[] kv=pair.split("=",2);
                q.put(kv[0],URLDecoder.decode(kv[1],"UTF-8"));
            }
            long len=-1;
            boolean chunk=false;
            for(int i=0;;i++) {
                String h=line(in).toLowerCase(Locale.US);
                if(h.isEmpty())break;
                if(i>64)throw new IOException();
                if(h.startsWith("content-length:"))len=Long.parseLong(h.substring(15).trim());
                if(h.equals("transfer-encoding: chunked"))chunk=true;
                if(h.equals("expect: 100-continue"))s.getOutputStream().write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("US-ASCII"));
            }
            if(chunk)in=new Chunks(in);
            String route=uri.getPath();
            if(route.equals(API+"info")) {
                reply(s,200,me);
                return;
            }
            if(!request[0].equals("POST")) {
                reply(s,405,null);
                return;
            }
            if(route.equals(API+"register")||route.equals(API+"prepare-upload")) {
                ByteArrayOutputStream buf=new ByteArrayOutputStream();
                if(!chunk&&(len<0||len>262144))throw new IOException();
                for(int i=0;chunk||i<len;i++) {
                    int b=in.read();
                    if(b<0&&chunk)break;
                    if(b<0||i>=262144)throw new IOException();
                    buf.write(b);
                }
                JSONObject data=new JSONObject(buf.toString("UTF-8"));
                if(route.endsWith("register")) {
                    peer(address,data);
                    reply(s,200,me);
                    return;
                }
                prepare(s,ip,data);
                return;
            }
            Offer o=current;
            if(o==null||o.stopped||!o.ip.equals(ip)||!o.session.equals(q.get("sessionId"))) {
                reply(s,403,null);
                return;
            }
            if(route.equals(API+"cancel")) {
                o.stop();
                ui.status("Sender cancelled");
                reply(s,200,null);
                return;
            }
            String k=q.get("fileId");
            if(!route.equals(API+"upload")||k==null||!o.tokens.remove(k,q.get("token"))) {
                reply(s,403,null);
                return;
            }
            o.active.add(s);
            boolean saved=false;
            try {
                JSONObject f=o.files.getJSONObject(k);
                long size=f.getLong("size");
                String name=f.getString("fileName");
                if(!chunk&&len!=size)throw new IOException("Wrong upload size");
                android.content.ContentResolver resolver=ui.resolver();
                android.content.ContentValues values=new android.content.ContentValues();
                int slash=name.lastIndexOf('/');
                String leaf=name.substring(slash+1);
                values.put("_display_name",leaf);
                values.put("relative_path",o.dir+"/"+name.substring(0,slash+1));
                values.put("mime_type",Objects.toString(URLConnection.guessContentTypeFromName(leaf),"application/octet-stream"));
                values.put("is_pending",1);
                android.net.Uri target=resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                if(target==null)throw new IOException("Cannot save in Downloads");
                try {
                    try(OutputStream out=resolver.openOutputStream(target)) {
                        if(out==null)throw new IOException("Cannot write file");
                        TransferStream.send(in,out,size,progress("Receiving "+name),()->o.stopped);
                        if(o.stopped||(chunk&&in.read()!=-1))throw new IOException("Incomplete or oversized file");
                    }
                    values.clear();
                    values.put("is_pending",0);
                    if(resolver.update(target,values,null,null)!=1)throw new IOException("Cannot publish file");
                    saved=true;
                } finally {
                    if(!saved)resolver.delete(target,null,null);
                }
                ui.received(name,o.alias,null);
                ui.status("Saved "+name+" in "+o.dir);
                reply(s,200,null);
            }
            catch(Exception ex) {
                if(!saved)ui.received(o.files.getJSONObject(k).getString("fileName"),o.alias,o.stopped?"Cancelled":Objects.toString(ex.getMessage(),"Receive failed"));
                ui.status("Receive failed · "+ex.getMessage());
                throw ex;
            }
            finally {
                o.touched=System.nanoTime();
                o.active.remove(s);
                if(o.active.isEmpty())ui.activity(false,0);
                if(o.tokens.isEmpty()&&o.active.isEmpty())o.stopped=true;
            }
        }
        catch(Exception e) {
            try {
                reply(s,400,null);
            }
            catch(Exception ignored) {
            }
        }
        finally {
            sockets.remove(s);
            try {
                s.close();
            }
            catch(IOException ignored) {
            }
        }
    }
    static void checkPath(String name)throws IOException {
        String[] parts=name.split("/",-1);
        if(parts.length>128||name.length()>4096)throw new IOException("Path too long");
        for(String part:parts)TransferStream.validateFileName(part);
    }
    static Path destination(Path root,String name,boolean create)throws IOException {
        checkPath(name);
        Path current=root;
        String[] parts=name.split("/");
        for(int i=0;i<parts.length-1;i++) {
            current=current.resolve(parts[i]);
            if(create) {
                try {
                    Files.createDirectory(current);
                }
                catch(FileAlreadyExistsException exists) {
                }
            }
            if(Files.exists(current,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(current,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unsafe folder");
            if(create&&!current.toRealPath().startsWith(root))throw new IOException("Outside receive folder");
        }
        return current.resolve(parts[parts.length-1]);
    }
    static String displayName(JSONObject device) {
        String name=device==null?"":device.optString("alias","").replaceAll("[\\p{C}\\p{Z}]+" ," ").trim();
        if(name.isEmpty())return "Nearby device";
        return name.length()>60?name.substring(0,60)+"…":name;
    }
    void prepare(Socket s,String ip,JSONObject data)throws Exception {
        Offer o=new Offer();
        o.files=data.getJSONObject("files");
        o.ip=ip;
        o.alias=displayName(data.optJSONObject("info"));
        if(o.files.length()<1||o.files.length()>BATCH)throw new IOException();
        o.dir=ui.folder();
        checkPath(o.dir);
        Set<String> names=new HashSet<>();
        long bytes=0;
        StringBuilder msg=new StringBuilder(displayName(data.optJSONObject("info"))+" · "+ip+" · "+o.files.length()+" files\n");
        for(Iterator<String> it=o.files.keys();it.hasNext();) {
            String k=it.next();
            JSONObject f=o.files.getJSONObject(k);
            String name=f.getString("fileName");
            long n=f.getLong("size");
            checkPath(name);
            if(n<0||!names.add(name.toLowerCase(Locale.ROOT))) {
                ui.status("Invalid or duplicate file · "+name);
                reply(s,409,null);
                return;
            }
            bytes=Math.addExact(bytes,n);
            msg.append("\n").append(name).append(" · ").append(n).append(" B");
            o.tokens.put(k,id());
        }
        if(bytes>android.os.Environment.getExternalStorageDirectory().getUsableSpace()) {
            reply(s,507,null);
            return;
        }
        synchronized(this) {
            if(current!=null&&!current.stopped&&(!current.active.isEmpty()||System.nanoTime()-current.touched<120000000000L)) {
                reply(s,409,null);
                return;
            }
            current=o;
        }
        try {
            if(!ui.accept(msg+"\n\nSave to "+o.dir+"?")||o.stopped) {
                o.stop();
                reply(s,403,null);
                return;
            }
            o.touched=System.nanoTime();
            reply(s,200,new JSONObject().put("sessionId",o.session).put("files",new JSONObject(o.tokens)));
        }
        catch(Exception e) {
            o.stop();
            throw e;
        }
    }
}
