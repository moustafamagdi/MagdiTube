package com.magdi.tube;

import android.app.Activity;
import android.view.ContextThemeWrapper;
import android.webkit.WebView;
import android.support.v4.media.session.PlaybackStateCompat;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk=32,shadows=MediaCardTest.CapturedSession.class)
public class MediaCardTest {
 // Robolectric does not round-trip platform session state through a controller.
 // Capture the actual state submitted to the platform; real AA binding is a device test.
 @org.robolectric.annotation.Implements(android.media.session.MediaSession.class)
 public static class CapturedSession extends org.robolectric.shadows.ShadowMediaSession {
  static android.media.session.PlaybackState published;
  static android.media.MediaMetadata metadata;
  static int stateWrites;
  static boolean active;
  @org.robolectric.annotation.Implementation protected void setActive(boolean value){active=value;}
  @org.robolectric.annotation.Implementation protected boolean isActive(){return active;}
  @org.robolectric.annotation.Implementation protected void setMetadata(android.media.MediaMetadata value){metadata=value;}
  @org.robolectric.annotation.Implementation protected void setPlaybackState(android.media.session.PlaybackState state){published=state;stateWrites++;}
 }
 private Activity activity;private TubeView car,phone;private MediaCardService service;
 @Before public void setup(){CapturedSession.active=false;activity=Robolectric.buildActivity(Activity.class).setup().get();car=new TubeView(new ContextThemeWrapper(activity,android.R.style.Theme_Material_NoActionBar));phone=new TubeView(activity);car.resume();CarController.ready(car);service=Robolectric.buildService(MediaCardService.class).create().get();}
 @After public void cleanup(){service.onDestroy();car.close();phone.close();activity.finish();}
 private org.robolectric.shadows.ShadowWebView web(TubeView view)throws Exception{java.lang.reflect.Field f=TubeView.class.getDeclaredField("web");f.setAccessible(true);return shadowOf((WebView)f.get(view));}
 private void observe(TubeView view,boolean playing,boolean muted,boolean ready,long time){observe(view,playing,muted,ready,time,null);}
 private void observe(TubeView view,boolean playing,boolean muted,boolean ready,long time,ThumbnailCache.Art art){
  try{if(view==car)CarController.report(car,CarController.epoch(),CarController.request(),new org.json.JSONObject().put("token","").put("document","fixture").put("id",art==null?"abcdefghijk":art.id).put("hasVideo",ready).put("ready",ready?4:0).put("paused",!playing).put("playing",playing).put("next",art!=null&&art.next).put("previous",art!=null&&art.previous));}catch(Exception e){throw new AssertionError(e);}
  MediaCardService.observe(view,playing,muted,ready,time,art);
 }
 private PlaybackStateCompat state(){return PlaybackStateCompat.fromPlaybackState(CapturedSession.published);}
 @Test public void carObservationBindsAutomaticallyAndPauseKeepsBinding(){observe(phone,true,false,true,1000);assertEquals(0,shadowOf(activity.getApplication()).getBoundServiceConnections().size());observe(car,true,false,true,1000);assertEquals(1,shadowOf(activity.getApplication()).getBoundServiceConnections().size());observe(car,false,false,true,1000);assertEquals(1,shadowOf(activity.getApplication()).getBoundServiceConnections().size());assertEquals(0,shadowOf(activity.getApplication()).getUnboundServiceConnections().size());car.pause();assertTrue(shadowOf(activity.getApplication()).getUnboundServiceConnections().size()>0);assertNull(MediaCardService.target());assertEquals(0,state().getActions());}
 @Test public void connectionAndObservationDoNotStartPauseOrRequestAudioFocus()throws Exception{
  String before=web(car).getLastEvaluatedJavascript();observe(car,true,false,true,32000);
  assertEquals(before,web(car).getLastEvaluatedJavascript());assertNotNull(service.getSessionToken());
  assertNull(shadowOf(service.getSystemService(android.media.AudioManager.class)).getLastAudioFocusRequest());
  assertEquals(PlaybackStateCompat.STATE_PLAYING,state().getState());
 }
 @Test public void pauseKeepsSameTargetAndPlayControlsExistingDocument()throws Exception{
  observe(car,true,false,true,32000);String url=web(car).getLastLoadedUrl();
  service.command(false);assertTrue(web(car).getLastEvaluatedJavascript().contains("c.command(\"pause\""));
  assertSame(car,MediaCardService.target());assertTrue(MediaCardService.retains(car));assertEquals(PlaybackStateCompat.STATE_PLAYING,state().getState());
  observe(car,false,false,true,32000);service.command(true);assertTrue(web(car).getLastEvaluatedJavascript().contains("c.command(\"play\""));assertEquals(url,web(car).getLastLoadedUrl());
  assertNull(shadowOf(service.getSystemService(android.media.AudioManager.class)).getLastAudioFocusRequest());
 }
 @Test public void mutedPhonePreviewDoesNotStealCarControls()throws Exception{
  observe(phone,true,true,true,1000);assertNull(MediaCardService.target());
  observe(phone,true,false,true,2000);assertNull(MediaCardService.target());
  observe(car,true,false,true,5000);assertSame(car,MediaCardService.target());
  observe(phone,true,true,true,3000);service.command(false);
  assertSame(car,MediaCardService.target());assertTrue(web(car).getLastEvaluatedJavascript().contains("c.command(\"pause\""));assertFalse(String.valueOf(web(phone).getLastEvaluatedJavascript()).contains("c.command(\"pause\""));
 }
 @Test public void noVideoOrDestroyedTargetDoesNotAdvertisePlayableState()throws Exception{
  String before=web(car).getLastEvaluatedJavascript();service.command(true);assertEquals(before,web(car).getLastEvaluatedJavascript());assertEquals(PlaybackStateCompat.STATE_NONE,state().getState());
  observe(car,true,false,true,5000);MediaCardService.forget(car);assertNull(MediaCardService.target());assertEquals(0,state().getActions());
 }
 @Test public void browserConnectionWithoutContentStaysInactive(){
  assertNotNull(service.getSessionToken());
  assertNotNull(service.onGetRoot(activity.getPackageName(),android.os.Process.myUid(),null));
  assertFalse(CapturedSession.active);
  assertEquals(PlaybackStateCompat.STATE_NONE,state().getState());assertNull(CapturedSession.metadata);
 }
 @Test public void playingAndPausedContentStayActiveUntilForgotten(){
  observe(car,true,false,true,5000);assertTrue(CapturedSession.active);
  observe(car,false,false,true,5000);assertTrue(CapturedSession.active);
  assertEquals(PlaybackStateCompat.STATE_PAUSED,state().getState());
  MediaCardService.forget(car);assertFalse(CapturedSession.active);
  assertNull(CapturedSession.metadata);assertEquals(0,state().getActions());
 }
 @Test public void coveredCarKeepsPlayingAndPausedTransportControls(){
  observe(car,true,false,true,5000);car.cover();
  assertTrue(CapturedSession.active);assertTrue(MediaCardService.retains(car));
  observe(car,true,false,true,6000);assertTrue(CapturedSession.active);
  assertEquals(PlaybackStateCompat.STATE_PLAYING,state().getState());
  observe(car,false,false,true,6000);assertTrue(CapturedSession.active);
  assertEquals(PlaybackStateCompat.STATE_PAUSED,state().getState());
 }
 @Test public void losingVideoDeactivatesAndNewContentReactivates(){
  observe(car,true,false,true,5000);assertTrue(CapturedSession.active);
  observe(car,false,false,false,0);assertFalse(CapturedSession.active);assertNull(CapturedSession.metadata);
  observe(car,true,false,true,6000);assertTrue(CapturedSession.active);
 }
 @Test public void browserRejectsUntrustedCaller(){assertNull(service.onGetRoot("attacker",123456,null));assertNull(service.onGetRoot("com.google.android.projection.gearhead",123456,null));assertNotNull(service.onGetRoot(activity.getPackageName(),android.os.Process.myUid(),null));}
 private static final String FIRST="abcdefghijk",SECOND="12345678901";
 private ThumbnailCache.Art art(String id)throws Exception{return ThumbnailCache.Art.parse(new org.json.JSONObject().put("id",id).put("url","https://i.ytimg.com/vi/"+id+"/hqdefault.jpg"));}
 private String icon(){return CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART_URI);}
 private FakeThumbnails fake()throws Exception{
  java.lang.reflect.Field field=MediaCardService.class.getDeclaredField("thumbnails");field.setAccessible(true);((ThumbnailCache)field.get(service)).close();FakeThumbnails fake=new FakeThumbnails(activity);field.set(service,fake);return fake;
 }
 static class FakeThumbnails extends ThumbnailCache {
  final java.util.List<Result> callbacks=new java.util.ArrayList<>();
  FakeThumbnails(android.content.Context c){super(c);}
  @Override void load(Art art,Result result){callbacks.add(result);}
 }
 @Test public void delayedPreviousThumbnailCannotOverwriteCurrentVideo()throws Exception{
  FakeThumbnails loader=fake();observe(car,true,false,true,1000,art(FIRST));
  observe(car,true,false,true,2000,art(SECOND));assertEquals(2,loader.callbacks.size());
  android.net.Uri first=android.net.Uri.parse("content://com.magdi.tube.reports/artwork/first.jpg"),second=android.net.Uri.parse("content://com.magdi.tube.reports/artwork/second.jpg");
  loader.callbacks.get(1).loaded(second);assertEquals(second.toString(),icon());
  loader.callbacks.get(0).loaded(first);assertEquals(second.toString(),icon());
  observe(phone,true,true,true,5000,art(FIRST));assertEquals(second.toString(),icon());assertEquals(2,loader.callbacks.size());
 }
 @Test public void thumbnailIsReusedAcrossSamplesAndPauseAndClearedOnNavigation()throws Exception{
  FakeThumbnails loader=fake();observe(car,true,false,true,1000,art(FIRST));
  android.net.Uri image=android.net.Uri.parse("content://com.magdi.tube.reports/artwork/first.jpg");loader.callbacks.get(0).loaded(image);
  observe(car,true,false,true,2000,art(FIRST));service.command(false);
  assertEquals(1,loader.callbacks.size());assertEquals(image.toString(),icon());assertEquals(PlaybackStateCompat.STATE_PLAYING,state().getState());
  MediaCardService.clearArtwork(car);assertTrue(icon().startsWith("android.resource://"));
 }
 @Test public void failedThumbnailUsesAppIconWithoutRepeatedDownloads()throws Exception{
  FakeThumbnails loader=fake();observe(car,true,false,true,1000,art(FIRST));loader.callbacks.get(0).loaded(null);
  for(int i=0;i<10;i++)observe(car,true,false,true,2000+i*2000,art(FIRST));
  assertTrue(icon().startsWith("android.resource://"));assertEquals(1,loader.callbacks.size());assertEquals(PlaybackStateCompat.STATE_PLAYING,state().getState());
 }
 private ThumbnailCache.Art details(String title,boolean next,boolean previous)throws Exception{return ThumbnailCache.Art.parse(new org.json.JSONObject().put("id",FIRST).put("url","https://i.ytimg.com/vi/"+FIRST+"/hqdefault.jpg").put("title",title).put("author","Channel").put("next",next).put("previous",previous));}
 @Test public void titleChangesPublishEvenWithSameThumbnailAndPausePreservesIt()throws Exception{
  FakeThumbnails loader=fake();observe(car,true,false,true,1000,details("Video title",false,false));
  assertEquals("Video title",CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE));
  assertEquals("Channel",CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST));
  observe(car,true,false,true,1000,details("Updated title",false,false));
  assertEquals("Updated title",CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_DISPLAY_TITLE));assertEquals(1,loader.callbacks.size());
  service.command(false);assertEquals("Updated title",CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE));
  MediaCardService.clearArtwork(car);assertNotEquals("Updated title",CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE));
 }
 @Test public void transportCapabilitiesUpdateImmediatelyAndOnlyControlSelectedCar()throws Exception{
  fake();observe(car,true,false,true,1000,details("Video",true,false));
  assertTrue((state().getActions()&PlaybackStateCompat.ACTION_SKIP_TO_NEXT)!=0);assertEquals(0,state().getActions()&PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS);
  String before=web(car).getLastEvaluatedJavascript();service.skip(false);assertEquals(before,web(car).getLastEvaluatedJavascript());
  service.skip(true);assertTrue(web(car).getLastEvaluatedJavascript().contains("c.command(\"next\""));
  observe(car,true,false,true,1000,details("Video",false,true));
  assertEquals(0,state().getActions()&PlaybackStateCompat.ACTION_SKIP_TO_NEXT);assertTrue((state().getActions()&PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)!=0);
  String phoneBefore=web(phone).getLastEvaluatedJavascript();observe(phone,true,true,true,1000,details("Phone",true,true));service.skip(false);
  assertEquals(phoneBefore,web(phone).getLastEvaluatedJavascript());assertTrue(web(car).getLastEvaluatedJavascript().contains("c.command(\"previous\""));assertEquals("Video",CapturedSession.metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE));
  MediaCardService.clearArtwork(car);assertEquals(0,state().getActions()&PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS);
 }
 @Test public void titleIsBoundedAndSkipDoesNotStartDuringCall()throws Exception{
  fake();ThumbnailCache.Art data=details(String.join("",java.util.Collections.nCopies(500,"x")),true,true);assertEquals(300,data.title.length());
  observe(car,true,false,true,1000,data);
  activity.getSystemService(android.media.AudioManager.class).setMode(android.media.AudioManager.MODE_IN_CALL);
  String before=web(car).getLastEvaluatedJavascript();service.skip(true);assertEquals(before,web(car).getLastEvaluatedJavascript());
 }
 @Test public void steadyPlaybackAvoidsRepeatedIpcButSeekAndPausePublishImmediately(){
  observe(car,true,false,true,1000);int before=CapturedSession.stateWrites;
  for(int i=1;i<=3;i++){shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));observe(car,true,false,true,1000+i*2000);}
  assertEquals(before,CapturedSession.stateWrites);
  observe(car,true,false,true,90000);assertEquals(before+1,CapturedSession.stateWrites);assertEquals(90000,state().getPosition());
  MediaCardService.paused(car);assertEquals(before+1,CapturedSession.stateWrites);observe(car,false,false,true,90000);assertEquals(before+2,CapturedSession.stateWrites);assertEquals(PlaybackStateCompat.STATE_PAUSED,state().getState());
 }
}
