package es.cauce.finanzas;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.*;
import android.hardware.biometrics.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.security.keystore.*;
import android.util.AtomicFile;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import org.json.*;

public final class MainActivity extends Activity {
    private static final String PAGE="https://appassets.androidplatform.net/index.html", ALIAS="cauce.local.v1";
    private static final String XLSX="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final int PICK=20,BACKUP=21,RESTORE=22,EXCEL=23;
    private static final int AUTH=BiometricManager.Authenticators.BIOMETRIC_STRONG|BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private WebView web;
    private FrameLayout root;
    private Gate gate;
    private PinStore pins;
    private volatile boolean unlocked=false,ready=false;
    private boolean asking=false,active=false;
    private final Queue<Runnable> queue=new ArrayDeque<>();
    private final List<Uri> shared=new ArrayList<>();
    private AtomicFile state;
    private SecretKey key;
    private final Map<String,byte[]> pending=new LinkedHashMap<>();
    private String secret="",toExport="";
    private CancellationSignal signal;
    private AlertDialog sensitiveDialog;

    @Override public void onCreate(Bundle bundle){
        super.onCreate(bundle);Lang.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        state=new AtomicFile(new File(getNoBackupFilesDir(),"state.bin"));
        root=new FrameLayout(this);root.setBackgroundColor(Color.rgb(13,36,47));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            Insets a=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(a.left,a.top,a.right,a.bottom);return WindowInsets.CONSUMED;
        });
        getWindow().setDecorFitsSystemWindows(false);
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());
        pins=new PinStore(this);
        gate=new Gate(this,new Gate.Actions(){
            public void enter(){unlock();}
            public void biometric(){authenticate(false);}
            public void verifyOwner(){authenticate(true);}
            public boolean supportsBiometric(){
                return getSystemService(BiometricManager.class).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
            }
        },pins);
        root.addView(gate,new FrameLayout.LayoutParams(-1,-1));setContentView(root);
        Cleanup.schedule(this);Cleanup.purge(this);
        if(bundle==null)capture(getIntent());
    }
    private void capture(Intent intent){
        if(intent==null||!(Intent.ACTION_SEND.equals(intent.getAction())||Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())))return;
        if((intent.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)return;
        shared.addAll(uris(intent));
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);capture(i);deliver();}
    @Override protected void onResume(){super.onResume();active=true;if(unlocked)deliver();}
    @Override protected void onPause(){active=false;super.onPause();}
    @Override protected void onStop(){
        lockNow();
        super.onStop();
    }
    @Override protected void onDestroy(){
        if(signal!=null)signal.cancel();io.shutdownNow();unlocked=false;
        if(web!=null){web.removeJavascriptInterface("Native");root.removeView(web);web.destroy();}
        super.onDestroy();
    }
    private void lockNow(){
        unlocked=false;
        if(sensitiveDialog!=null){sensitiveDialog.dismiss();sensitiveDialog=null;}
        if(web!=null)web.setVisibility(View.INVISIBLE);
        gate.setVisibility(View.VISIBLE);gate.reset();
    }
    private void unlock(){
        if(isDestroyed()||isFinishing())return;
        try{
            if(key==null)key=obtainKey();
            unlocked=true;
            if(web==null)initView();
            else web.evaluateJavascript("if(window.LX&&LX.code!=="+JSONObject.quote(Lang.codes[Lang.index])+")LX.choose("+JSONObject.quote(Lang.codes[Lang.index])+",true)",null);
            gate.setVisibility(View.GONE);web.setVisibility(View.VISIBLE);deliver();
        }catch(Exception e){lockNow();gate.error(Lang.t("No se pudo abrir el almacén local"));}
    }
    private void authenticate(boolean owner){
        if(!active||asking||unlocked)return;
        int methods=owner?AUTH:BiometricManager.Authenticators.BIOMETRIC_STRONG;
        if(getSystemService(BiometricManager.class).canAuthenticate(methods)!=BiometricManager.BIOMETRIC_SUCCESS){
            gate.error(owner?Lang.t("Activa el bloqueo de pantalla de Android para crear un PIN."):Lang.t("Huella no disponible. Usa tu PIN."));return;
        }
        asking=true;signal=new CancellationSignal();
        BiometricPrompt.Builder prompt=new BiometricPrompt.Builder(this)
            .setTitle(owner?Lang.t("Verifica tu identidad"):Lang.t("Abrir Cauce"))
            .setSubtitle(owner?Lang.t("Autoriza la creación de un PIN de Cauce"):Lang.t("Usa la biometría del móvil"))
            .setAllowedAuthenticators(methods);
        if(!owner)prompt.setNegativeButton(Lang.t("Cancelar"),getMainExecutor(),(dialog,which)->asking=false);
        prompt.build().authenticate(signal,getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
            @Override public void onAuthenticationError(int code,CharSequence e){asking=false;if(!isDestroyed())gate.error(e.toString());}
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                asking=false;if(isDestroyed()||isFinishing()||unlocked)return;
                if(owner){gate.startSetup();return;}
                pins.resetAttempts();gate.reset();unlock();
            }
        });
    }
    private SecretKey obtainKey()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        if(state.getBaseFile().exists())throw new IOException();
        KeyGenerator kg=KeyGenerator.getInstance("AES","AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setUnlockedDeviceRequired(true).build());
        return kg.generateKey();
    }
    private void initView()throws Exception{
        byte[] html;
        try(InputStream s=getAssets().open("cauce.html")){html=Workbook.read(s,2000000);}
        web=new WebView(this);web.setBackgroundColor(Color.rgb(13,36,47));
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setBlockNetworkLoads(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setJavaScriptEnabled(true);
        settings.setSupportMultipleWindows(false);settings.setSaveFormData(false);
        if(Build.VERSION.SDK_INT>=33)settings.setAlgorithmicDarkeningAllowed(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView w,String url){ready=true;deliver();}
        });
        web.addJavascriptInterface(new Bridge(),"Native");root.addView(web,0,new FrameLayout.LayoutParams(-1,-1));
        web.loadDataWithBaseURL(PAGE,new String(html,StandardCharsets.UTF_8),"text/html","UTF-8",null);
    }
    private void deliver(){
        if(!unlocked||!active||!ready||isDestroyed())return;
        while(unlocked&&!queue.isEmpty())queue.remove().run();
        if(unlocked&&!shared.isEmpty()){
            List<Uri> files=new ArrayList<>(shared);shared.clear();
            sensitiveDialog=new AlertDialog.Builder(this).setTitle(Lang.t("Extractos compartidos")).setMessage(Lang.t("Abrir Cauce")+" · "+files.size()+"?").setNegativeButton(Lang.t("Cancelar"),null)
                .setPositiveButton(Lang.t("Revisar"),(d,w)->readFiles(files)).show();
        }
    }
    private void later(Runnable r){runOnUiThread(()->{if(!isDestroyed()){queue.add(r);deliver();}});}
    private void js(String code){later(()->web.evaluateJavascript(code,null));}
    private void message(String s){js("flash("+JSONObject.quote(s)+")");}
    @Override public void onBackPressed(){
        if(!unlocked||!ready){finish();return;}
        web.evaluateJavascript("handleBack()",v->{if("false".equals(v))moveTaskToBack(true);});
    }
    private synchronized byte[] load()throws Exception{
        if(!state.getBaseFile().exists())return "{}".getBytes(StandardCharsets.UTF_8);
        return Vault.open(key,state.readFully());
    }
    private synchronized boolean writeState(String text){
        FileOutputStream out=null;
        try{
            byte[] data=text.getBytes(StandardCharsets.UTF_8);
            if(!unlocked||data.length>Vault.MAX||!text.startsWith("{"))return false;
            byte[] encrypted=Vault.seal(key,data);
            out=state.startWrite();out.write(encrypted);state.finishWrite(out);out=null;
            return Arrays.equals(state.readFully(),encrypted);
        }catch(Exception e){if(out!=null)state.failWrite(out);return false;}
    }
    public final class Bridge {
        @JavascriptInterface public void house(final int id, final String host, final String payload){
            if(!unlocked||!active||host==null||!host.matches("https://[a-z0-9-]{1,63}\\.[a-z0-9-]{1,63}\\.workers\\.dev")||payload==null||payload.length()>1850000)return;
            io.execute(()->{
                int code=0;String reply="{}";javax.net.ssl.HttpsURLConnection con=null;
                try{
                    if(!unlocked)return;
                    JSONObject in=new JSONObject(payload);
                    for(Iterator<String> it=in.keys();it.hasNext();){
                        String k=it.next();
                        if(!Arrays.asList("op","uid","sid","token","link","alias","rev","config","book","target","role","kind").contains(k))throw new IOException();
                    }
                    if(!in.getString("sid").matches("[a-f0-9]{32}")||!in.getString("token").matches("[a-f0-9]{64}"))throw new IOException();
                    con=(javax.net.ssl.HttpsURLConnection)new java.net.URL(host+"/v1").openConnection();
                    con.setInstanceFollowRedirects(false);con.setConnectTimeout(8500);con.setReadTimeout(18000);
                    con.setRequestMethod("POST");con.setUseCaches(false);con.setDoOutput(true);
                    con.setRequestProperty("Content-Type","application/json");
                    byte[] data=payload.getBytes(StandardCharsets.UTF_8);con.setFixedLengthStreamingMode(data.length);
                    try(OutputStream out=con.getOutputStream()){out.write(data);}
                    code=con.getResponseCode();
                    if(code>=200&&code<300)try(InputStream s=con.getInputStream()){reply=new String(Workbook.read(s,2100000),StandardCharsets.UTF_8);}
                }catch(Exception e){code=0;}
                finally{if(con!=null)con.disconnect();}
                js("HH.response("+id+","+code+","+JSONObject.quote(reply).replace("\u2028","\\u2028").replace("\u2029","\\u2029")+")");
            });
        }
        @JavascriptInterface public void shareHouse(String link){
            if(!unlocked||link==null||!link.matches("https://[a-z0-9-]{1,63}\\.[a-z0-9-]{1,63}\\.workers\\.dev/#cauce=[a-f0-9]{32}\\.[a-f0-9]{64}\\.[a-f0-9]{64}"))return;
            later(()->{
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link);
                try{startActivity(Intent.createChooser(send,"CAUCE"));}catch(ActivityNotFoundException e){message("CAUCE");}
            });
        }
        @JavascriptInterface public void copyHouse(String link){
            if(!unlocked||link==null||link.length()>520||!link.contains("/#cauce="))return;
            later(()->{ClipData clip=ClipData.newPlainText("CAUCE",link);
                if(Build.VERSION.SDK_INT>=33){PersistableBundle flags=new PersistableBundle();flags.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(flags);}
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);});
        }
        @JavascriptInterface public void askHouseAlerts(){
            if(unlocked&&Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)
                later(()->requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},78));
        }
        @JavascriptInterface public void houseAlert(String msg){
            if(!unlocked||!active||msg==null||msg.length()>160)return;
            later(()->{
                NotificationManager nm=getSystemService(NotificationManager.class);
                nm.createNotificationChannel(new NotificationChannel("house","CAUCE",NotificationManager.IMPORTANCE_DEFAULT));
                if(nm.areNotificationsEnabled())nm.notify(501,new Notification.Builder(MainActivity.this,"house").setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle("CAUCE").setVisibility(Notification.VISIBILITY_PRIVATE).setContentText(msg).build());
            });
        }

        @JavascriptInterface public String language(){return Lang.codes[Lang.index];}
        @JavascriptInterface public void setLanguage(String s){
          if(!unlocked)return;
          Lang.select(MainActivity.this,s);
          runOnUiThread(()->{if(gate!=null)gate.refreshLang();});
        }
        @JavascriptInterface public String fingerprints(String batch){
            if(!unlocked||batch==null||batch.length()>3000000)return "";
            return PreferenceKeys.batch(batch);
        }
        @JavascriptInterface public String read(){
            if(!unlocked)return null;
            try{return new String(load(),StandardCharsets.UTF_8);}catch(Exception e){return null;}
        }
        @JavascriptInterface public boolean save(String json){return unlocked&&writeState(json);}
        @JavascriptInterface public void pick(){if(unlocked)later(()->picker(PICK));}
        @JavascriptInterface public void backup(boolean restore){if(unlocked)later(()->passDialog(restore));}
        @JavascriptInterface public void exportExcel(String rows){if(unlocked)later(()->{toExport=rows;picker(EXCEL);});}
        @JavascriptInterface public void lock(){if(unlocked)later(MainActivity.this::lockNow);}
        @JavascriptInterface public void changePin(){if(unlocked)later(()->{lockNow();authenticate(true);});}
        @JavascriptInterface public void finishImport(String ids){
            if(!unlocked)return;
            io.execute(()->{
                try{
                    JSONArray files=new JSONArray(ids);
                    for(int i=0;i<files.length();i++){
                        byte[] data;
                        synchronized(pending){data=pending.remove(files.getString(i));}
                        if(data==null)continue;
                        File f=new File(getNoBackupFilesDir(),UUID.randomUUID()+".extract");
                        try(FileOutputStream s=new FileOutputStream(f)){s.write(Vault.seal(key,data));}
                    }
                    Cleanup.purge(MainActivity.this);
                }catch(Exception ex){message(Lang.t("Datos guardados. No se pudo conservar la copia temporal."));}
            });
        }
        @JavascriptInterface public void refresh(){if(unlocked)later(()->recreate());}
        @JavascriptInterface public void clearFiles(){synchronized(pending){pending.clear();}}
    }
    private void picker(int request){
        boolean create=request==BACKUP||request==EXCEL;
        Intent intent=new Intent(create?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(request==EXCEL?XLSX:request==BACKUP?"application/octet-stream":"*/*");
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        if(request==PICK)intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        if(create)intent.putExtra(Intent.EXTRA_TITLE,request==EXCEL?"Cauce.xlsx":"Cauce.cauce");
        try{startActivityForResult(intent,request);}catch(Exception ex){message(Lang.t("No se pudo abrir el selector de archivos."));}
    }
    private List<Uri> uris(Intent intent){
        LinkedHashSet<Uri> found=new LinkedHashSet<>();
        if(intent.getClipData()!=null){
            ClipData clip=intent.getClipData();
            for(int i=0;i<clip.getItemCount()&&i<10;i++)found.add(clip.getItemAt(i).getUri());
        } else if(intent.getData()!=null)found.add(intent.getData());
        else if(Intent.ACTION_SEND.equals(intent.getAction()))found.add(intent.getParcelableExtra(Intent.EXTRA_STREAM));
        else if(Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())){
            ArrayList<Uri> list=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);if(list!=null)found.addAll(list);
        }
        found.removeIf(u->u==null||!"content".equals(u.getScheme()));return new ArrayList<>(found);
    }
    @Override protected void onActivityResult(int request,int result,Intent i){
        super.onActivityResult(request,result,i);
        String password=secret,rows=toExport;secret="";toExport="";
        if(result!=RESULT_OK||i==null)return;
        List<Uri> files=uris(i);
        if(files.isEmpty())return;
        later(()->{if(request==PICK)readFiles(files);else io.execute(()->transfer(request,files.get(0),password,rows));});
    }
    private void readFiles(List<Uri> files){
        if(files.size()>6){message(Lang.t("Elige hasta seis archivos a la vez."));return;}
        js("busyImport()");
        io.execute(()->{
            Map<String,byte[]> temp=new LinkedHashMap<>();JSONArray batch=new JSONArray();int left=Workbook.LIMIT;
            try{
                for(Uri u:files){
                    String name=Lang.t("Extracto");
                    try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                        if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)name=c.getString(0);
                    }
                    byte[] data;
                    try(InputStream s=getContentResolver().openInputStream(u)){data=Workbook.read(s,left);}
                    left-=data.length;
                    String id=UUID.randomUUID().toString();
                    temp.put(id,data);
                    String format=StatementFiles.format(name,data);
                    List<List<String>> rows=StatementFiles.rows(format,data);
                    batch.put(new JSONObject().put("id",id).put("name",name).put("format",format).put("rows",new JSONArray(rows)));
                }
                String payload=batch.toString();
                if(payload.length()>5500000)throw new IOException();
                synchronized(pending){pending.clear();pending.putAll(temp);}
                js("receiveFiles("+payload.replace("\u2028","\\u2028").replace("\u2029","\\u2029")+")");
            }catch(StatementFiles.Invalid ex){js("importFailure("+JSONObject.quote(ex.getMessage())+")");}
            catch(Exception|LinkageError ex){js("importFailure()");}
        });
    }
    private void passDialog(boolean restore){
        EditText input=new EditText(this);input.setInputType(129);input.setHint(Lang.t("Contraseña de la copia"));
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(restore?Lang.t("Restaurar copia"):Lang.t("Crear copia cifrada"))
            .setMessage(restore?Lang.t("Selecciona una copia creada en Cauce."):Lang.t("Usa al menos 12 caracteres. Sin esta contraseña no se puede recuperar la copia."))
            .setView(input).setNegativeButton(Lang.t("Cancelar"),null).setPositiveButton(Lang.t("Continuar"),null).create();
        sensitiveDialog=dlg;
        dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dlg.show();
        dlg.getButton(-1).setOnClickListener(v->{
            if(input.length()<12){input.setError(Lang.t("Mínimo 12 caracteres"));return;}
            secret=input.getText().toString();input.setText("");dlg.dismiss();picker(restore?RESTORE:BACKUP);
        });
    }
    private void transfer(int req,Uri uri,String pass,String rows){
        try{
            if(req==RESTORE){
                byte[] encrypted;
                try(InputStream s=getContentResolver().openInputStream(uri)){encrypted=Workbook.read(s,Vault.MAX+1024);}
                byte[] decoded=Vault.restore(pass,encrypted);
                JSONObject obj=new JSONObject(new String(decoded,StandardCharsets.UTF_8));
                if(obj.getInt("version")!=1||(obj.getJSONArray("accounts").length()==0&&(!obj.has("houses")||obj.getJSONArray("houses").length()==0))||obj.getJSONArray("events")==null)throw new IOException();
                js("offerRestore("+JSONObject.quote(obj.toString()).replace("\u2028","\\u2028").replace("\u2029","\\u2029")+")");return;
            }
            byte[] result;
            if(req==EXCEL){
                JSONArray items=new JSONArray(rows);List<List<String>> table=new ArrayList<>();
                for(int i=0;i<items.length();i++){
                    List<String> row=new ArrayList<>();JSONArray arr=items.getJSONArray(i);
                    for(int j=0;j<arr.length();j++)row.add(arr.getString(j));table.add(row);
                }result=Workbook.export(table);
            }else if(req==BACKUP&&pass.length()>=12)result=Vault.backup(pass,load());else return;
            try(OutputStream s=getContentResolver().openOutputStream(uri,"wt")){s.write(result);}
            message(Lang.t("Archivo guardado."));
        }catch(Exception ex){message(Lang.t("No se completó la operación. Revisa el archivo, el espacio y la contraseña."));}
    }
}
