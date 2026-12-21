package com.apk.editor.mcp;
import android.content.Context;
import android.content.pm.ApplicationInfo;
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
    if(op.equals("settings")){
      if(a.has("accent"))Look.setAccent(ctx,a.getInt("accent"));
      if(a.has("amoled"))Look.setAmoled(ctx,a.getBoolean("amoled"));
      Mcp.recreateTop();return "accent="+Look.accent(ctx)+" amoled="+Look.amoled(ctx);}
    if(p.length()==0)throw new IOException("path is required");
    if(op.equals("sign")){new APKSigner().sign(new File(p),new File(to),ctx);return "OK";}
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
  static void find(File f,String q,StringBuilder s){File[] c=f.listFiles();if(c!=null)for(File x:c){if(s.length()>30000)return;if(x.getName().toLowerCase().contains(q))s.append(x.getPath()).append('\n');if(x.isDirectory())find(x,q,s);}}
}
