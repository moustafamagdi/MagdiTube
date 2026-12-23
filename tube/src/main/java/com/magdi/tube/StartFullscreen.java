package com.magdi.tube;
import android.content.Context;
import org.json.JSONObject;

/** Once per observed car video. Never re-enter after a manual fullscreen choice. */
final class StartFullscreen {
 private String handled="";
 static boolean enabled(Context c){
  android.content.SharedPreferences p=c.getSharedPreferences("tube",0);
  return p.getBoolean("rememberScreen",false)&&p.contains("lastScreen")?p.getBoolean("lastScreen",false):p.getBoolean("startFullscreen",true);
 }
 static void remember(Context c,boolean value){
  android.content.SharedPreferences p=c.getSharedPreferences("tube",0);
  if(p.getBoolean("rememberScreen",false))p.edit().putBoolean("lastScreen",value).apply();
 }
 static void setEnabled(Context c,boolean enabled){c.getSharedPreferences("tube",0).edit().remove("lastScreen").putBoolean("startFullscreen",enabled).apply();}
 private String key(JSONObject state){if(state==null||state.optString("document").isEmpty()||state.optString("id").isEmpty())return "";return state.optString("token")+"/"+state.optString("document")+"/"+state.optString("id");}
 void manual(JSONObject state){String key=key(state);if(!key.isEmpty())handled=key;}
 boolean shouldStart(boolean enabled,boolean visible,JSONObject state){
  String key=key(state);if(key.isEmpty()||key.equals(handled)||!visible||!state.optBoolean("hasVideo")||state.optInt("ready")<3||!state.optBoolean("playing")||state.optBoolean("paused")||state.optBoolean("ended")||state.optBoolean("error"))return false;
  handled=key;return enabled&&!state.optBoolean("fullscreen");
 }
}
