package app.milkbook.ledger;
import android.app.*;
import android.os.*;
import android.content.*;
import android.webkit.*;
import android.widget.*;
import android.view.*;
import java.io.*;
import android.util.Base64;

public class MilkbookActivity extends Activity {
 private static final String HOME="https://milkbook.invalid/index.html";
 private WebView web; private ValueCallback<android.net.Uri[]> imageSelection;
 private File pending;
 private OutputStream writing;
 private volatile boolean picking;
 @Override public void onBackPressed(){
  web.evaluateJavascript("typeof handleAndroidBack === 'function' && handleAndroidBack()", handled -> {
   if (!"true".equals(handled)) super.onBackPressed();
  });
 }
 public void onCreate(Bundle saved){
  super.onCreate(saved);
  pending=new File(getCacheDir(),"bill-export.pdf");
  picking=saved!=null && saved.getBoolean("picking") && pending.exists();
  web=new WebView(this);
  FrameLayout viewport=new FrameLayout(this);
  viewport.setBackgroundColor(android.graphics.Color.WHITE);
  viewport.addView(web,new FrameLayout.LayoutParams(-1,-1));
  if(Build.VERSION.SDK_INT>=30){
   getWindow().setDecorFitsSystemWindows(false);
   getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
   getWindow().getInsetsController().setSystemBarsAppearance(
     WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
     WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
   viewport.setOnApplyWindowInsetsListener((view,insets)->{
    android.graphics.Insets safe=insets.getInsetsIgnoringVisibility(
      WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
    int keyboard=insets.getInsets(WindowInsets.Type.ime()).bottom;
    view.setPadding(safe.left,safe.top,safe.right,Math.max(safe.bottom,keyboard));
    return WindowInsets.CONSUMED;
   });
  }
  setContentView(viewport);
  viewport.requestApplyInsets();
  WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setBlockNetworkLoads(true);
  web.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView view,ValueCallback<android.net.Uri[]> callback,FileChooserParams params){
    if(imageSelection!=null)imageSelection.onReceiveValue(null);
    imageSelection=callback;
    boolean transfer=java.util.Arrays.toString(params.getAcceptTypes()).contains("octet-stream") || java.util.Arrays.toString(params.getAcceptTypes()).contains(".milkbook");
    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(transfer?"*/*":"image/*").addCategory(Intent.CATEGORY_OPENABLE);
    try{startActivityForResult(intent,13);}catch(ActivityNotFoundException ex){imageSelection=null;callback.onReceiveValue(null);}
    return true;
   }
  });
  web.setWebViewClient(new WebViewClient(){
   public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req){return true;}
   public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
    if(HOME.equals(req.getUrl().toString()))try{return new WebResourceResponse("text/html","UTF-8",getAssets().open("index.html"));}catch(IOException ignored){}
    return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
   }
  });
  web.addJavascriptInterface(new Export(),"MilkbookFiles");
  web.loadUrl(HOME);
 }
 private String savedFolder(){return getPreferences(0).getString("billFolder","");}
 public class Export {
  @JavascriptInterface public String folderName(){
   String uri=savedFolder();
   return uri.isEmpty()?"":android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(uri));
  }
  @JavascriptInterface public void chooseFolder(){runOnUiThread(()->{
   try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),14);}
   catch(ActivityNotFoundException ex){message("Folder picker unavailable");}
  });}
  @JavascriptInterface public synchronized boolean begin(){
   if(picking||writing!=null)return false;
   try{writing=new FileOutputStream(pending);return true;}catch(IOException ex){return false;}
  }
  @JavascriptInterface public synchronized boolean append(String data){
   if(writing==null)return false;
   try{writing.write(Base64.decode(data,Base64.DEFAULT));return true;}catch(Exception ex){abort();return false;}
  }
  @JavascriptInterface public synchronized void abort(){
   if(writing!=null){try{writing.close();}catch(IOException ignored){}writing=null;pending.delete();}
  }
  @JavascriptInterface public synchronized boolean finishTransfer(String filename){
   if(writing==null)return false;
   try{writing.close();writing=null;}catch(IOException ex){abort();return false;}
   picking=true;runOnUiThread(()->{
    Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,filename.replace('/','-'));
    try{startActivityForResult(intent,15);}catch(ActivityNotFoundException ex){pending.delete();picking=false;message("No file picker available");}
   });return true;
  }
  @JavascriptInterface public synchronized boolean finish(String filename){
   if(writing==null)return false;
   try{writing.close();writing=null;}catch(IOException ex){abort();return false;}
   String folder=savedFolder();
   if(!folder.isEmpty()){
    android.net.Uri created=null;
    try{
     android.net.Uri tree=android.net.Uri.parse(folder);
     android.net.Uri parent=android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,android.provider.DocumentsContract.getTreeDocumentId(tree));
     created=android.provider.DocumentsContract.createDocument(getContentResolver(),parent,"application/pdf",filename.replace('/','-'));
     if(created==null)throw new IOException();
     try(InputStream in=new FileInputStream(pending);OutputStream out=getContentResolver().openOutputStream(created,"w")){
      if(out==null)throw new IOException();byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
     }
     runOnUiThread(()->message("Bill saved to selected folder"));return true;
    }catch(Exception ex){
     if(created!=null)try{android.provider.DocumentsContract.deleteDocument(getContentResolver(),created);}catch(Exception ignored){}
     runOnUiThread(()->message("Could not save. Choose the bill folder again in Settings."));return false;
    }finally{pending.delete();}
   }
   picking=true;
   runOnUiThread(()->{
    Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,filename.replace('/','-'));
    try{startActivityForResult(intent,12);}catch(ActivityNotFoundException ex){picking=false;pending.delete();message("No document picker available.");}
   });return true;
  }
 }
 void message(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
 protected void onSaveInstanceState(Bundle b){b.putBoolean("picking",picking);super.onSaveInstanceState(b);}
 protected void onActivityResult(int code,int result,Intent intent){
  super.onActivityResult(code,result,intent);
  if(code==14){
   if(result==RESULT_OK && intent!=null && intent.getData()!=null){
    android.net.Uri tree=intent.getData();
    int flags=intent.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    try{
     if((flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==0)throw new SecurityException();
     getContentResolver().takePersistableUriPermission(tree,flags);
     String old=savedFolder();
     getPreferences(0).edit().putString("billFolder",tree.toString()).apply();
     if(!old.isEmpty()&&!old.equals(tree.toString()))try{getContentResolver().releasePersistableUriPermission(android.net.Uri.parse(old),flags);}catch(SecurityException ignored){}
     web.evaluateJavascript("if(document.getElementById('folderStatus'))document.getElementById('folderStatus').textContent=MilkbookFiles.folderName()",null);
    }catch(SecurityException ex){message("Folder access was not granted");}
   }
   return;
  }
  if(code==13){if(imageSelection!=null){imageSelection.onReceiveValue(result==RESULT_OK && intent!=null && intent.getData()!=null?new android.net.Uri[]{intent.getData()}:null);imageSelection=null;}return;} if(code!=12 && code!=15)return;
  try{if(result==RESULT_OK && intent!=null && intent.getData()!=null){
   try(InputStream in=new FileInputStream(pending);OutputStream out=getContentResolver().openOutputStream(intent.getData(),"wt")){
    if(out==null)throw new IOException();byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
   }if(code==15){
    message("Encrypted transfer saved");
    android.net.Uri uri=intent.getData();
    Intent share=new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    share.setClipData(ClipData.newRawUri("Milkbook transfer",uri));
    try{startActivity(Intent.createChooser(share,"Share encrypted Milkbook file"));}catch(ActivityNotFoundException ignored){}
   }else message("PDF saved");
  }}catch(Exception ex){message(code==15?"Could not save the transfer file.":"Could not save the PDF. Please try again.");}finally{pending.delete();picking=false;}
 }
}


