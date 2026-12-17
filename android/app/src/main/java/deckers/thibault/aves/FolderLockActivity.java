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

public class FolderLockActivity extends Activity {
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
        Uri parent, uri; String name, original; long size;
        Item(Uri p, Uri u, String n, long s){ parent=p; uri=u; name=n; size=s; }
    }
    private String token(){return Base64.encodeToString(salt,Base64.NO_WRAP|Base64.URL_SAFE);}
    private LinearLayout box;
    private ProgressBar progress;
    private int ink, secondary, accent, panel;
    private boolean dark;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private android.graphics.drawable.GradientDrawable bg(int color,int radius){
        android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private void add(View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(12); box.addView(v,lp);
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this); t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.CENTER); t.setLineSpacing(dp(2),1);
        if(bold)t.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
        add(t);return t;
    }
    private void page(String title,String info){
        dark=(getResources().getConfiguration().uiMode & 48)==32;
        ink=dark?0xfff5f3ff:0xff191a30; secondary=dark?0xffc5c6dc:0xff505369;
        accent=dark?0xffb7bfff:0xff4154d9; panel=dark?0xff25273c:0xffffffff;
        int canvas=dark?0xff121322:0xfff3f4ff;
        ScrollView scroll=new ScrollView(this); scroll.setBackgroundColor(canvas);scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v,w)->{
            v.setPadding(w.getSystemWindowInsetLeft(),w.getSystemWindowInsetTop(),
                w.getSystemWindowInsetRight(),w.getSystemWindowInsetBottom());return w;
        });
        box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER); box.setPadding(dp(24),dp(28),dp(24),dp(24));
        scroll.addView(box);setContentView(scroll);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.h_gallery);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(64),dp(64));lp.bottomMargin=dp(12);
        box.addView(logo,lp);
        text("H Gallery",15,accent,true);
        text(title,25,ink,true);
        status=text(info,15,secondary,false);
        status.setPadding(dp(8),0,dp(8),dp(6));
        box.setAlpha(0f);box.setTranslationY(dp(10));
        box.animate().alpha(1f).translationY(0).setDuration(180).start();
    }
    private Button button(String title,Runnable click){
        boolean subdued=title.equals("Cancel")||title.equals("Use PIN");
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(16);
        b.setMinHeight(dp(52));b.setTextColor(subdued?accent:Color.WHITE);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x338d91ff),bg(subdued?panel:0xff4555d9,22),null));
        b.setOnClickListener(v->click.run()); add(b);return b;
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prefs=getSharedPreferences("manual_folders",MODE_PRIVATE);
        if(Build.VERSION.SDK_INT<26){message("Android 8 or later is required.");return;}
        String path=getIntent().getStringExtra("album");
        if(path!=null){selectAlbum(path);return;}
        String uri=getIntent().getStringExtra("folder");
        if(uri==null) pick(); else {
            requestedId=DocumentsContract.getTreeDocumentId(Uri.parse(uri));
            for(UriPermission permission:getContentResolver().getPersistedUriPermissions()){
                if(permission.getUri().toString().equals(uri)&&permission.isReadPermission()&&permission.isWritePermission()){
                    inspect(permission.getUri());return;
                }
            }
            picker();
        }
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
        if(Build.VERSION.SDK_INT>=30 && requestedId.equalsIgnoreCase("primary:Download")){
            page("Choose a subfolder","Android protects the main Download folder. Select a folder below to lock just its contents. For loose files, move them into a subfolder first.");
            File[] dirs=new File(path).listFiles(f->f.isDirectory()&&!f.isHidden());
            if(dirs!=null){
                Arrays.sort(dirs,Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER));
                for(File d:dirs)button(d.getName(),()->selectAlbum(d.getAbsolutePath()));
            }
            button("Browse other folders",()->{requestedId=null;picker();});
            button("Cancel",this::finish);
            return;
        }
        Uri target=DocumentsContract.buildTreeDocumentUri(AUTHORITY,requestedId);
        for(UriPermission grant:getContentResolver().getPersistedUriPermissions()){
            if(target.equals(grant.getUri()) && grant.isReadPermission() && grant.isWritePermission()){
                inspect(target);return;
            }
        }
        if(this instanceof QuickLockActivity){picker();return;}
        page("Folder access","Allow access to this album only:\n"+path);
        button("Choose selected folder",this::picker);
        picker();
    }
    private void pick(){
        page("H Gallery","Select a folder to encrypt or decrypt. Quick lock is available directly on album covers.");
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
        chooseMode(id);
    }
    private void inspectEncryption(String id){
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
        EditText e=new EditText(this);e.setHint(hint);e.setTextColor(ink);e.setHintTextColor(secondary);
        e.setSingleLine(true);e.setGravity(Gravity.CENTER);e.setTextSize(18);
        e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        e.setBackground(bg(panel,18)); e.setMinHeight(dp(56));e.setPadding(dp(14),0,dp(14),0);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        add(e);return e;
    }
    private boolean strongAuth(){
        if(Build.VERSION.SDK_INT<30)return false;
        android.hardware.biometrics.BiometricManager m=getSystemService(android.hardware.biometrics.BiometricManager.class);
        return m!=null&&m.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)==0;
    }
    private void prompt(){
        if(isDestroyed()||isFinishing())return;
        if(sealed.isEmpty()&&plain.isEmpty()){prefs.edit().remove("tree:"+tree).apply();message("No files found. Check the folder and access permissions.");return;}
        boolean unlock=!sealed.isEmpty();
        if(unlock)prefs.edit().putString("tree:"+tree,plain.isEmpty()?label:"Mixed • "+label).apply();
        else prefs.edit().remove("tree:"+tree).apply();
        String shared=prefs.getString("lockCredential",null);
        boolean fingerprint=strongAuth()&&(unlock?prefs.contains("bio:"+token()):
            shared!=null&&prefs.contains("pinProof")&&prefs.getBoolean("preferBio",false)&&prefs.contains("bio:"+shared));
        page(unlock?"Unlock folder":"Lock folder",label+"  •  "+(unlock?sealed.size():plain.size())+" files\n\n"+
            (unlock?"Files will stay readable until you lock them again.":
             "One gallery PIN for new folders. Use 8+ digits for stronger protection. Includes subfolders. Encryption replaces originals. Keep a backup and remember your PIN. There is no reset. Files added later stay readable."));
        if(fingerprint)button(unlock?"Unlock with fingerprint":"Lock with fingerprint",this::biometric);
        boolean setup=!unlock&&!prefs.contains("pinProof");
        EditText pin=field(unlock?"Folder PIN":setup?"Set gallery PIN • 4–64 digits":"Confirm gallery PIN");
        EditText confirm=setup?field("Repeat gallery PIN"):null;
        CheckBox bio=new CheckBox(this);
        if(!unlock&&strongAuth()){
            bio.setText("Enable fingerprint for locking and unlocking");bio.setTextColor(ink);
            bio.setChecked(prefs.getBoolean("preferBio",setup));add(bio);
        }
        Button submit=button(unlock?"Unlock with PIN":setup?"Set PIN and lock":"Lock with PIN",()->{
            String code=pin.getText().toString();
            if(!code.matches("[0-9]{4,64}")||(setup&&!code.equals(confirm.getText().toString()))){
                pin.setError(unlock?"Enter the folder PIN":"Use 4–64 digits. Longer PINs are safer.");pin.requestFocus();return;
            }
            boolean useBio=bio.isChecked();
            if(!unlock)prefs.edit().putBoolean("preferBio",useBio).apply();
            pin.setText("");if(confirm!=null)confirm.setText("");
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(pin.getWindowToken(),0);
            run(code.toCharArray(),null,useBio);
        });
        EditText last=setup?confirm:pin;
        last.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        last.setOnEditorActionListener((v,id,event)->{
            if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            submit.performClick();return true;
        });
        button("Cancel",this::finish);
        if(fingerprint&&!bioTried)box.post(()->{if(!isFinishing()&&!isDestroyed()&&!busy)biometric();});
        else pin.requestFocus();
    }
    // Check the shared PIN without keeping a plaintext or reversible copy.
    private boolean validPin(char[] pin)throws Exception{
        final String alias="hg.pin.check";
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(alias)){
            KeyGenerator generator=KeyGenerator.getInstance("HmacSHA256","AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256).build());
            generator.generateKey();
            prefs.edit().remove("lockCredential").remove("pinProof").commit();
        }
        Mac check=Mac.getInstance("HmacSHA256");check.init(ks.getKey(alias,null));
        for(char c:pin)check.update((byte)c);
        byte[] proof=check.doFinal();
        String saved=prefs.getString("pinProof",null);
        if(saved==null)return prefs.edit().putString("pinProof",Base64.encodeToString(proof,0)).commit();
        return MessageDigest.isEqual(proof,Base64.decode(saved,0));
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
        if(!prefs.edit().putString("bio:"+token(),data).putString("lockCredential",token()).commit())throw new IOException();
    }
    private javax.crypto.spec.OAEPParameterSpec oaep(){
        return new javax.crypto.spec.OAEPParameterSpec("SHA-256","MGF1",java.security.spec.MGF1ParameterSpec.SHA1,javax.crypto.spec.PSource.PSpecified.DEFAULT);
    }
    private boolean bioTried;
    private void biometric(){
        bioTried=true;
        try{
            boolean locking=sealed.isEmpty();
            String credential=locking?Objects.requireNonNull(prefs.getString("lockCredential",null)):token();
            String wrapped=prefs.getString("bio:"+credential,"");
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            Cipher c=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            c.init(Cipher.DECRYPT_MODE,ks.getKey("hg."+credential,null),oaep());
            new BiometricPrompt.Builder(this).setTitle(locking?"Lock folder":"Unlock folder").setSubtitle(label+" • "+(locking?plain.size():sealed.size())+" files")
                .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton("Use PIN",getMainExecutor(),(d,w)->{}).build()
                .authenticate(new BiometricPrompt.CryptoObject(c),new CancellationSignal(),getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                        try{
                            if(isFinishing()||isDestroyed()||busy)return;
                            byte[] master=result.getCryptoObject().getCipher().doFinal(Base64.decode(wrapped,0));
                            if(locking)salt=Base64.decode(credential,Base64.NO_WRAP|Base64.URL_SAFE);
                            FolderLockActivity.this.run(null,master,false);
                        }
                        catch(Exception e){usePin();}
                    }
                    @Override public void onAuthenticationError(int code,CharSequence msg){usePin();}
                });
        }catch(Exception e){usePin();}
    }
    private void usePin(){if(isFinishing()||isDestroyed())return; Toast.makeText(this,"Use the folder PIN instead",Toast.LENGTH_SHORT).show();}

    private InputStream input(Uri uri)throws Exception{
        return new BufferedInputStream(Objects.requireNonNull(getContentResolver().openInputStream(uri)),8192);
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
    // Only trust precise timestamps on regular files from Android local storage.
    // Other providers and coarse filesystems retain the full source hash check.
    private static android.system.StructStat snapshot(Uri uri,ParcelFileDescriptor fd){
        if(Build.VERSION.SDK_INT<27||!AUTHORITY.equals(uri.getAuthority()))return null;
        try{
            android.system.StructStat st=android.system.Os.fstat(fd.getFileDescriptor());
            if(!android.system.OsConstants.S_ISREG(st.st_mode)||st.st_ino==0||st.st_nlink<1||
                st.st_ctim.tv_nsec==0||st.st_mtim.tv_nsec==0)return null;
            return st;
        }catch(android.system.ErrnoException e){return null;}
    }
    private boolean unchanged(Item item,android.system.StructStat before,byte[] expected)throws Exception{
        if(before!=null&&Build.VERSION.SDK_INT>=27){
            try(ParcelFileDescriptor fd=Objects.requireNonNull(getContentResolver().openFileDescriptor(item.uri,"r"))){
                android.system.StructStat after=snapshot(item.uri,fd);
                if(after!=null)return before.st_dev==after.st_dev&&before.st_ino==after.st_ino&&
                    before.st_size==item.size&&after.st_size==item.size&&
                    before.st_ctim.equals(after.st_ctim)&&before.st_mtim.equals(after.st_mtim);
            }
        }
        return MessageDigest.isEqual(expected,hash(item.uri));
    }
    private final java.util.concurrent.ExecutorService verifier=java.util.concurrent.Executors.newFixedThreadPool(2);
    private void transform(Item item,byte[] key,boolean unlock)throws Exception{
        String name=UUID.randomUUID()+EXT;

        ContentResolver resolver=getContentResolver();
        Uri temp=Objects.requireNonNull(DocumentsContract.createDocument(resolver,item.parent,"application/octet-stream","."+UUID.randomUUID()+".hgt"));
        boolean committed=false;
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            android.system.StructStat before;
            try(ParcelFileDescriptor source=Objects.requireNonNull(resolver.openFileDescriptor(item.uri,"r"));
                InputStream in=new BufferedInputStream(new ParcelFileDescriptor.AutoCloseInputStream(source),8192);
                OutputStream out=new BufferedOutputStream(Objects.requireNonNull(resolver.openOutputStream(temp,"wt")),8192)){
                before=unlock?null:snapshot(item.uri,source);
                if(unlock){
                    name=FolderCipher.read(in,new DigestOutputStream(out,md),key,salt);
                }
                else FolderCipher.write(new DigestInputStream(in,md),out,key,salt,item.name,item.size);
            }
            byte[] expected=md.digest();
            if(unlock){
                if(!MessageDigest.isEqual(expected,hash(temp)))throw new IOException();
            }else{
                java.util.concurrent.Future<byte[]> original=before==null?verifier.submit(()->hash(item.uri)):null;
                try(InputStream check=input(temp)){
                    OutputStream sink=new OutputStream(){
                        public void write(int b){md.update((byte)b);}
                        public void write(byte[] b,int off,int len){md.update(b,off,len);}
                    };
                    if(!item.name.equals(FolderCipher.read(check,sink,key,salt)))throw new IOException();
                }
                if(!MessageDigest.isEqual(expected,md.digest()))throw new IOException();
                if(original==null?!unchanged(item,before,expected):!MessageDigest.isEqual(expected,original.get()))
                    throw new IOException("Source changed during encryption");
            }
            Uri result=Objects.requireNonNull(DocumentsContract.renameDocument(resolver,temp,name));
            temp=result;
            String id=DocumentsContract.getDocumentId(result);
            if((!AUTHORITY.equals(result.getAuthority())||!id.endsWith("/"+name))&&!name.equals(nameOf(result)))
                throw new IOException("Name collision");
            committed=true;
            if(!DocumentsContract.deleteDocument(resolver,item.uri))throw new IOException();
        }finally{
            if(!committed)try{DocumentsContract.deleteDocument(resolver,temp);}catch(Exception ignored){}
        }
    }
    @Override protected void onDestroy(){if(!busy)verifier.shutdown();super.onDestroy();}
    @Override public void onBackPressed(){if(!busy)super.onBackPressed();}
    private int batch(List<Item> items,byte[] key,boolean unlock,
                      java.util.concurrent.atomic.AtomicInteger completed)throws Exception{
        final int total=items.size();
        java.util.concurrent.atomic.AtomicInteger active=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicLong nextReport=new java.util.concurrent.atomic.AtomicLong();
        Runnable report=()->{
            if(isDestroyed())return;
            int count=completed.get();
            progress.setIndeterminate(false);progress.setProgress(count,false);
            status.setText(label+"\n"+(unlock?"Unlocking":"Locking")+" • "+active.get()+" active\n"+count+" of "+total+" verified");
        };
        java.util.concurrent.atomic.AtomicInteger next=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<Exception> failure=new java.util.concurrent.atomic.AtomicReference<>();
        Runnable work=()->{
            try{
                while(failure.get()==null){
                    int index=next.getAndIncrement();
                    if(index>=total)return;
                    if(isFinishing()||isDestroyed())throw new IOException();
                    Item item=items.get(index);
                    int concurrent=active.incrementAndGet();
                    if(index<5||concurrent==Math.min(total,5)&&completed.get()==0)runOnUiThread(report);
                    try{transform(item,key,unlock);}
                    finally{active.decrementAndGet();}
                    int count=completed.incrementAndGet();
                    long now=android.os.SystemClock.elapsedRealtime(),due=nextReport.get();
                    if(count==total||count<=5||count>=total-5||(now>=due&&nextReport.compareAndSet(due,now+120)))runOnUiThread(report);
                }
            }catch(Exception e){failure.compareAndSet(null,e);}
            catch(Error e){failure.compareAndSet(null,new IOException(e));}
            finally{FolderCipher.clearBuffers();}
        };
        Thread[] helpers=new Thread[Math.max(0,Math.min(5,total)-1)];
        try{
            for(int i=0;i<helpers.length;i++){
                helpers[i]=new Thread(work,"HGallery-"+i);
                helpers[i].start();
            }
            work.run();
        }finally{
            for(Thread helper:helpers)if(helper!=null)while(helper.isAlive()){
                try{helper.join();}catch(InterruptedException e){failure.compareAndSet(null,e);}
            }
        }
        if(failure.get()!=null)throw failure.get();
        if(completed.get()!=total)throw new IOException();
        return total;
    }
    private void run(char[] pin,byte[] supplied,boolean useBio){
        if(!running.compareAndSet(false,true)){message("Another operation is in progress.");return;}
        busy=true;
        boolean unlock=!sealed.isEmpty();
        List<Item> files=unlock?sealed:plain;
        page(unlock?"Unlocking folder":"Locking folder",label+"\nPreparing key • up to 5 files at once");
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(files.size());progress.setIndeterminate(true);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        add(progress);
        text("Keep this screen open and leave the folder unchanged.",14,secondary,false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(()->{
            byte[] key=supplied;
            int done=0;
            java.util.concurrent.atomic.AtomicInteger finished=new java.util.concurrent.atomic.AtomicInteger();
            String result;
            String pref="tree:"+tree;
            boolean enrolled=false;
            boolean preflight=unlock;
            try{
                if(!unlock&&supplied==null&&!validPin(pin)){
                    preflight=true;
                    throw new AEADBadTagException();
                }
                if(key==null)key=FolderCipher.derive(pin,salt);
                if(useBio)try{enroll(key);enrolled=true;}catch(Exception ignored){}
                if(unlock)try(InputStream first=new BufferedInputStream(Objects.requireNonNull(
                    getContentResolver().openInputStream(files.get(0).uri)),8192)){
                    FolderCipher.read(first,null,key,salt);
                }
                preflight=false;
                if(!prefs.edit().putString(pref,"Processing • "+label).commit())throw new IOException();
                files.sort((left,right)->Long.compare(right.size,left.size));
                runOnUiThread(()->{
                    progress.setProgress(0,false);
                    status.setText(label+"\n"+(unlock?"Unlocking":"Locking")+" • "+files.size()+" files");
                });
                done=batch(files,key,unlock,finished);
                if(unlock){
                    sealed.clear();plain.clear();
                    scan(DocumentsContract.getTreeDocumentId(tree),0);
                    if(!sealed.isEmpty())throw new IOException();
                    prefs.edit().remove(pref).commit();
                    result="Unlocked "+done+" files. They stay readable until you manually lock again.";
                }else{
                    plain.clear();sealed.clear();
                    scan(DocumentsContract.getTreeDocumentId(tree),0);
                    if(!plain.isEmpty()||sealed.size()!=done)throw new IOException();
                    prefs.edit().putString(pref,label).commit();
                    result="Locked and verified "+done+" files. Keep the PIN and the .hgv3 files."+ (useBio&&!enrolled?" Biometrics unavailable. Use your PIN.":"");
                }
            }catch(Exception e){
                if(preflight && e instanceof javax.crypto.AEADBadTagException){
                    runOnUiThread(()->{
                        busy=false;
                        if(isDestroyed()||isFinishing())return;
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        prompt();
                        status.setText(label+"\nPIN or file verification failed. No files were changed.");
                    });
                    return;
                }
                done=finished.get();
                if(done>0||!unlock)prefs.edit().putString(pref,"Check folder • "+label).commit();
                result="Stopped after "+done+" files. Check the PIN, available space, access and conflicting names. Some files may still be readable. Keep all .hgv3 files and select this folder again to recover them.";
            }finally{
                if(pin!=null)Arrays.fill(pin,'\0');
                if(key!=null)Arrays.fill(key,(byte)0);
                if(!preflight)verifier.shutdown();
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
    private void chooseMode(String id){
        boolean hidden=prefs.contains("marker:"+tree);
        if(!(this instanceof QuickLockActivity)){
            if(hidden){message("Quick unlock this album before encrypting it.");return;}
            inspectEncryption(id);
            return;
        }
        if(!hidden&&prefs.contains("tree:"+tree)){
            message("Use Folder encryption in the menu to recover or decrypt this album.");
            return;
        }
        markerAuth(!hidden);
    }
    private boolean markerExists(Uri marker)throws Exception{
        try(android.database.Cursor c=getContentResolver().query(marker,new String[]{Document.COLUMN_DOCUMENT_ID},null,null,null)){
            return c!=null&&c.moveToFirst();
        }catch(IllegalArgumentException absent){return false;}
    }
    private boolean owned(Uri marker,String tag)throws Exception{
        if(tag==null||tag.isEmpty())return false;
        byte[] bytes=tag.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try(InputStream in=input(marker)){
            for(byte value:bytes)if(in.read()!=(value&255))return false;
            return in.read()==-1;
        }
    }
    private void rescanFolder(String id){
        String[] parts=id.split(":",2);
        File base="primary".equals(parts[0])?Environment.getExternalStorageDirectory():new File("/storage",parts[0]);
        String path=new File(base,parts[1]).getAbsolutePath();
        try{
            android.media.MediaScannerConnection.scanFile(getApplicationContext(),new String[]{path},null,null);
        }catch(RuntimeException ignored){}
    }
    private String updateMarker(boolean hide)throws Exception{
        String id=DocumentsContract.getTreeDocumentId(tree);
        String key="marker:"+tree;
        String album="tree:"+tree;
        Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,id);
        Uri marker=DocumentsContract.buildDocumentUriUsingTree(tree,id+"/.nomedia");
        ContentResolver resolver=getContentResolver();
        if(hide){
            if(markerExists(marker))return "This folder already has a .nomedia file. H Gallery left it unchanged.";
            String tag="H Gallery "+UUID.randomUUID();
            Uri created=Objects.requireNonNull(DocumentsContract.createDocument(resolver,parent,"application/x-hgallery-nomedia",".nomedia"));
            boolean saved=false;
            try{
                if(!marker.equals(created))throw new IOException("Marker name unavailable");
                try(OutputStream out=Objects.requireNonNull(resolver.openOutputStream(created,"wt"))){
                    out.write(tag.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                if(!owned(created,tag))throw new IOException();
                saved=prefs.edit().putString(key,tag).putString(album,".nomedia • "+label).commit();
                if(!saved)throw new IOException();
            }finally{
                if(!saved)try{DocumentsContract.deleteDocument(resolver,created);}catch(Exception ignored){}
            }
            rescanFolder(id);
            return "Hidden • "+label+"\nFiles stayed in place. Other galleries may take time to refresh.";
        }
        boolean foreign=false;
        if(markerExists(marker)){
            if(owned(marker,prefs.getString(key,null))){
                if(!DocumentsContract.deleteDocument(resolver,marker))throw new IOException();
            }else foreign=true;
        }
        if(!prefs.edit().remove(key).remove(album).commit())throw new IOException();
        rescanFolder(id);
        return foreign?"The .nomedia file changed. H Gallery removed its own lock but left that file intact. The folder may still be hidden.":"Unhidden • "+label+"\nAndroid may take time to refresh the gallery.";
    }
    private void changeMarker(boolean hide){
        if(!running.compareAndSet(false,true)){message("Another operation is in progress.");return;}
        busy=true;

        new Thread(()->{
            String result;
            try{result=updateMarker(hide);}
            catch(Exception e){result="Could not update .nomedia. Check folder access and the marker in your file manager. Media files were not moved.";}
            finally{running.set(false);}
            final String summary=result;
            runOnUiThread(()->{
                busy=false;
                if(isFinishing()||isDestroyed())return;
                if(summary.startsWith("Hidden • ")||summary.startsWith("Unhidden • ")){
                    Toast.makeText(this,hide?"Quick locked":"Quick unlocked",Toast.LENGTH_SHORT).show();
                    finish();
                }else message(summary);
            });
        }).start();
    }
    private boolean pinVisible;
    private void markerAuth(boolean hide){
        boolean setup=!prefs.contains("pinProof");
        if(setup&&!hide){message("Gallery PIN unavailable. Check the .nomedia file in a file manager.");return;}
        String title=hide?"Quick lock":"Quick unlock";
        if(setup||!strongAuth()||!prefs.getBoolean("markerBio",prefs.getBoolean("preferBio",true))){
            markerPin(hide,title,setup);
            return;
        }
        getWindow().getDecorView().post(()->{
            if(isDestroyed()||isFinishing()||busy)return;
            try{
                BiometricPrompt prompt=new BiometricPrompt.Builder(this)
                    .setTitle(title).setSubtitle(label)
                    .setDescription(hide?"Hide with .nomedia • no encryption":"Show in galleries again")
                    .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButton("Use PIN",getMainExecutor(),(d,w)->markerPin(hide,title,false)).build();
                prompt.authenticate(new CancellationSignal(),getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                        if(!isFinishing()&&!isDestroyed()&&!busy&&!pinVisible)changeMarker(hide);
                    }
                    @Override public void onAuthenticationError(int code,CharSequence msg){
                        if(isFinishing()||isDestroyed()||pinVisible||busy)return;
                        if(code==BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED||code==BiometricPrompt.BIOMETRIC_ERROR_CANCELED)finish();
                        else markerPin(hide,title,false);
                    }
                });
            }catch(RuntimeException unavailable){markerPin(hide,title,false);}
        });
    }
    private void markerPin(boolean hide,String title,boolean setup){
        if(isFinishing()||isDestroyed()||busy||pinVisible)return;
        pinVisible=true;
        AlertDialog.Builder builder=new AlertDialog.Builder(this,android.R.style.Theme_Material_Light_Dialog_Alert);
        Context context=builder.getContext();
        LinearLayout content=new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(6),dp(20),0);
        EditText pin=new EditText(context),again=new EditText(context);
        for(EditText e:new EditText[]{pin,again}){
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        }
        pin.setHint(setup?"Set gallery PIN • 4+ digits":"Gallery PIN");
        content.addView(pin);
        if(setup){again.setHint("Repeat PIN");content.addView(again);}
        CheckBox bio=new CheckBox(context);
        boolean supported=strongAuth();
        if(supported){
            bio.setText("Use fingerprint next time");
            bio.setChecked(prefs.getBoolean("markerBio",prefs.getBoolean("preferBio",true)));
            content.addView(bio);
        }
        AlertDialog dialog=builder.setTitle(title).setMessage(label+(hide?
            "\nHides media with .nomedia. File managers can still read it.":"\nShow in galleries again."))
            .setView(content).setNegativeButton("Cancel",(d,w)->finish()).setPositiveButton(title,null)
            .setOnCancelListener(d->finish()).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        pin.requestFocus();
        Button submit=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setOnClickListener(v->{
            if(busy)return;
            String value=pin.getText().toString();
            if(!value.matches("[0-9]{4,64}")||(setup&&!value.equals(again.getText().toString()))){
                pin.setError(setup?"Enter matching PINs of 4 or more digits":"Enter at least 4 digits");return;
            }
            char[] code=value.toCharArray();
            try{
                if(!validPin(code)){pin.setText("");pin.setError("Incorrect PIN");return;}
                if(supported)prefs.edit().putBoolean("markerBio",bio.isChecked()).apply();
                pin.setText("");again.setText("");dialog.dismiss();
                changeMarker(hide);
            }catch(Exception e){pin.setError("PIN check unavailable");}
            finally{Arrays.fill(code,'\0');}
        });
        EditText last=setup?again:pin;
        last.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        last.setOnEditorActionListener((v,id,e)->{
            if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            submit.performClick();return true;
        });
    }
}
