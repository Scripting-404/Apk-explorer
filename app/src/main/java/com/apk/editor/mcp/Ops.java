package com.apk.editor.mcp;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import com.apk.editor.utils.Bridge;
import com.apk.editor.utils.ZipAlign;
import android.util.Base64;
import org.json.JSONObject;
import com.apk.editor.utils.APKSigner;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** File engine shared by the UI and MCP. */
public class Ops {
  static Context ctx;
  static boolean shizuku(){return ctx.getSharedPreferences("p",0).getBoolean("shizuku",false);}
  static String q(String s){return "'"+s.replace("'","'\\''")+"'";}
  static boolean isZip(String p){return p.matches("(?i).*\\.(zip|apk|jar|apks|xapk|apkm)");}

  static byte[] sh(String cmd,InputStream in)throws Exception{
    File dex=new File(ctx.getFilesDir(),"rish.dex");
    if(!dex.exists()){
      ZipFile z=new ZipFile(ctx.getPackageManager().getApplicationInfo("moe.shizuku.privileged.api",0).sourceDir);
      FileOutputStream o=new FileOutputStream(dex);copy(z.getInputStream(z.getEntry("assets/rish_shizuku.dex")),o);o.close();z.close();dex.setReadOnly();
    }
    ProcessBuilder b=new ProcessBuilder("/system/bin/app_process","-Djava.class.path="+dex,"/system/bin","--nice-name=rish","rikka.shizuku.shell.ShizukuShellLoader","-c",cmd);
    b.environment().put("RISH_APPLICATION_ID",ctx.getPackageName());
    if(in==null)b.redirectErrorStream(true);
    final Process p=b.start();
    Timer t=new Timer();t.schedule(new TimerTask(){public void run(){p.destroy();}},120000);
    try{
      if(in!=null)copy(in,p.getOutputStream());p.getOutputStream().close();
      byte[] out=bytes(p.getInputStream());
      if(p.waitFor()!=0)throw new IOException("Shell failed: "+new String(out,"UTF-8"));
      return out;
    }finally{t.cancel();}
  }
  static void copy(InputStream in,OutputStream o)throws IOException{byte[] b=new byte[65536];int n;try{while((n=in.read(b))>0)o.write(b,0,n);}finally{in.close();}}
  static byte[] bytes(InputStream in)throws IOException{ByteArrayOutputStream o=new ByteArrayOutputStream();copy(in,o);return o.toByteArray();}

  /** Readable copy of a path, through Shizuku when Android blocks direct access. */
  static File local(String path)throws Exception{
    File f=new File(path);
    if(f.canRead()||!shizuku())return f;
    File t=File.createTempFile("r",null,ctx.getCacheDir());
    FileOutputStream o=new FileOutputStream(t);o.write(sh("cat "+q(path),null));o.close();return t;
  }
  static void save(String path,InputStream in)throws Exception{
    OutputStream o;
    try{o=new FileOutputStream(path);}catch(IOException e){if(!shizuku())throw e;sh("cat > "+q(path),in);return;}
    copy(in,o);o.close();
  }
  static TreeMap<String,Long> list(String path,String prefix,String filter)throws Exception{
    TreeMap<String,Long> m=new TreeMap<String,Long>();
    if(isZip(path)&&!new File(path).isDirectory()){
      ZipFile z=new ZipFile(local(path));
      for(Enumeration<? extends ZipEntry> en=z.entries();en.hasMoreElements();){
        ZipEntry e=en.nextElement();String n=e.getName();
        if(!n.startsWith(prefix)||n.equals(prefix))continue;
        String r=n.substring(prefix.length());
        if(filter.length()>0){if(r.toLowerCase().contains(filter))m.put(r,e.getSize());continue;}
        int s=r.indexOf('/');
        if(s>=0)m.put(r.substring(0,s+1),-1L);else m.put(r,e.getSize());
      }
      z.close();return m;
    }
    File[] fs=new File(path).listFiles();
    if(fs!=null){for(File f:fs)if(f.getName().toLowerCase().contains(filter))m.put(f.getName()+(f.isDirectory()?"/":""),f.isDirectory()?-1L:f.length());}
    else if(shizuku()){for(String n:new String(sh("ls -1Ap "+q(path),null),"UTF-8").split("\n"))if(n.length()>0&&n.toLowerCase().contains(filter))m.put(n,n.endsWith("/")?-1L:-2L);}
    else throw new IOException("No access. Allow all files access or enable Shizuku.");
    return m;
  }
  static void cp(File a,File b)throws IOException{
    if(a.isDirectory()){
      if((b.getCanonicalPath()+"/").startsWith(a.getCanonicalPath()+"/"))throw new IOException("Cannot copy a folder into itself");
      b.mkdirs();for(File c:a.listFiles())cp(c,new File(b,c.getName()));
    }else{OutputStream o=new FileOutputStream(b);copy(new FileInputStream(a),o);o.close();}
  }
  static void rm(File f)throws IOException{File[] c=f.listFiles();if(c!=null)for(File x:c)rm(x);if(!f.delete())throw new IOException("Cannot delete "+f);}
  static void pack(ZipOutputStream z,File f,String name)throws IOException{
    if(f.isDirectory()){z.putNextEntry(new ZipEntry(name+"/"));for(File c:f.listFiles())pack(z,c,name+"/"+c.getName());}
    else{z.putNextEntry(new ZipEntry(name));copy(new FileInputStream(f),z);}
  }
  /** Rewrites a zip: removes entry (or folder), optionally adds a file or folder there. */
  static void edit(String path,String entry,File add)throws Exception{
    String name=entry.endsWith("/")?entry.substring(0,entry.length()-1):entry;
    File out=File.createTempFile("z",null,ctx.getCacheDir());
    ZipOutputStream o=new ZipOutputStream(new FileOutputStream(out));
    ZipFile z=new ZipFile(local(path));
    for(Enumeration<? extends ZipEntry> en=z.entries();en.hasMoreElements();){
      ZipEntry e=en.nextElement();String n=e.getName();
      if(n.equals(name)||n.startsWith(name+"/"))continue;
      ZipEntry c=new ZipEntry(e);if(c.getMethod()!=0)c.setCompressedSize(-1);
      o.putNextEntry(c);copy(z.getInputStream(e),o);
    }
    if(add!=null)pack(o,add,name);
    o.close();z.close();save(path,new FileInputStream(out));out.delete();
  }

  public static synchronized String run(String op,JSONObject a)throws Exception{
    String p=a.optString("path"),to=a.optString("to"),entry=a.optString("entry");
    if(op.equals("shell")){if(!shizuku())throw new IOException("Shizuku is disabled");return new String(sh(a.getString("cmd"),null),"UTF-8");}
    if(op.equals("apps")){StringBuilder s=new StringBuilder();
      for(ApplicationInfo i:ctx.getPackageManager().getInstalledApplications(0)){String n=i.loadLabel(ctx.getPackageManager())+"\t"+i.packageName+"\t"+i.sourceDir;if(n.toLowerCase().contains(a.optString("query").toLowerCase()))s.append(n).append('\n');}
      return s.toString();}
    if(op.equals("device")){
      android.os.StatFs sf=new android.os.StatFs(android.os.Environment.getExternalStorageDirectory().getPath());boolean all=false;
      try{all=(Boolean)android.os.Environment.class.getMethod("isExternalStorageManager").invoke(null);}catch(Exception e){}
      return android.os.Build.MODEL+"\nandroid_sdk="+android.os.Build.VERSION.SDK_INT+"\nabis="+Arrays.toString(android.os.Build.SUPPORTED_ABIS)+"\nfree_bytes="+sf.getAvailableBytes()+"\nshizuku_enabled="+shizuku()+"\nall_files_access="+all;}
    if(op.equals("app"))return app(a);
    if(op.startsWith("scan_")||op.startsWith("lib_"))return Scan.run(op,a);
    if(op.equals("settings")){
      if(a.has("accent"))Look.setAccent(ctx,a.getInt("accent"));
      if(a.has("amoled"))Look.setAmoled(ctx,a.getBoolean("amoled"));
      Mcp.recreateTop();return "accent="+Look.accent(ctx)+" amoled="+Look.amoled(ctx);}
    if(p.length()==0)throw new IOException("path is required");
    if(op.equals("sign")){new APKSigner().sign(new File(p),new File(to),ctx);return "OK";}
    if(op.equals("stat")){File f=new File(p);return "exists="+f.exists()+" dir="+f.isDirectory()+" size="+f.length()+" modified="+new Date(f.lastModified())+" read="+f.canRead()+" write="+f.canWrite();}
    if(op.equals("append")){byte[] old=get(p,entry);return run("write",new JSONObject().put("path",p).put("entry",entry).put("content",(old==null?"":new String(old,"UTF-8"))+a.getString("content")));}
    if(op.equals("replace")){
      byte[] old=get(p,entry);if(old==null)throw new IOException("Not found");
      String t=new String(old,"UTF-8"),fd=a.getString("find"),rp=a.optString("with"),x;int n=0;
      if(a.optBoolean("regex")){java.util.regex.Matcher m=java.util.regex.Pattern.compile(fd).matcher(t);while(m.find())n++;x=m.reset().replaceAll(rp);}
      else{for(int i=t.indexOf(fd);fd.length()>0&&i>=0;i=t.indexOf(fd,i+fd.length()))n++;x=t.replace(fd,rp);}
      if(n==0)return "0 matches";
      run("write",new JSONObject().put("path",p).put("entry",entry).put("content",x));return n+" replaced";}
    if(op.equals("hash")){byte[] d=get(p,entry);if(d==null)throw new IOException("Not found");StringBuilder s=new StringBuilder();
      for(byte b:java.security.MessageDigest.getInstance(a.optString("algo","SHA-256")).digest(d))s.append(String.format("%02x",b&255));return s.toString();}
    if(op.equals("grep")){StringBuilder s=new StringBuilder();grep(local(p),a.getString("query"),a.optBoolean("regex"),s);return s.length()==0?"No matches":s.toString();}
    if(op.equals("pack")){if(new File(to).exists())throw new IOException("Destination exists: "+to);ZipOutputStream z=new ZipOutputStream(new FileOutputStream(to));packRoot(z,new File(p),"");z.close();return "OK";}
    if(op.equals("align")){RandomAccessFile r=new RandomAccessFile(local(p),"r");OutputStream w=new FileOutputStream(to);ZipAlign.alignZip(r,w);w.close();r.close();return "OK";}
    if(op.equals("apk_info")){PackageManager pm=ctx.getPackageManager();String f=local(p).getPath();PackageInfo i=pm.getPackageArchiveInfo(f,4096);if(i==null)throw new IOException("Not a valid APK");
      ApplicationInfo ai=i.applicationInfo;ai.sourceDir=f;ai.publicSourceDir=f;
      return i.packageName+"\nlabel="+ai.loadLabel(pm)+"\nversion="+i.versionName+" ("+i.versionCode+")\ntarget="+ai.targetSdkVersion+"\npermissions="+Arrays.toString(i.requestedPermissions);}
    if(op.equals("dex2smali")){Bridge.dexToSmali(local(p),new File(to),a.optString("dex","classes.dex"));return "OK";}
    if(op.equals("smali2dex")){Bridge.smaliToDex(new File(p),new File(to),ctx);return "OK";}
    if(op.equals("install"))return run("shell",new JSONObject().put("cmd","pm install -r -d "+q(p)));
    if(op.equals("open")){Mcp.pendingOpen=p;return "Queued: the APK opens in the explorer when the app is in front";}
    if((op.equals("delete")||op.equals("move"))&&entry.length()==0&&new File(p).getCanonicalPath().matches("/|/sdcard|/storage(/emulated(/0)?)?"))throw new IOException("Refusing to touch a storage root");
    if(op.equals("ls")||op.equals("search")){StringBuilder s=new StringBuilder();
      if(op.equals("search")){find(new File(p),a.getString("query").toLowerCase(),s);return s.toString();}
      for(Map.Entry<String,Long> e:list(p,entry,"").entrySet())s.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
      return s.toString();}
    if(op.equals("read")){
      byte[] d;
      if(entry.length()>0){ZipFile z=new ZipFile(local(p));ZipEntry e=z.getEntry(entry);if(e==null||e.getSize()>20000000)throw new IOException("Entry missing or too large");d=bytes(z.getInputStream(e));z.close();}
      else{File f=local(p);if(f.length()>20000000)throw new IOException("Larger than 20 MB");d=bytes(new FileInputStream(f));}
      if(d.length>8&&d[0]==3&&d[1]==0&&d[2]==8)return Axml.decode(d);
      int off=a.optInt("offset",0),ln=a.optInt("length",-1);
      if(off>0||ln>=0){int s0=Math.min(off,d.length);d=Arrays.copyOfRange(d,s0,ln<0?d.length:Math.min(d.length,s0+ln));}
      if(a.optBoolean("base64"))return Base64.encodeToString(d,Base64.NO_WRAP);
      return new String(d,"UTF-8");
    }
    if(op.equals("write")){
      byte[] d=a.optBoolean("base64")?Base64.decode(a.getString("content"),0):a.getString("content").getBytes("UTF-8");
      if(entry.length()>0){File t=File.createTempFile("w",null,ctx.getCacheDir());save(t.getPath(),new ByteArrayInputStream(d));edit(p,entry,t);t.delete();}
      else save(p,new ByteArrayInputStream(d));
    }else if(op.equals("mkdir")){if(!new File(p).mkdirs()){if(!shizuku())throw new IOException("Cannot create folder");sh("mkdir -p "+q(p),null);}}
    else if(op.equals("delete")){
      if(entry.length()>0)edit(p,entry,null);
      else try{rm(new File(p));}catch(IOException e){if(!shizuku())throw e;sh("rm -rf "+q(p),null);}
    }else if(op.equals("copy")||op.equals("move")){
      String toEntry=a.optString("toEntry");
      if(entry.length()>0){ /* extract from zip */
        ZipFile z=new ZipFile(local(p));String root=new File(to).getCanonicalPath();
        for(Enumeration<? extends ZipEntry> en=z.entries();en.hasMoreElements();){ZipEntry e=en.nextElement();String n=e.getName();
          if(e.isDirectory()||!(entry.endsWith("/")?n.startsWith(entry):n.equals(entry)))continue;
          File f=entry.endsWith("/")?new File(to,n.substring(entry.length())):new File(to);
          if(!(f.getCanonicalPath()+"/").startsWith(root+"/"))continue;
          f.getParentFile().mkdirs();save(f.getPath(),z.getInputStream(e));}
        z.close();
      }else if(toEntry.length()>0){edit(to,toEntry,local(p));}
      else{
        if(new File(to).exists())throw new IOException("Destination exists: "+to);
        boolean mv=op.equals("move");
        if(!mv||!new File(p).renameTo(new File(to))){
          try{cp(new File(p),new File(to));if(mv)rm(new File(p));}
          catch(Exception e){if(!shizuku())throw e;sh((mv?"mv ":"cp -r ")+q(p)+" "+q(to),null);}
        }
      }
    }else if(op.equals("zip")){
      if(new File(to).exists())throw new IOException("Destination exists: "+to);
      ZipOutputStream z=new ZipOutputStream(new FileOutputStream(to));
      if(p.length()>0)pack(z,new File(p),new File(p).getName());z.close();
    }else if(op.equals("unzip")){
      ZipFile z=new ZipFile(local(p));String root=new File(to).getCanonicalPath();
      for(Enumeration<? extends ZipEntry> en=z.entries();en.hasMoreElements();){ZipEntry e=en.nextElement();File f=new File(to,e.getName());
        if(!(f.getCanonicalPath()+"/").startsWith(root+"/"))continue;
        if(e.isDirectory())f.mkdirs();else{f.getParentFile().mkdirs();save(f.getPath(),z.getInputStream(e));}}
      z.close();
    }else throw new IOException("Unknown operation "+op);
    return "OK";
  }
  static byte[] get(String p,String entry)throws Exception{
    if(entry.length()>0){ZipFile z=new ZipFile(local(p));try{ZipEntry e=z.getEntry(entry);return e==null?null:bytes(z.getInputStream(e));}finally{z.close();}}
    File f=local(p);return f.exists()?bytes(new FileInputStream(f)):null;
  }
  static String app(JSONObject a)throws Exception{
    String k=a.getString("package"),act=a.optString("action","info");PackageManager pm=ctx.getPackageManager();
    if(act.equals("info")){PackageInfo i=pm.getPackageInfo(k,4096);ApplicationInfo ai=i.applicationInfo;
      return k+"\nlabel="+ai.loadLabel(pm)+"\nversion="+i.versionName+" ("+i.versionCode+")\ntarget="+ai.targetSdkVersion+"\napk="+ai.sourceDir+"\nsplits="+Arrays.toString(ai.splitSourceDirs)+"\ndata="+ai.dataDir+"\npermissions="+Arrays.toString(i.requestedPermissions);}
    String c=act.equals("launch")?"monkey -p "+q(k)+" -c android.intent.category.LAUNCHER 1":act.equals("stop")?"am force-stop "+q(k):act.equals("uninstall")?"pm uninstall "+q(k)
      :act.equals("clear")?"pm clear "+q(k):act.equals("enable")?"pm enable "+q(k):act.equals("disable")?"pm disable-user "+q(k):null;
    if(c==null)throw new IOException("Unknown action "+act);
    return run("shell",new JSONObject().put("cmd",c));
  }
  static void grep(File f,String q,boolean rx,StringBuilder s)throws Exception{
    if(s.length()>30000)return;
    if(f.isDirectory()){File[] c=f.listFiles();if(c!=null)for(File x:c)grep(x,q,rx,s);return;}
    if(isZip(f.getName())){ZipFile z=new ZipFile(f);for(Enumeration<? extends ZipEntry> en=z.entries();en.hasMoreElements();){ZipEntry e=en.nextElement();if(!e.isDirectory()&&e.getSize()<2000000)scan(f.getPath()+"!"+e.getName(),bytes(z.getInputStream(e)),q,rx,s);}z.close();return;}
    if(f.length()<2000000)scan(f.getPath(),bytes(new FileInputStream(f)),q,rx,s);
  }
  static void scan(String name,byte[] d,String q,boolean rx,StringBuilder s)throws Exception{
    for(int i=0;i<d.length&&i<4000;i++)if(d[i]==0)return;
    String[] L=new String(d,"UTF-8").split("\n");java.util.regex.Pattern pt=rx?java.util.regex.Pattern.compile(q):null;
    for(int i=0;i<L.length&&s.length()<30000;i++)if(rx?pt.matcher(L[i]).find():L[i].contains(q))s.append(name).append(':').append(i+1).append(": ").append(L[i].length()>200?L[i].substring(0,200):L[i]).append('\n');
  }
  static void packRoot(ZipOutputStream z,File d,String pre)throws IOException{
    File[] c=d.listFiles();if(c==null)return;Arrays.sort(c);
    for(File f:c){String n=pre+f.getName();
      if(f.isDirectory()){packRoot(z,f,n+"/");continue;}
      ZipEntry e=new ZipEntry(n);
      if(n.equals("resources.arsc")){e.setMethod(ZipEntry.STORED);e.setSize(f.length());e.setCompressedSize(f.length());CRC32 cr=new CRC32();InputStream in=new FileInputStream(f);byte[] b=new byte[65536];int r;while((r=in.read(b))>0)cr.update(b,0,r);in.close();e.setCrc(cr.getValue());}
      z.putNextEntry(e);copy(new FileInputStream(f),z);z.closeEntry();}
  }
  static void find(File f,String q,StringBuilder s){File[] c=f.listFiles();if(c!=null)for(File x:c){if(s.length()>30000)return;if(x.getName().toLowerCase().contains(q))s.append(x.getPath()).append('\n');if(x.isDirectory())find(x,q,s);}}
}
