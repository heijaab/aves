package deckers.thibault.aves;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.security.keystore.*;
import android.text.InputType;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public final class FolderLockActivity extends Activity {
    private static final String EXT=".hgv3";
    private static final AtomicBoolean running=new AtomicBoolean();
    private SharedPreferences prefs;
    private Uri tree;
    private String label;
    private TextView status;
    private boolean busy;
    private final List<Item> plain=new ArrayList<>(), sealed=new ArrayList<>();
    private byte[] salt;
    private static final class Item {
        Uri parent, uri; String name; long size;
        Item(Uri p, Uri u, String n, long s){ parent=p; uri=u; name=n; size=s; }
    }
    private String token(){return Base64.encodeToString(salt,Base64.NO_WRAP|Base64.URL_SAFE);}
    private void page(String title, String info) {
        LinearLayout box=new LinearLayout(this);
        int pad=(int)(24*getResources().getDisplayMetrics().density);
        box.setOrientation(LinearLayout.VERTICAL); box.setPadding(pad,pad*3,pad,pad*2);
        box.setId(android.R.id.list);
        TextView heading=new TextView(this); heading.setText(title); heading.setTextSize(24);
        heading.setTextColor(Color.rgb(50,56,105)); box.addView(heading);
        status=new TextView(this); status.setText(info); status.setTextSize(16);
        status.setPadding(0,pad,0,pad); box.addView(status);
        ScrollView scroll=new ScrollView(this); scroll.addView(box); setContentView(scroll);
    }
    private void add(View v){((LinearLayout)findViewById(android.R.id.list)).addView(v);}
    private void button(String text, Runnable click){
        Button b=new Button(this); b.setText(text); b.setAllCaps(false); b.setOnClickListener(v->click.run()); add(b);
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prefs=getSharedPreferences("manual_folders",MODE_PRIVATE);
        if(Build.VERSION.SDK_INT<26){message("Android 8 or later is required.");return;}
        String path=getIntent().getStringExtra("album");
        if(path!=null){selectAlbum(path);return;}
        String uri=getIntent().getStringExtra("folder");
        if(uri==null) pick(); else inspect(Uri.parse(uri));
    }
    private String requestedId;
    private static final String AUTHORITY="com.android.externalstorage.documents";
    private void selectAlbum(String path){
        String primary=Environment.getExternalStorageDirectory().getAbsolutePath()+"/";
        if(path.startsWith(primary)) requestedId="primary:"+path.substring(primary.length());
        else if(path.matches("/storage/[a-fA-F0-9]{4}-[a-fA-F0-9]{4}/.+"))
            requestedId=path.substring(9).replaceFirst("/",":");
        if(requestedId==null || requestedId.endsWith(":") || path.contains("/../")){
            message("Choose an individual local album.");return;
        }
        Uri target=DocumentsContract.buildTreeDocumentUri(AUTHORITY,requestedId);
        for(UriPermission grant:getContentResolver().getPersistedUriPermissions()){
            if(target.equals(grant.getUri()) && grant.isReadPermission() && grant.isWritePermission()){
                inspect(target);return;
            }
        }
        page("Folder access","Allow access to this album only:\n"+path);
        button("Choose selected folder",this::picker);
        picker();
    }
    private void pick(){
        page("H Gallery","Choose a local folder. To recover a folder after reinstalling, select it again and enter its PIN.");
        button("Choose folder",this::picker);
        picker();
    }
    private void picker(){
        Intent open=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        if(requestedId!=null)open.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri(AUTHORITY,requestedId));
        startActivityForResult(open.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),61);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null){finish();return;}
        Uri uri=data.getData();
        if(!"com.android.externalstorage.documents".equals(uri.getAuthority())){message("Choose local device storage, not a cloud provider.");return;}
        try{
            if(requestedId!=null&&!requestedId.equals(DocumentsContract.getTreeDocumentId(uri))){
                page("Different folder selected","Access was not saved. Select "+requestedId+" to continue.");
                button("Try again",this::picker);
                button("Cancel",this::finish);
                return;
            }
            getContentResolver().takePersistableUriPermission(uri, data.getFlags()&3);
            inspect(uri);
        }catch(Exception e){message("Allow read and write access and try again.");}
    }
    private void message(String info){
        page("H Gallery • Folder lock",info); button("Return to gallery",this::finish);
    }
    private void inspect(Uri uri){
        tree=uri;
        String id=DocumentsContract.getTreeDocumentId(tree);
        label=id.substring(id.indexOf(':')+1);
        if(label.isEmpty()){message("Select an individual folder.");return;}
        page(label,"Checking files and subfolders…");
        new Thread(()->{
            try {
                scan(id,0);
                if(!sealed.isEmpty()){
                    try(DataInputStream in=new DataInputStream(input(sealed.get(0).uri))){salt=FolderCipher.salt(in);}
                }else salt=FolderCipher.random(32);
                runOnUiThread(this::prompt);
            } catch(Exception e){runOnUiThread(()->message("Cannot read the folder or its lock header. Choose the folder again and check access. Files were left in place."));}
        }).start();
    }
    private void scan(String id,int depth)throws Exception{
        if(depth>100)throw new IOException();
        Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,id);
        String[] cols={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE};
        try(android.database.Cursor c=getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),cols,null,null,null)){
            if(c==null)throw new IOException();
            while(c.moveToNext()){
                String child=c.getString(0), name=c.getString(1);
                if(Document.MIME_TYPE_DIR.equals(c.getString(2))){scan(child,depth+1);continue;}
                if(c.isNull(3))throw new IOException();
                Item item=new Item(parent,DocumentsContract.buildDocumentUriUsingTree(tree,child),name,c.getLong(3));
                if(name.endsWith(EXT))sealed.add(item);
                else plain.add(item);
            }
        }
    }
    private EditText field(String hint){
        EditText e=new EditText(this); e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        add(e);return e;
    }
    private void prompt(){
        if(isDestroyed()||isFinishing())return;
        if(sealed.isEmpty()&&plain.isEmpty()){prefs.edit().remove("tree:"+tree).apply();message("No files found. If this was a locked folder, check your backup and permission.");return;}
        boolean unlock=!sealed.isEmpty();
        if(unlock)prefs.edit().putString("tree:"+tree,plain.isEmpty()?label:"Mixed • "+label).apply();
        else prefs.edit().remove("tree:"+tree).apply();
        page(label,unlock ? "Unlock "+sealed.size()+" encrypted files. This restores readable copies in place until you manually lock again. Existing files are never overwritten." :
            "Lock "+plain.size()+" files, including subfolders. Verified encrypted files will replace the originals. Folder names remain visible. Keep a separate backup and remember the PIN. There is no PIN reset. New files added later are not encrypted automatically.");
        EditText pin=field(unlock?"Folder PIN":"New PIN • 8 or more digits");
        EditText confirm=unlock?null:field("Repeat PIN");
        CheckBox bio=new CheckBox(this);
        if(!unlock&&Build.VERSION.SDK_INT>=30){
            bio.setText("Also allow strong biometrics (e.g. fingerprint)"); add(bio);
        }
        button(unlock?"Unlock folder":"Encrypt and lock",()->{
            String code=pin.getText().toString();
            if(!code.matches("[0-9]{8,64}")||(!unlock&&!code.equals(confirm.getText().toString()))){
                pin.setError(unlock?"Enter your PIN":"Enter 8–64 digits and match both PINs");return;
            }
            boolean useBio=bio.isChecked();
            pin.setText(""); if(confirm!=null)confirm.setText("");
            run(code.toCharArray(),null,useBio);
        });
        if(unlock&&Build.VERSION.SDK_INT>=30&&prefs.contains("bio:"+token()))button("Unlock with fingerprint",this::biometric);
        button("Cancel",this::finish);
    }
    private void enroll(byte[] key)throws Exception{
        String alias="hg."+token();
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
        gen.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA1)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setKeySize(2048).setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG).build());
        Cipher c=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(Cipher.ENCRYPT_MODE,gen.generateKeyPair().getPublic(),oaep());
        String data=Base64.encodeToString(c.doFinal(key),Base64.NO_WRAP);
        prefs.edit().putString("bio:"+token(),data).commit();
    }
    private javax.crypto.spec.OAEPParameterSpec oaep(){
        return new javax.crypto.spec.OAEPParameterSpec("SHA-256","MGF1",java.security.spec.MGF1ParameterSpec.SHA1,javax.crypto.spec.PSource.PSpecified.DEFAULT);
    }
    private void biometric(){
        try{
            String wrapped=prefs.getString("bio:"+token(),"");
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            Cipher c=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            c.init(Cipher.DECRYPT_MODE,ks.getKey("hg."+token(),null),oaep());
            new BiometricPrompt.Builder(this).setTitle("Unlock folder")
                .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton("Use PIN",getMainExecutor(),(d,w)->{}).build()
                .authenticate(new BiometricPrompt.CryptoObject(c),new CancellationSignal(),getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                        try{FolderLockActivity.this.run(null,result.getCryptoObject().getCipher().doFinal(Base64.decode(wrapped,0)),false);}
                        catch(Exception e){usePin();}
                    }
                    @Override public void onAuthenticationError(int code,CharSequence msg){usePin();}
                });
        }catch(Exception e){usePin();}
    }
    private void usePin(){Toast.makeText(this,"Use the folder PIN instead",Toast.LENGTH_SHORT).show();}

    private InputStream input(Uri uri)throws Exception{
        return new BufferedInputStream(Objects.requireNonNull(getContentResolver().openInputStream(uri)),65536);
    }
    private byte[] hash(Uri uri)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=input(uri)){
            byte[] b=new byte[65536]; int n;
            while((n=in.read(b))!=-1)md.update(b,0,n);
        }return md.digest();
    }
    private String nameOf(Uri u)throws Exception{
        try(android.database.Cursor c=getContentResolver().query(u,new String[]{Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c==null||!c.moveToFirst())throw new IOException();
            return c.getString(0);
        }
    }
    private void transform(Item item,byte[] key,boolean unlock)throws Exception{
        String name=UUID.randomUUID()+EXT;
        if(unlock)try(InputStream in=input(item.uri)){name=FolderCipher.read(in,null,key,salt);}
        ContentResolver resolver=getContentResolver();
        Uri temp=Objects.requireNonNull(DocumentsContract.createDocument(resolver,item.parent,"application/octet-stream","."+UUID.randomUUID()+".hgt"));
        boolean committed=false;
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            try(InputStream in=input(item.uri); OutputStream out=new BufferedOutputStream(Objects.requireNonNull(resolver.openOutputStream(temp,"wt")),65536)){
                if(unlock)FolderCipher.read(in,new DigestOutputStream(out,md),key,salt);
                else FolderCipher.write(new DigestInputStream(in,md),out,key,salt,item.name,item.size);
            }
            byte[] expected=md.digest();
            if(unlock){
                if(!MessageDigest.isEqual(expected,hash(temp)))throw new IOException();
            }else{
                try(InputStream check=input(temp)){
                    OutputStream sink=new OutputStream(){
                        public void write(int b){md.update((byte)b);}
                        public void write(byte[] b,int off,int len){md.update(b,off,len);}
                    };
                    if(!item.name.equals(FolderCipher.read(check,sink,key,salt)))throw new IOException();
                }
                if(!MessageDigest.isEqual(expected,md.digest())||!MessageDigest.isEqual(expected,hash(item.uri)))throw new IOException();
            }
            Uri result=Objects.requireNonNull(DocumentsContract.renameDocument(resolver,temp,name));
            temp=result;
            if(!name.equals(nameOf(result)))throw new IOException("Name collision");
            committed=true;
            if(!DocumentsContract.deleteDocument(resolver,item.uri))throw new IOException();
        }finally{
            if(!committed)try{DocumentsContract.deleteDocument(resolver,temp);}catch(Exception ignored){}
        }
    }
    @Override public void onBackPressed(){if(!busy)super.onBackPressed();}
    private void run(char[] pin,byte[] supplied,boolean useBio){
        if(!running.compareAndSet(false,true)){message("Another operation is in progress.");return;}
        busy=true;
        boolean unlock=!sealed.isEmpty();
        List<Item> files=unlock?sealed:plain;
        page(label,"Keep this screen open. Do not edit the folder while processing.");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(()->{
            byte[] key=supplied;
            int done=0;
            String result;
            String pref="tree:"+tree;
            boolean enrolled=false;
            try{
                if(key==null)key=FolderCipher.derive(pin,salt);
                if(useBio)try{enroll(key);enrolled=true;}catch(Exception ignored){}
                if(unlock){
                    for(Item item:files)try(InputStream check=input(item.uri)){FolderCipher.read(check,null,key,salt);}
                }
                if(!prefs.edit().putString(pref,"Processing • "+label).commit())throw new IOException();
                for(Item item:files){
                    if(isFinishing()||isDestroyed())throw new IOException();
                    final int number=done+1;
                    runOnUiThread(()->status.setText("Verifying file "+number+" of "+files.size()+"\nKeep this screen open."));
                    transform(item,key,unlock);
                    done++;
                }
                if(unlock){
                    sealed.clear();plain.clear();
                    scan(DocumentsContract.getTreeDocumentId(tree),0);
                    if(!sealed.isEmpty())throw new IOException();
                    prefs.edit().remove(pref).remove("bio:"+token()).commit();
                    try{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry("hg."+token());}catch(Exception ignored){}
                    result="Unlocked "+done+" files. They stay readable until you manually lock again.";
                }else{
                    plain.clear();sealed.clear();
                    scan(DocumentsContract.getTreeDocumentId(tree),0);
                    if(!plain.isEmpty()||sealed.size()!=done)throw new IOException();
                    prefs.edit().putString(pref,label).commit();
                    result="Locked and verified "+done+" files. Keep the PIN and the .hgv3 files."+ (useBio&&!enrolled?" Biometrics unavailable. Use your PIN.":"");
                }
            }catch(Exception e){
                if(done>0||!unlock)prefs.edit().putString(pref,"Check folder • "+label).commit();
                result="Stopped after "+done+" files. Check the PIN, available space, access and conflicting names. Some files may still be readable. Keep all .hgv3 files and select this folder again to recover them.";
            }finally{
                if(key!=null)Arrays.fill(key,(byte)0);
                running.set(false);
            }
            String summary=result;
            runOnUiThread(()->{
                busy=false;
                if(!isDestroyed()){
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    message(summary);
                }
            });
        }).start();
    }
}
