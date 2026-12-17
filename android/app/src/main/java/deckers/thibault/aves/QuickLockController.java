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

// All prompts belong to the current gallery activity.
public final class QuickLockController {
    private static final String AUTHORITY="com.android.externalstorage.documents";
    private final Activity host;
    private final SharedPreferences prefs;
    private final AtomicBoolean running=FolderLockActivity.running;
    private final CancellationSignal cancel=new CancellationSignal();
    private MethodChannel.Result reply;
    private String label;
    private Uri tree;
    private boolean busy;
    private AlertDialog pinDialog;

    public QuickLockController(Activity host){
        this.host=host;
        prefs=host.getSharedPreferences("manual_folders",Context.MODE_PRIVATE);
    }
    public boolean pending(){return reply!=null;}
    private boolean isFinishing(){return !pending()||host.isFinishing();}
    private boolean isDestroyed(){return host.isDestroyed();}
    private int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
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
        showPin(false,"Folder PIN & fingerprint",!prefs.contains("pinProof"));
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
            tree=DocumentsContract.buildTreeDocumentUri(AUTHORITY,id);
            authenticate();
        }catch(Exception e){message("Cannot use this album.");}
    }
    private void authenticate(){
        boolean hidden=prefs.contains("galleryLock:"+tree);
        if(!hidden&&prefs.contains("tree:"+tree)){message("Use Folder encryption to decrypt this album.");return;}
        authenticateFolder(!hidden);
    }
    private boolean strongAuth(){
        if(Build.VERSION.SDK_INT<30)return false;
        android.hardware.biometrics.BiometricManager m=host.getSystemService(android.hardware.biometrics.BiometricManager.class);
        return m!=null&&m.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)==0;
    }
    // Only write H Gallery preferences. MediaStore and the shared folder stay unchanged.
    private void setGalleryLock(boolean hide){
        if(busy||!pending())return;
        if(!running.compareAndSet(false,true)){message("Another folder operation is in progress.");return;}
        busy=true;
        new Thread(()->{
            boolean saved=false;
            try{
                String album="tree:"+tree, flag="galleryLock:"+tree;
                if(hide&&!prefs.contains(album)){
                    saved=prefs.edit().putBoolean(flag,true).putString(album,"Gallery only • "+label).commit();
                }else if(!hide&&prefs.contains(flag)){
                    saved=prefs.edit().remove(flag).remove(album).commit();
                }
            }finally{
                running.set(false);
                final boolean changed=saved;
                host.runOnUiThread(()->{
                    busy=false;
                    if(isDestroyed()||isFinishing())return;
                    if(!changed){message("Could not update this album. Pull down to refresh.");return;}
                    Toast.makeText(host,hide?"Locked in H Gallery":"Unlocked",Toast.LENGTH_SHORT).show();
                    finish();
                });
            }
        }).start();
    }
    private boolean pinVisible;
    private void authenticateFolder(boolean hide){
        boolean setup=!prefs.contains("pinProof");
        if(setup&&!hide){message("Set the gallery PIN in Settings → Privacy.");return;}
        String title=hide?"Quick lock":"Quick unlock";
        if(setup){
            showPin(hide,"Set gallery PIN",true);
            return;
        }
        if(!strongAuth()||!prefs.getBoolean("galleryBio",prefs.getBoolean("preferBio",true))){
            showPin(hide,title,false);
            return;
        }
        host.getWindow().getDecorView().post(()->{
            if(isDestroyed()||isFinishing()||busy)return;
            try{
                BiometricPrompt prompt=new BiometricPrompt.Builder(host)
                    .setTitle(title).setSubtitle(label)
                    .setDescription(hide?"Lock in H Gallery only • other apps still have access":"Show in H Gallery again")
                    .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButton("Use PIN",host.getMainExecutor(),(d,w)->showPin(hide,title,false)).build();
                prompt.authenticate(cancel,host.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                        if(!isFinishing()&&!isDestroyed()&&!busy&&!pinVisible)setGalleryLock(hide);
                    }
                    @Override public void onAuthenticationFailed(){
                        if(isFinishing()||isDestroyed()||pinVisible||busy)return;
                        showPin(hide,title,false);
                    }
                    @Override public void onAuthenticationError(int code,CharSequence msg){
                        if(isFinishing()||isDestroyed()||pinVisible||busy)return;
                        if(code==BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED||code==BiometricPrompt.BIOMETRIC_ERROR_CANCELED)finish();
                        else showPin(hide,title,false);
                    }
                });
            }catch(RuntimeException unavailable){showPin(hide,title,false);}
        });
    }
    private void showPin(boolean hide,String title,boolean setup){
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
            bio.setChecked(prefs.getBoolean("galleryBio",prefs.getBoolean("preferBio",true)));
            content.addView(bio);
        }
        String info=setup?"Set a PIN of 4–64 digits. Use at least 8 for encryption. Keep it safe.":"Enter your existing PIN to save fingerprint preferences.";
        if(setup&&!settings){
            info=label+"\nSet a PIN to lock in H Gallery only. Other apps can still read these files."+
                (supported?"\nNext time, use fingerprint or PIN. Manage fingerprint in Settings → Privacy.":"");
        }
        if(settings&&!supported)info+="\nStrong biometrics unavailable. Enroll a fingerprint in Android settings.";
        AlertDialog dialog=builder.setTitle(title).setMessage((settings||setup)?info:label+(hide?
            "\nLock in H Gallery only. Other apps can still read it.":"\nShow in H Gallery again."))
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
                    prefs.edit().putBoolean("galleryBio",enabled).putBoolean("preferBio",enabled).apply();
                    message(enabled?"Fingerprint enabled • PIN fallback ready":"Gallery PIN enabled");
                }else{
                    if(setup)prefs.edit().putBoolean("galleryBio",supported).putBoolean("preferBio",supported).apply();
                    setGalleryLock(hide);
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
