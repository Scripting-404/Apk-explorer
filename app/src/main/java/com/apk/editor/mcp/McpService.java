package com.apk.editor.mcp;
import android.app.*;
import android.content.*;
import android.os.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;

public class McpService extends Service {
  static volatile boolean on,busy; static volatile int seq; static volatile long when;
  static volatile long authWhen;
  static volatile String authId="",authClient="",authCode="";
  static volatile String title="",body="",path="",status="Stopped";
  PowerManager.WakeLock lock; Thread worker;
  public IBinder onBind(Intent i){return null;}
  public int onStartCommand(Intent i,int f,int id){
    if(i!=null&&"stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
    Ops.ctx=getApplicationContext();
    if(i!=null&&("allow".equals(i.getAction())||"deny".equals(i.getAction()))){answer(i.getStringExtra("id"),"allow".equals(i.getAction()));return START_STICKY;}
    Notification.Builder n=new Notification.Builder(this).setSmallIcon(getApplicationInfo().icon).setContentTitle("MCP is active").setContentText("AI can access files on this phone").setOngoing(true)
      .setContentIntent(PendingIntent.getActivity(this,0,getPackageManager().getLaunchIntentForPackage(getPackageName()),0x04000000))
      .addAction(0,"Stop",PendingIntent.getService(this,1,new Intent(this,McpService.class).setAction("stop"),0x04000000));
    if(Build.VERSION.SDK_INT>=26)try{
      Class<?> c=Class.forName("android.app.NotificationChannel");
      Object ch=c.getConstructor(String.class,CharSequence.class,int.class).newInstance("mcp","MCP",2);
      NotificationManager.class.getMethod("createNotificationChannel",c).invoke(getSystemService(NOTIFICATION_SERVICE),ch);
      Notification.Builder.class.getMethod("setChannelId",String.class).invoke(n,"mcp");
    }catch(Exception e){}
    Notification nt=n.build();
    try{Service.class.getMethod("startForeground",int.class,Notification.class,int.class).invoke(this,1,nt,0x40000000);}
    catch(Exception e){startForeground(1,nt);}
    if(worker==null){
      lock=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"apkx:mcp");lock.acquire();
      on=true;worker=new Thread(){public void run(){loop();}};worker.start();
    }
    return START_STICKY;
  }
  void loop(){
    String url=getSharedPreferences("p",0).getString("url","");
    while(on&&worker==Thread.currentThread()){
      try{
        String job=http(url.replace("/mcp?","/poll?"),null);status="Connected";
        if(job.length()==0||!on)continue;
        JSONObject j=new JSONObject(job);
        if("auth".equals(j.getString("name"))){auth(j);continue;}
        JSONObject a=j.getJSONObject("args"),r=new JSONObject().put("id",j.getString("id"));
        String op=j.getString("name").substring(6);
        path=a.optString("path");title=op.toUpperCase()+"  "+(path.length()>0?path:a.optString("src",a.optString("coord",a.optString("query"))))+" "+a.optString("entry");
        body=op.equals("write")?a.optString("content"):a.toString(2);busy=true;seq++;
        try{
          String out=Ops.run(op,a);if(out.length()>60000)out=out.substring(0,60000)+"\n(truncated)";
          if(!op.equals("write"))body=out;r.put("text",out);
        }catch(Exception e){body="Error: "+e.getMessage();r.put("text",String.valueOf(e.getMessage())).put("error",true);}
        busy=false;when=System.currentTimeMillis();seq++;
        http(url.replace("/mcp?","/result?"),r.toString());
      }catch(Exception e){status="Error: "+e.getMessage();busy=false;try{Thread.sleep(5000);}catch(InterruptedException x){}}
    }
  }
  void chan(String id,String name,int imp){
    if(Build.VERSION.SDK_INT<26)return;
    try{Class<?> c=Class.forName("android.app.NotificationChannel");
      Object ch=c.getConstructor(String.class,CharSequence.class,int.class).newInstance(id,name,imp);
      NotificationManager.class.getMethod("createNotificationChannel",c).invoke(getSystemService(NOTIFICATION_SERVICE),ch);}catch(Exception e){}
  }
  void auth(JSONObject j){
    authWhen=System.currentTimeMillis();authId=j.optString("id");authClient=j.optString("client","An AI app");authCode=j.optString("code");
    chan("mcp_auth","MCP connection requests",4);
    Notification.Builder n=new Notification.Builder(this).setSmallIcon(getApplicationInfo().icon).setContentTitle("Connection code: "+authCode).setVisibility(Notification.VISIBILITY_PRIVATE)
      .setContentText("Type it on the page where "+authClient+" asked to connect. Deny if it was not you.").setAutoCancel(true).setPriority(Notification.PRIORITY_HIGH)
      .setContentIntent(PendingIntent.getActivity(this,0,getPackageManager().getLaunchIntentForPackage(getPackageName()),0x04000000))
      .addAction(0,"Deny",PendingIntent.getService(this,3,new Intent(this,McpService.class).setAction("deny").putExtra("id",authId),0x0c000000));
    if(Build.VERSION.SDK_INT>=26)try{Notification.Builder.class.getMethod("setChannelId",String.class).invoke(n,"mcp_auth");}catch(Exception e){}
    ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(2,n.build());
  }
  static void answer(final String id,final boolean ok){
    authId="";
    try{((NotificationManager)Ops.ctx.getSystemService(NOTIFICATION_SERVICE)).cancel(2);}catch(Exception e){}
    new Thread(){public void run(){try{
      String url=Ops.ctx.getSharedPreferences("p",0).getString("url","");
      http(url.replace("/mcp?","/result?"),new JSONObject().put("id",id).put("auth",true).put("approved",ok).toString());
    }catch(Exception e){}}}.start();
  }
  static String http(String u,String post)throws Exception{
    HttpURLConnection c=(HttpURLConnection)new URL(u).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(40000);
    if(post!=null){c.setDoOutput(true);c.setRequestMethod("POST");OutputStream o=c.getOutputStream();o.write(post.getBytes("UTF-8"));o.close();}
    if(c.getResponseCode()>=400)throw new IOException("HTTP "+c.getResponseCode());
    return new String(Ops.bytes(c.getInputStream()),"UTF-8");
  }
  public void onDestroy(){on=false;worker=null;status="Stopped";if(lock!=null&&lock.isHeld())lock.release();}
}
