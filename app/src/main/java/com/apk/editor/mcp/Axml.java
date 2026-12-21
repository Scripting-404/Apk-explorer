package com.apk.editor.mcp;
import java.nio.*;
/** Android binary XML to text. */
public class Axml {
  static String[] s;
  static String str(int i){return i>=0&&i<s.length?s[i]:"";}
  static String esc(String v){return v.replace("&","&amp;").replace("<","&lt;").replace("\"","&quot;");}
  public static String decode(byte[] d)throws Exception{
    ByteBuffer b=ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
    StringBuilder o=new StringBuilder(); int depth=0;
    for(int p=8;p+8<=d.length;){
      int type=b.getShort(p)&0xffff,size=b.getInt(p+4);
      if(size<8)break;
      if(type==1){
        int n=b.getInt(p+8),base=p+b.getInt(p+20); boolean u8=(b.getInt(p+16)&256)!=0; s=new String[n];
        for(int i=0;i<n;i++){
          int q=base+b.getInt(p+28+i*4),len;
          if(u8){ if((d[q++]&128)!=0)q++; len=d[q++]&255; if((len&128)!=0)len=(len&127)<<8|d[q++]&255; s[i]=new String(d,q,len,"UTF-8"); }
          else{ len=b.getShort(q)&0xffff;q+=2; if((len&0x8000)!=0){len=(len&0x7fff)<<16|b.getShort(q)&0xffff;q+=2;} s[i]=new String(d,q,len*2,"UTF-16LE"); }
        }
      }else if(type==0x102){
        pad(o,depth++).append('<').append(str(b.getInt(p+20)));
        int a=p+16+(b.getShort(p+24)&0xffff),n=b.getShort(p+28)&0xffff;
        for(int i=0;i<n;i++,a+=20){
          int raw=b.getInt(a+8),t=d[a+15]&255,v=b.getInt(a+16);
          String val=raw>=0?str(raw):t==3?str(v):t==18?String.valueOf(v!=0):t==16?String.valueOf(v):t==1?"@0x"+Integer.toHexString(v):"0x"+Integer.toHexString(v);
          String name=str(b.getInt(a+4)); if(name.isEmpty())name="attr"+i;
          o.append('\n'); pad(o,depth+1).append(b.getInt(a)>=0?"android:":"").append(name).append("=\"").append(esc(val)).append('"');
        }
        o.append(">\n");
      }else if(type==0x103){pad(o,--depth).append("</").append(str(b.getInt(p+20))).append(">\n");}
      p+=size;
    }
    return o.toString();
  }
  static StringBuilder pad(StringBuilder o,int n){for(int i=0;i<n;i++)o.append("  ");return o;}
}
