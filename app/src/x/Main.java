package x;
import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

public class Main extends Activity {
  String path="/sdcard",prefix="",filter="",clip,clipEntry="";boolean cut,appMode;
  final List<String> rows=new ArrayList<String>(),keys=new ArrayList<String>();
  ArrayAdapter<String> ad;TextView title;AlertDialog live;int seen;
  final Handler h=new Handler();
  final Runnable watch=new Runnable(){public void run(){
    boolean fresh=McpService.busy||System.currentTimeMillis()-McpService.when<30000;
    if(McpService.on&&McpService.seq!=seen&&fresh){seen=McpService.seq;showLive();}
    h.postDelayed(this,500);}};

  public void onCreate(Bundle b){
    super.onCreate(b);Ops.ctx=getApplicationContext();
    LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setFitsSystemWindows(true);root.setBackgroundColor(0xff0f172a);
    title=new TextView(this);title.setTextSize(16);title.setTextColor(0xff22d3ee);title.setPadding(32,32,32,16);root.addView(title);
    LinearLayout bar=new LinearLayout(this);
    for(final String n:new String[]{"New","Paste","Apps","MCP"}){Button x=new Button(this);x.setText(n);bar.addView(x,new LinearLayout.LayoutParams(0,-2,1));
      x.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
        if(n.equals("New"))create();else if(n.equals("Paste"))paste();else if(n.equals("Apps")){appMode=true;render();}else settings();}});}
    root.addView(bar);
    EditText s=new EditText(this);s.setHint("Search");s.setSingleLine();root.addView(s);
    s.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence c,int a,int d,int e){}public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence c,int a,int d,int e){filter=c.toString().toLowerCase();render();}});
    ListView list=new ListView(this);root.addView(list);
    ad=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,rows);list.setAdapter(ad);
    list.setOnItemClickListener(new AdapterView.OnItemClickListener(){public void onItemClick(AdapterView<?> a,View v,int i,long id){tap(keys.get(i));}});
    list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener(){public boolean onItemLongClick(AdapterView<?> a,View v,int i,long id){if(!appMode)menu(keys.get(i));return true;}});
    setContentView(root);
  }
  protected void onResume(){super.onResume();render();h.post(watch);}
  protected void onPause(){super.onPause();h.removeCallbacks(watch);}
  boolean inZip(){return Ops.isZip(path)&&!new File(path).isDirectory();}
  void render(){
    rows.clear();keys.clear();title.setText(appMode?"Installed Apps":path+(inZip()?" : /"+prefix:""));
    try{
      if(appMode){for(ApplicationInfo a:getPackageManager().getInstalledApplications(0)){String n=a.loadLabel(getPackageManager())+"\n"+a.packageName;if(n.toLowerCase().contains(filter)){rows.add(n);keys.add(a.sourceDir);}}}
      else{Map<String,Long> m=Ops.list(path,prefix,filter);
        for(int pass=0;pass<2;pass++)for(Map.Entry<String,Long> e:m.entrySet()){boolean d=e.getKey().endsWith("/");if(d!=(pass==0))continue;keys.add(e.getKey());
          rows.add((d?"\uD83D\uDCC1 ":"")+e.getKey()+(e.getValue()>=0?"   ("+android.text.format.Formatter.formatShortFileSize(this,e.getValue())+")":""));}}
    }catch(Exception e){toast(e.getMessage());}
    ad.notifyDataSetChanged();
  }
  void tap(String k){
    if(appMode){appMode=false;path=k;prefix="";}
    else if(k.endsWith("/")){if(inZip())prefix+=k;else path=new File(path,k).getPath();}
    else if(!inZip()&&Ops.isZip(k)){path=new File(path,k).getPath();prefix="";}
    else{view(k);return;}
    render();
  }
  JSONObject target(String k)throws Exception{
    return inZip()?new JSONObject().put("path",path).put("entry",prefix+k):new JSONObject().put("path",new File(path,k).getPath());
  }
  void task(final String op,final JSONObject a){
    toast("Working…");
    new Thread(){public void run(){String m;try{Ops.run(op,a);m="Done";}catch(Exception e){m=e.getMessage();}final String r=m;
      h.post(new Runnable(){public void run(){toast(r);render();}});}}.start();
  }
  interface Text{void ok(String s)throws Exception;}
  void ask(String t,String value,final Text cb){
    final EditText e=new EditText(this);e.setText(value);
    new AlertDialog.Builder(this).setTitle(t).setView(e).setNegativeButton("Cancel",null).setPositiveButton("OK",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){
      try{cb.ok(e.getText().toString().trim());}catch(Exception x){toast(x.getMessage());}}}).show();
  }
  void create(){
    final String[] n={"File","Folder","Zip"};
    new AlertDialog.Builder(this).setItems(n,new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,final int w){
      ask("New "+n[w],"",new Text(){public void ok(String s)throws Exception{
        if(s.length()==0)return;
        if(!inZip()&&new File(path,s).exists()){toast("Already exists");return;}
        if(inZip()){if(w==2){toast("Not available inside a zip");return;}
          if(w==0)task("write",target(s).put("content",""));
          else{File t=new File(getCacheDir(),"empty"+System.nanoTime());t.mkdirs();task("copy",new JSONObject().put("path",t.getPath()).put("to",path).put("toEntry",prefix+s));}}
        else if(w==0)task("write",target(s).put("content",""));
        else if(w==1)task("mkdir",target(s));
        else task("zip",new JSONObject().put("path","").put("to",new File(path,s.endsWith(".zip")?s:s+".zip").getPath()));
      }});}}).show();
  }
  void menu(final String k){
    final String[] n=inZip()?new String[]{"Copy","Delete"}:new String[]{"Copy","Move","Rename","Delete","Zip","Unzip"};
    new AlertDialog.Builder(this).setTitle(k).setItems(n,new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){
      try{
        final JSONObject a=target(k);String m=n[w];final String p=a.getString("path");
        if(m.equals("Copy")||m.equals("Move")){clip=p;clipEntry=a.optString("entry");cut=m.equals("Move");toast("Open a folder or zip, then Paste");}
        else if(m.equals("Rename"))ask("Rename",new File(p).getName(),new Text(){public void ok(String s)throws Exception{task("move",a.put("to",new File(path,s).getPath()));}});
        else if(m.equals("Delete"))new AlertDialog.Builder(Main.this).setMessage("Delete "+k+"?").setNegativeButton("Cancel",null).setPositiveButton("Delete",new DialogInterface.OnClickListener(){public void onClick(DialogInterface x,int y){task("delete",a);}}).show();
        else if(m.equals("Zip"))task("zip",a.put("to",p+".zip"));
        else task("unzip",a.put("to",p+"_extracted"));
      }catch(Exception e){toast(e.getMessage());}
    }}).show();
  }
  void paste(){
    if(clip==null||appMode){toast("Nothing to paste here");return;}
    try{
      String n=new File(clipEntry.length()>0?clipEntry:clip).getName();
      JSONObject a=new JSONObject().put("path",clip).put("entry",clipEntry);
      if(inZip()){if(clipEntry.length()>0){toast("Extract to a folder first");return;}a.put("to",path).put("toEntry",prefix+n);}
      else a.put("to",new File(path,n).getPath());
      task(cut?"move":"copy",a);if(cut)clip=null;
    }catch(Exception e){toast(e.getMessage());}
  }
  void view(final String k){
    try{
      final JSONObject a=target(k);
      String raw=Ops.run("read",new JSONObject(a.toString()).put("base64",true));final boolean axml=raw.startsWith("<");
      byte[] d=axml?raw.getBytes("UTF-8"):android.util.Base64.decode(raw,0);
      AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(k).setNegativeButton("Close",null);
      Bitmap bm=k.matches("(?i).*\\.(png|jpg|jpeg|webp|gif)")?BitmapFactory.decodeByteArray(d,0,d.length):null;
      if(bm!=null){ImageView v=new ImageView(this);v.setImageBitmap(bm);v.setAdjustViewBounds(true);b.setView(v);}
      else{
        boolean binary=false;for(int i=0;i<d.length&&i<4000;i++)if(d[i]==0){binary=true;break;}
        final boolean editable=!binary&&d.length<200000;
        String s=editable?new String(d,"UTF-8"):binary?hex(d):new String(d,0,60000,"UTF-8");
        final EditText e=new EditText(this);e.setText(s);e.setTypeface(Typeface.MONOSPACE);e.setTextSize(12);e.setFocusableInTouchMode(editable);b.setView(e);
        if(editable&&!axml)b.setPositiveButton("Save",new DialogInterface.OnClickListener(){public void onClick(DialogInterface x,int y){
          try{task("write",a.put("content",e.getText().toString()));}catch(Exception z){toast(z.getMessage());}}});
      }
      b.show();
    }catch(Exception e){toast(e.getMessage());}
  }
  static String hex(byte[] d){StringBuilder o=new StringBuilder();for(int i=0;i<d.length&&i<4096;i++)o.append(String.format("%02x%s",d[i]&255,i%8==7?"\n":" "));return o.toString();}
  void showLive(){
    String t=(McpService.busy?"● Running: ":"✓ Done: ")+McpService.title,s=McpService.body;
    if(s.length()>20000)s=s.substring(0,20000);
    if(live==null||!live.isShowing()){
      live=new AlertDialog.Builder(this).setTitle(t).setMessage(s).setNegativeButton("Hide",null).setPositiveButton("Open folder",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){
        File f=new File(McpService.path);if(McpService.path.length()==0)return;appMode=false;prefix="";path=f.isDirectory()?f.getPath():f.getParent();render();}}).show();
    }else{live.setTitle(t);live.setMessage(s);}
  }
  void settings(){
    final SharedPreferences p=getSharedPreferences("p",0);
    final String[] n={"MCP URL",McpService.on?"Stop MCP":"Start MCP","Shizuku: "+(Ops.shizuku()?"ON":"OFF"),"Allow all files access"};
    new AlertDialog.Builder(this).setTitle(McpService.status).setItems(n,new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){
      try{
        if(w==0)ask("MCP URL from deploy.sh",p.getString("url",""),new Text(){public void ok(String s){p.edit().putString("url",s).commit();}});
        else if(w==1){Intent i=new Intent(Main.this,McpService.class);
          if(McpService.on)stopService(i);
          else if(!p.getString("url","").startsWith("https://"))toast("Set the MCP URL first");
          else{if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
            if(Build.VERSION.SDK_INT>=26)Context.class.getMethod("startForegroundService",Intent.class).invoke(Main.this,i);else startService(i);}}
        else if(w==2){final boolean v=!Ops.shizuku();p.edit().putBoolean("shizuku",v).commit();
          if(v)new Thread(){public void run(){String m;try{m=new String(Ops.sh("id",null));}catch(Exception e){m=e.getMessage();p.edit().putBoolean("shizuku",false).commit();}
            final String r=m;h.post(new Runnable(){public void run(){toast(r);}});}}.start();}
        else if(Build.VERSION.SDK_INT>=30)startActivity(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",Uri.parse("package:"+getPackageName())));
        else if(Build.VERSION.SDK_INT>=23)requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"},2);
      }catch(Exception e){toast(e.getMessage());}
    }}).show();
  }
  public void onBackPressed(){
    if(appMode)appMode=false;
    else if(inZip()&&prefix.length()>0)prefix=prefix.substring(0,prefix.lastIndexOf('/',prefix.length()-2)+1);
    else if(!path.equals("/")&&!path.equals("/sdcard")){path=path.startsWith("/data/app")?"/sdcard":new File(path).getParent();}
    else{super.onBackPressed();return;}
    render();
  }
  void toast(String s){Toast.makeText(this,s,1).show();}
}
