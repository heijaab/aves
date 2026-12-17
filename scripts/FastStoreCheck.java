package deckers.thibault.aves;
import java.io.*;
import java.util.*;
import java.nio.file.Files;

public final class FastStoreCheck implements FastStore.PublicFiles {
    final Map<String,byte[]> data=new LinkedHashMap<>();
    boolean interrupt,damage;
    public InputStream open(String path)throws Exception{return new ByteArrayInputStream(Objects.requireNonNull(data.get(path)));}
    public boolean exists(String path){return data.containsKey(path);}
    public void remove(String path){data.remove(path);}
    public void publish(String path,File copy)throws Exception{
        if(data.containsKey(path))throw new AssertionError();
        data.put(path,damage?new byte[]{9}:Files.readAllBytes(copy.toPath()));
    }
    public void progress(String phase,int done,int total)throws Exception{
        if(interrupt&&phase.equals("Verifying originals")&&done==1)throw new IOException();
    }
    interface Operation {void run()throws Exception;}
    static void rejects(Operation operation)throws Exception{
        try{operation.run();throw new AssertionError("Expected failure");}catch(IOException ok){}
    }
    static void require(boolean test){if(!test)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        FastStoreCheck c=new FastStoreCheck();
        File dir=Files.createTempDirectory("fast-test").toFile();
        FastStore store=new FastStore(new File(dir,"album"),c);
        byte[] original=new byte[2097165];new Random(5).nextBytes(original);
        String name="sub/फ़ोटो.jpg";
        c.data.put(name,original);c.data.put("empty",new byte[0]);
        Map<String,Long> sizes=new LinkedHashMap<>();sizes.put(name,(long)original.length);sizes.put("empty",0L);
        rejects(()->FastStore.safe("../escape"));
        rejects(()->store.move(Collections.singletonMap(name,1L)));
        require(c.data.size()==2&&!store.root.exists());
        c.interrupt=true;rejects(()->store.move(sizes));c.interrupt=false;
        require(c.data.size()==1&&store.paths().size()==2);
        store.restore();
        require(!store.root.exists()&&Arrays.equals(c.data.get(name),original));
        store.move(sizes);require(c.data.isEmpty());
        c.data.put(name,new byte[]{3});rejects(store::restore);
        require(c.data.get(name)[0]==3&&store.paths().size()==2);
        c.data.remove(name);c.damage=true;rejects(store::restore);
        require(store.paths().size()==2);
        c.damage=false;c.data.remove(name);store.restore();
        require(!store.root.exists()&&Arrays.equals(c.data.get(name),original)&&c.data.get("empty").length==0);
        require(dir.delete());
        System.out.println("Fast Lock round trip, path checks, interrupted move, collision and corruption tests passed");
    }
}
