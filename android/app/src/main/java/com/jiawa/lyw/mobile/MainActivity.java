package com.jiawa.lyw.mobile;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final String LOCAL = "https://appassets.androidplatform.net";
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private ValueCallback<Uri[]> chooser;
    private WebView web;
    private String base, secureBase;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            base = new String(read(getAssets().open("server.txt"),1024),StandardCharsets.UTF_8).trim();
            secureBase = base.replaceFirst("^http:", "https:");
        } catch(IOException e) { throw new IllegalStateException(e); }
        web = new WebView(this);
        if(android.os.Build.VERSION.SDK_INT >= 35) {
            web.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()
                        |WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(true);
        web.addJavascriptInterface(new Bridge(),"Native");
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
                Uri uri=req.getUrl();
                try {
                    if(uri.toString().startsWith(LOCAL+"/") && "GET".equals(req.getMethod())){
                        String path=uri.getPath().substring(1);
                        if(path.equals("remote") && !req.isForMainFrame())return photo(uri.getQueryParameter("src"));
                        if(!path.contains("..") && !path.startsWith("/")){
                            String mime=path.endsWith(".svg")?"image/svg+xml":path.endsWith(".js")?"application/javascript":
                                path.endsWith(".css")?"text/css":path.endsWith(".jpg")?"image/jpeg":"text/html";
                            return new WebResourceResponse(mime,"UTF-8",getAssets().open(path));
                        }
                    }
                } catch(Exception ignored){}
                return new WebResourceResponse("text/plain","UTF-8",null);
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> callback,FileChooserParams params){
                if(chooser!=null)chooser.onReceiveValue(null);
                chooser=callback;
                Intent pick=new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE);
                try { startActivityForResult(pick,1); }
                catch(android.content.ActivityNotFoundException e){chooser.onReceiveValue(null);chooser=null;}
                return true;
            }
        });
        setContentView(web);
        web.loadUrl(LOCAL+"/index.html");
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=1||chooser==null)return;
        Uri[] files=null;
        if(result==RESULT_OK && data!=null){
            android.content.ClipData clip=data.getClipData();
            if(clip!=null){
                files=new Uri[Math.min(clip.getItemCount(),9)];
                for(int i=0;i<files.length;i++)files[i]=clip.getItemAt(i).getUri();
            }else if(data.getData()!=null)files=new Uri[]{data.getData()};
        }
        if(files!=null)for(Uri file:files)if(file==null||!"content".equals(file.getScheme())){files=null;break;}
        chooser.onReceiveValue(files);
        chooser=null;
    }

    private static byte[] read(InputStream stream,int limit)throws IOException{
        if(stream==null)return new byte[0];
        try(InputStream in=stream; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[16384];
            int count;
            while((count=in.read(buffer))!=-1){
                if(out.size()+count>limit)throw new IOException();
                out.write(buffer,0,count);
            }
            return out.toByteArray();
        }
    }
    private HttpURLConnection connect(String url,int timeout)throws IOException{
        if(!(url.startsWith(base+"/") || url.startsWith(secureBase+"/")) || Uri.parse(url).getPath().contains("..") || url.contains("\\"))throw new IOException();
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);
        c.setReadTimeout(timeout);
        return c;
    }
    private WebResourceResponse photo(String src)throws IOException{
        if(src==null||!(src.startsWith(base+"/uploads/")||src.startsWith(secureBase+"/uploads/")))throw new IOException();
        HttpURLConnection c=connect(src,30000);
        try {
            String type=c.getContentType();
            if(c.getResponseCode()!=200||type==null||!type.matches("image/(jpeg|png|webp|gif|avif|jpg)(;.*)?"))throw new IOException();
            return new WebResourceResponse(type.split(";")[0],null,new ByteArrayInputStream(read(c.getInputStream(),16*1024*1024)));
        } finally {c.disconnect();}
    }
    private JSONObject send(JSONObject req)throws Exception{
        String url=req.getString("url"), method=req.getString("method");
        boolean encrypted=url.startsWith(secureBase+"/web/");
        if(!encrypted&&!url.startsWith(base+"/web/"))throw new IOException();
        JSONObject header=req.getJSONObject("header");
        JSONObject data=req.optJSONObject("data");
        boolean get=method.equals("GET");
        if(!encrypted && (!get||header.length()!=0))throw new IOException();
        if(get && data!=null){
            Uri.Builder builder=Uri.parse(url).buildUpon();
            for(Iterator<String> it=data.keys();it.hasNext();){
                String key=it.next();
                if(!data.isNull(key))builder.appendQueryParameter(key,data.getString(key));
            }
            url=builder.build().toString();
        }
        HttpURLConnection c=connect(url,req.optInt("timeout",30000));
        try {
            c.setRequestMethod(method);
            for(String key:new String[]{"Cookie","Authorization"})
                if(header.has(key))c.setRequestProperty(key,header.getString(key));
            if(!get && req.has("data")){
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json; charset=UTF-8");
                byte[] body=req.get("data").toString().getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(body.length);
                try(OutputStream out=c.getOutputStream()){out.write(body);}
            }
            int code=c.getResponseCode();
            byte[] bytes=read(code>=400?c.getErrorStream():c.getInputStream(),8*1024*1024);
            return new JSONObject().put("statusCode",code).put("data",new String(bytes,StandardCharsets.UTF_8))
                .put("header",new JSONObject().put("Set-Cookie",c.getHeaderField("Set-Cookie")));
        } finally {c.disconnect();}
    }
    public final class Bridge {
        @JavascriptInterface public void request(int id,String payload){
            workers.execute(()->{
                JSONObject result=null;
                try {result=send(new JSONObject(payload));} catch(Exception ignored){}
                String script="complete("+id+","+result+")";
                runOnUiThread(()->{if(!isDestroyed())web.evaluateJavascript(script,null);});
            });
        }
        @JavascriptInterface public void share(String text){
            runOnUiThread(()->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT,text),"分享旅行")));
        }
        @JavascriptInterface public void map(double lat,double lon){
            runOnUiThread(()->{
                String point=lat+","+lon;
                try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("geo:"+point+"?q="+point))); }
                catch(android.content.ActivityNotFoundException e){Toast.makeText(MainActivity.this,"请先安装地图应用",Toast.LENGTH_SHORT).show();}
            });
        }
    }
    @Override public void onBackPressed(){
        web.evaluateJavascript("window.back && window.back()",value->{if(!"true".equals(value))finish();});
    }
    @Override protected void onPause(){
        web.evaluateJavascript("window.sessionVisible && sessionVisible(false)",null);
        web.onPause();
        super.onPause();
    }
    @Override protected void onResume(){
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.sessionVisible && sessionVisible(true)",null);
    }
    @Override protected void onDestroy(){
        workers.shutdownNow();
        web.destroy();
        super.onDestroy();
    }
}
