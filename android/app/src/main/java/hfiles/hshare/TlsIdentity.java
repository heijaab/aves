package hfiles.hshare;

import java.net.Socket;
import java.security.PrivateKey;
import java.security.Principal;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.X509ExtendedKeyManager;

/** Expose only the device certificate advertised by discovery. */
final class TlsIdentity extends X509ExtendedKeyManager {
 private static final String ID="hshare";
 private final PrivateKey key;
 final X509Certificate cert;
 TlsIdentity(PrivateKey key,X509Certificate cert) throws Exception {
   if(key==null||cert==null||!"EC".equals(key.getAlgorithm())||!"EC".equals(cert.getPublicKey().getAlgorithm()))
     throw new java.security.KeyStoreException("H Share identity unavailable");
   cert.checkValidity();
   this.key=key;this.cert=cert;
 }
 public String chooseServerAlias(String type,Principal[] issuers,Socket socket){
   return "EC".equals(type)?ID:null;
 }
 public String chooseEngineServerAlias(String type,Principal[] issuers,SSLEngine engine){
   return chooseServerAlias(type,issuers,null);
 }
 public String[] getServerAliases(String type,Principal[] issuers){
   return "EC".equals(type)?new String[]{ID}:null;
 }
 public String[] getClientAliases(String type,Principal[] issuers){return null;}
 public String chooseClientAlias(String[] types,Principal[] issuers,Socket socket){return null;}
 public X509Certificate[] getCertificateChain(String alias){
   return ID.equals(alias)?new X509Certificate[]{cert}:null;
 }
 public PrivateKey getPrivateKey(String alias){return ID.equals(alias)?key:null;}
}
