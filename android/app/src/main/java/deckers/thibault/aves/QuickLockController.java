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

import io.flutter.plugin.common.MethodChannel;

// All prompts belong to the current gallery activity. Only an initial SAF grant opens the system picker.
public final class QuickLockController {
    public static final int REQUEST=47282;
    private static final String AUTHORITY="com.android.externalstorage.documents";
    private final Activity host;
    private final SharedPreferences prefs;
    private final AtomicBoolean running=FolderLockActivity.running;
    private final CancellationSignal cancel=new CancellationSignal();
    private MethodChannel.Result reply;
    private String label;
    private Uri tree;
    private boolean busy;
    public java.util.function.Consumer<Uri> onUnlocked;
    private boolean waiting;
    private AlertDialog pinDialog;

    public QuickLockController(Activity host){
        this.host=host;
        prefs=host.getSharedPreferences("manual_folders",Context.MODE_PRIVATE);
    }
    public boolean pending(){return reply!=null;}
    private boolean isFinishing(){return !pending()||host.isFinishing();}
    private boolean isDestroyed(){return host.isDestroyed();}
    private ContentResolver getContentResolver(){return host.getContentResolver();}
    private int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
    private InputStream input(Uri uri)throws IOException{return Objects.requireNonNull(getContentResolver().openInputStream(uri));}
    private void finish(){
        MethodChannel.Result out=reply;
        reply=null;
        if(out!=null)out.success(null);
    }
    public void dispose(){
        finish();
        cancel.cancel();
        if(pinDialog!=null)pinDialog.dismiss();
    }
    private void message(String text){
        if(!isDestroyed()&&!isFinishing())Toast.makeText(host,text,Toast.LENGTH_LONG).show();
        finish();
    }
    private boolean settings;
    public void configure(MethodChannel.Result result){
        reply=result;
        settings=true;
        if(Build.VERSION.SDK_INT<26){message("Android 8 or later is required.");return;}
        markerPin(false,"Folder PIN & fingerprint",!prefs.contains("pinProof"));
    }
    public void begin(String path,MethodChannel.Result result){
        reply=result;
        try{
            if(Build.VERSION.SDK_INT<26){message("Android 8 or later is required.");return;}
            String primary=Environment.getExternalStorageDirectory().getAbsolutePath()+"/";
            String id;
            if(path.startsWith(primary))id="primary:"+path.substring(primary.length());
            else if(path.matches("/storage/[a-fA-F0-9]{4}-[a-fA-F0-9]{4}/.+"))id=path.substring(9).replaceFirst("/",":");
            else{message("Choose a local album.");return;}
            label=id.substring(id.indexOf(':')+1);
            if(label.isEmpty()||!new File(path).getCanonicalPath().equals(path)){
                message("Choose a local subfolder.");return;
            }
            if(Build.VERSION.SDK_INT>=30&&id.equalsIgnoreCase("primary:Download")){
                message("Android restricts the main Download folder. Select a subfolder.");return;
            }
            tree=DocumentsContract.buildTreeDocumentUri(AUTHORITY,id);
            for(UriPermission grant:getContentResolver().getPersistedUriPermissions()){
                if(tree.equals(grant.getUri())&&grant.isReadPermission()&&grant.isWritePermission()){
                    authenticate();return;
                }
            }
            Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri(AUTHORITY,id))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            waiting=true;
            host.startActivityForResult(picker,REQUEST);
        }catch(Exception e){message("Cannot access this folder. Check folder permissions.");}
    }
    public void grant(int code,Intent data){
        if(!waiting||!pending())return;
        waiting=false;
        if(code!=Activity.RESULT_OK||data==null){finish();return;}
        if(!tree.equals(data.getData())||(data.getFlags()&3)!=3){message("Grant access to the selected album only.");return;}
        try{
            getContentResolver().takePersistableUriPermission(tree,3);
            authenticate();
        }catch(Exception e){message("Could not use this folder.");}
    }
    private void authenticate(){
        boolean hidden=prefs.contains("marker:"+tree);
        if(!hidden&&prefs.contains("tree:"+tree)){message("Use Folder encryption to decrypt this album.");return;}
        markerAuth(!hidden);
    }
    private boolean strongAuth(){
        if(Build.VERSION.SDK_INT<30)return false;
        android.hardware.biometrics.BiometricManager m=host.getSystemService(android.hardware.biometrics.BiometricManager.class);
        return m!=null&&m.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)==0;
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
            android.media.MediaScannerConnection.scanFile(host.getApplicationContext(),new String[]{path},null,null);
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
        if(foreign)return "The .nomedia file was changed by another app. Check the folder in your file manager.";
        String[] parts=id.split(":",2);
        File base="primary".equals(parts[0])?Environment.getExternalStorageDirectory():new File("/storage",parts[0]);
        String path=new File(base,parts[1]).getAbsolutePath();
        if(!prefs.edit().remove(key).remove(album).putString("recentAlbum:"+path,tree.toString()).commit())throw new IOException();

        rescanFolder(id);
        return "Unhidden • "+label+"\nAndroid may take time to refresh the gallery.";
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
            host.runOnUiThread(()->{
                busy=false;
                if(isFinishing()||isDestroyed())return;
                if(summary.startsWith("Hidden • ")||summary.startsWith("Unhidden • ")){
                    if(!hide&&onUnlocked!=null)onUnlocked.accept(tree);
                    Toast.makeText(host,hide?"Quick locked":"Quick unlocked",Toast.LENGTH_SHORT).show();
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
        if(setup){
            markerPin(hide,"Set gallery PIN",true);
            return;
        }
        if(!strongAuth()||!prefs.getBoolean("markerBio",prefs.getBoolean("preferBio",true))){
            markerPin(hide,title,false);
            return;
        }
        host.getWindow().getDecorView().post(()->{
            if(isDestroyed()||isFinishing()||busy)return;
            try{
                BiometricPrompt prompt=new BiometricPrompt.Builder(host)
                    .setTitle(title).setSubtitle(label)
                    .setDescription(hide?"Hide with .nomedia • no encryption":"Show in galleries again")
                    .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButton("Use PIN",host.getMainExecutor(),(d,w)->markerPin(hide,title,false)).build();
                prompt.authenticate(cancel,host.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                        if(!isFinishing()&&!isDestroyed()&&!busy&&!pinVisible)changeMarker(hide);
                    }
                    @Override public void onAuthenticationFailed(){
                        if(isFinishing()||isDestroyed()||pinVisible||busy)return;
                        markerPin(hide,title,false);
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
        if(!settings)cancel.cancel();
        AlertDialog.Builder builder=new AlertDialog.Builder(host,android.R.style.Theme_Material_Light_Dialog_Alert);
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
        if(settings&&supported){
            bio.setText("Use fingerprint to lock and unlock");
            bio.setChecked(prefs.getBoolean("markerBio",prefs.getBoolean("preferBio",true)));
            content.addView(bio);
        }
        String info=setup?"Set a PIN of 4–64 digits. Use at least 8 for encryption. Keep it safe.":"Enter your existing PIN to save fingerprint preferences.";
        if(setup&&!settings){
            info=label+"\nSet your PIN once to quick lock this folder with .nomedia. Files stay unencrypted."+
                (supported?"\nNext time, use fingerprint or PIN. Manage fingerprint in Settings → Privacy.":"");
        }
        if(settings&&!supported)info+="\nStrong biometrics unavailable. Enroll a fingerprint in Android settings.";
        AlertDialog dialog=builder.setTitle(title).setMessage((settings||setup)?info:label+(hide?
            "\nHides media with .nomedia. File managers can still read it.":"\nShow in galleries again."))
            .setView(content).setNegativeButton("Cancel",(d,w)->finish()).setPositiveButton(settings?"Save":setup?"Set PIN and lock":title,null)
            .setOnCancelListener(d->finish()).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        pinDialog=dialog;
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
                if(!FolderLockActivity.validPin(prefs,code)){pin.setText("");pin.setError("Incorrect PIN");return;}

                pin.setText("");again.setText("");dialog.dismiss();
                if(settings){
                    boolean enabled=supported&&bio.isChecked();
                    prefs.edit().putBoolean("markerBio",enabled).putBoolean("preferBio",enabled).apply();
                    message(enabled?"Fingerprint enabled • PIN fallback ready":"Gallery PIN enabled");
                }else{
                    if(setup)prefs.edit().putBoolean("markerBio",supported).putBoolean("preferBio",supported).apply();
                    changeMarker(hide);
                }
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
