package deckers.thibault.aves;
import java.io.*;
import java.security.*;
import java.util.Arrays;
public class FolderCipherCheck {
 public static void main(String[] args) throws Exception {
  byte[] salt=FolderCipher.random(32), k=FolderCipher.derive("73472981".toCharArray(),salt);
  for(int n:new int[]{0,1,1048576,3145939}){
   byte[] plain=FolderCipher.random(n);
   ByteArrayOutputStream out=new ByteArrayOutputStream();
   FolderCipher.write(new ByteArrayInputStream(plain),out,k,salt,"फ़ोटो ❤️.mp4",n);
   byte[] enc=out.toByteArray();
   ByteArrayOutputStream result=new ByteArrayOutputStream();
   if(!FolderCipher.read(new ByteArrayInputStream(enc),result,k,salt).equals("फ़ोटो ❤️.mp4")||!Arrays.equals(plain,result.toByteArray()))throw new Error();
   for(int i=0;i<5;i++){
    byte[] bad=Arrays.copyOf(enc,enc.length+(i==0?-1:i==1?1:0));
    if(i==2)bad[bad.length-1]^=1;
    if(i==3)bad[6]^=1;
    try{FolderCipher.read(new ByteArrayInputStream(bad),new ByteArrayOutputStream(),i==4?FolderCipher.random(32):k,salt);throw new Error();}
    catch(IOException|GeneralSecurityException ok){}
   }
   System.out.println(n+" bytes passed");
  }
 }
}
