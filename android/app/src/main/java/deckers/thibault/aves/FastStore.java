package deckers.thibault.aves;

import java.io.*;
import java.security.*;
import java.util.*;
import java.nio.file.Files;

// The private directory mirrors relative file paths. Only publish complete copies.
final class FastStore {
    interface PublicFiles {
        InputStream open(String path)throws Exception;
        boolean exists(String path)throws Exception;
        void remove(String path)throws Exception;
        void publish(String path,File privateCopy)throws Exception;
        void progress(String phase,int done,int total)throws Exception;
    }
    final File root;
    final PublicFiles files;
    FastStore(File root,PublicFiles files){this.root=root;this.files=files;}

    static String safe(String path)throws IOException{
        for(String name:path.split("/",-1)){
            if(name.isEmpty()||name.equals(".")||name.equals("..")||name.indexOf(0)>=0)
                throw new IOException("Invalid relative path");
        }
        return path;
    }
    static byte[] transfer(InputStream source,OutputStream target)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        byte[] block=new byte[131072];
        try(InputStream in=source){
            int n;
            while((n=in.read(block))!=-1){
                if(target!=null)target.write(block,0,n);
                md.update(block,0,n);
            }
            if(target!=null)target.flush();
            return md.digest();
        }finally{Arrays.fill(block,(byte)0);}
    }
    static byte[] digest(File f)throws Exception{return transfer(new FileInputStream(f),null);}
    static void same(byte[] a,byte[] b)throws IOException{
        if(!MessageDigest.isEqual(a,b))throw new IOException("Different content");
    }
    private static void cleanStage(File f)throws IOException{
        if(!f.exists())return;
        if(Files.isSymbolicLink(f.toPath()))throw new IOException();
        if(f.isDirectory())for(File child:Objects.requireNonNull(f.listFiles()))cleanStage(child);
        if(!f.delete())throw new IOException();
    }
    void move(Map<String,Long> items)throws Exception{
        if(items.isEmpty()||root.exists())throw new IOException();
        File stage=new File(root.getParentFile(),root.getName()+".pending");
        cleanStage(stage);
        if(!stage.mkdirs())throw new IOException();
        Map<String,byte[]> hashes=new LinkedHashMap<>();
        try{
            for(String path:items.keySet()){
                files.progress("Copying",hashes.size(),items.size());
                File out=new File(stage,safe(path));
                File dir=out.getParentFile();
                if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
                if(!out.createNewFile())throw new IOException();
                byte[] hash;
                try(FileOutputStream stream=new FileOutputStream(out)){
                    hash=transfer(files.open(path),stream);
                    stream.getFD().sync();
                }
                if(out.length()!=items.get(path))throw new IOException();
                same(hash,digest(out));
                hashes.put(path,hash);
            }
            if(root.exists()||!stage.renameTo(root))throw new IOException();
        }finally{if(stage.exists())cleanStage(stage);}
        int done=0;
        for(String path:items.keySet()){
            files.progress("Verifying originals",done++,items.size());
            same(hashes.get(path),transfer(files.open(path),null));
            files.remove(path);
        }
    }
    List<String> paths()throws IOException{
        List<String> result=new ArrayList<>();
        collect(root,"",result);
        Collections.sort(result,String.CASE_INSENSITIVE_ORDER);
        return result;
    }
    private void collect(File dir,String prefix,List<String> result)throws IOException{
        File[] list=dir.listFiles();
        if(list==null)throw new IOException();
        for(File f:list){
            if(Files.isSymbolicLink(f.toPath()))throw new IOException();
            if(f.isDirectory())collect(f,prefix+f.getName()+"/",result);
            else result.add(safe(prefix+f.getName()));
        }
    }
    void restore()throws Exception{
        List<String> paths=paths();
        int done=0;
        for(String path:paths){
            files.progress("Restoring",done++,paths.size());
            File original=new File(root,path);
            if(!files.exists(path))files.publish(path,original);
            same(digest(original),transfer(files.open(path),null));
        }
        done=0;
        for(String path:paths){
            files.progress("Checking restored copies",done++,paths.size());
            File original=new File(root,path);
            same(digest(original),transfer(files.open(path),null));
            if(!original.delete())throw new IOException();
        }
        removeEmpty(root);
    }
    private void removeEmpty(File dir)throws IOException{
        for(File child:Objects.requireNonNull(dir.listFiles())){
            if(!child.isDirectory()||Files.isSymbolicLink(child.toPath()))throw new IOException();
            removeEmpty(child);
        }
        if(!dir.delete())throw new IOException();
    }
}
