from pathlib import Path
from tempfile import TemporaryDirectory
from subprocess import run
src=Path(__file__).resolve().parent/'java/hmgapi/app'
s=(src/'ProgressActivity.java').read_text()
assert 'root.addView(buttons,' in s and 'page.addView(buttons)' not in s and 'scroll.fullScroll(' not in s
logic=s[s.index('    private static int num'):s.index('    private void restart(')]
fixture="""package hmgapi.app;
import java.io.File;
import java.util.*;
class ProgressActivity {
  static class View {
    static int VISIBLE=0,GONE=8;
    interface OnClickListener {void onClick(View v);}
    void setVisibility(int x){} void setMax(int x){} void setProgress(int x){}
    void setText(String s){} void setTextColor(int c){} void status(int x){} void scrollTo(int x,int y){}
  }
  static class Intent { static int FLAG_ACTIVITY_CLEAR_TOP=1; Intent(Object a,Object b){} Intent addFlags(int f){return this;} }
  static class MainActivity {}
  static class UpdatesActivity {boolean isFinishing(){return false;} boolean isDestroyed(){return false;} void finish(){}}
  static class Rail {static int UPDATING, OK, APPLY, PROBLEM;}
  static class Ui {
    static int WARN,GREY,GREEN,TEXT,ERROR;
    static void button(B b,String l,boolean t,View.OnClickListener c){button(b,l,c);}
    static void button(B b,String l,View.OnClickListener c){b.put(l,c);}
  }
  static class B extends LinkedHashMap<String, View.OnClickListener>{void removeAllViews(){clear();}}
  B buttons=new B();
  View mark=new View(), title=mark,stepText=mark,stepLine=mark,bar=mark,result=mark,note=mark,scroll=mark;
  java.lang.ref.WeakReference<UpdatesActivity> previous;
  String shownEnd=""; long since,previousSince; int gone, reboots, launches;
  boolean list;
  void finish(){} void startActivity(Intent i){launches++;} void restart(View b){reboots++;}
  void steps(String[] n,int step,String state){list=n!=null;}
  void check(String expected){
    if(!String.join(",",buttons.keySet()).equals(expected))throw new AssertionError(buttons.keySet());
  }
  public static void main(String[] args){
    Map<String,String> m=new HashMap<>();
    m.put("op","update");m.put("source","app");m.put("step","6");m.put("steps","6");
    m.put("state","done");m.put("restart","owner");
    for(boolean cold:new boolean[]{true,false}){
      ProgressActivity p=new ProgressActivity();
      if(!cold){p.since=1;p.show(null);p.check("Leave this screen");m.put("state","running");p.show(m);p.check("Leave this screen");m.put("state","done");}
      p.show(m);p.show(m);p.check("Restart now,Back to HMG-API");
      if(p.list || p.reboots!=0)throw new AssertionError();
      p.buttons.get("Restart now").onClick(null);p.buttons.get("Back to HMG-API").onClick(null);
      if(p.reboots!=1 || p.launches!=1)throw new AssertionError();
      m.put("recovery","armed");p.show(m);p.check("Close");m.remove("recovery");
      m.put("restart","auto");p.show(m);p.check("");m.put("restart","owner");
      m.put("state","failed");p.show(m);p.check("Open HMG-API,Close");m.put("state","done");
      m.put("source","usbentry");p.show(m);p.check("Restart now,Later");m.put("source","app");
    }
    System.out.println("PASS cold/warm update, repeated polls, onClick dispatch, recovery, auto, failed and USB entry");
  }
"""
with TemporaryDirectory() as t:
 f=Path(t)/'ProgressActivity.java';f.write_text(fixture+logic+'}')
 run(['javac','-d',t,str(f),str(src/'Steps.java')],check=True)
 run(['java','-cp',t,'hmgapi.app.ProgressActivity'],check=True)
