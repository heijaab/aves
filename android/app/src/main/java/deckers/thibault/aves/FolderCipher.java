package deckers.thibault.aves;

import java.io.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

// HGV3: public salt and random file ID, then authenticated metadata and numbered blocks.
// The encrypted length and final EOF check prevent truncation or appended data.
final class FolderCipher {
    static final int BLOCK = 1024 * 1024;
    private static final ThreadLocal<byte[][]> buffers=ThreadLocal.withInitial(
        ()->new byte[][]{new byte[BLOCK+16],new byte[BLOCK+16]});
    static void clearBuffers(){
        for(byte[] b:buffers.get())Arrays.fill(b,(byte)0);
        buffers.remove();
    }
    static final int MAGIC = 0x48475633;
    static final SecureRandom RNG = new SecureRandom();
    static byte[] random(int n) { byte[] b = new byte[n]; RNG.nextBytes(b); return b; }
    static byte[] derive(char[] pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin, salt, 600000, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); Arrays.fill(pin, '\0'); }
    }
    static byte[] salt(DataInputStream in) throws Exception {
        if (in.readInt() != MAGIC) throw new IOException("Unknown file format");
        byte[] b = new byte[32]; in.readFully(b); return b;
    }
    private final SecretKey key;
    private final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    FolderCipher(byte[] master, byte[] id) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(master, "HmacSHA256"));
        key = new SecretKeySpec(mac.doFinal(id), "AES");
    }
    private void initBlock(int mode,long number)throws Exception {
        Cipher c = cipher;
        byte[] nonce = java.nio.ByteBuffer.allocate(12).putInt(MAGIC).putLong(number).array();
        c.init(mode, key, new GCMParameterSpec(128, nonce));
    }
    private byte[] crypt(int mode, long number, byte[] b, int n) throws Exception {
        initBlock(mode,number);
        return cipher.doFinal(b,0,n);
    }
    static void write(InputStream src, OutputStream dest, byte[] master, byte[] salt, String name, long size) throws Exception {
        if (size < 0) throw new IOException();
        DataOutputStream out = new DataOutputStream(dest);
        DataInputStream in = new DataInputStream(src);
        byte[] id = random(32);
        FolderCipher f = new FolderCipher(master, id);
        out.writeInt(MAGIC); out.write(salt); out.write(id);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream meta = new DataOutputStream(bytes);
        meta.writeUTF(name); meta.writeLong(size);
        byte[] header = f.crypt(Cipher.ENCRYPT_MODE, 0, bytes.toByteArray(), bytes.size());
        out.writeInt(header.length); out.write(header);
        byte[] block=buffers.get()[0], output=buffers.get()[1];
        for (long i=1; size>0; i++) {
            int n = (int)Math.min(size, BLOCK);
            in.readFully(block,0,n); f.initBlock(Cipher.ENCRYPT_MODE,i); out.write(output,0,f.cipher.doFinal(block,0,n,output)); size -= n;
        }
        if (in.read()!=-1) throw new IOException("Source changed");
        out.flush();
    }
    static String read(InputStream src, OutputStream dest, byte[] master, byte[] expectedSalt) throws Exception {
        DataInputStream in = new DataInputStream(src);
        if (!MessageDigest.isEqual(salt(in),expectedSalt)) throw new IOException("Different lock");
        byte[] id = new byte[32]; in.readFully(id);
        FolderCipher f = new FolderCipher(master,id);
        int len = in.readInt();
        if (len<26 || len>4096) throw new IOException("Invalid metadata");
        byte[] header = new byte[len]; in.readFully(header);
        DataInputStream meta = new DataInputStream(new ByteArrayInputStream(f.crypt(Cipher.DECRYPT_MODE,0,header,len)));
        String name = meta.readUTF(); long size = meta.readLong();
        if (size<0 || name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.indexOf(0)>=0 || meta.read()!=-1) throw new IOException();
        if (dest==null) return name;
        byte[] block=buffers.get()[0], output=buffers.get()[1];
        for (long i=1;size>0;i++) {
            int n = (int)Math.min(size, BLOCK);
            in.readFully(block,0,n+16); f.initBlock(Cipher.DECRYPT_MODE,i); dest.write(output,0,f.cipher.doFinal(block,0,n+16,output)); size-=n;
        }
        if (in.read()!=-1) throw new IOException("Trailing bytes");
        dest.flush(); return name;
    }
}
