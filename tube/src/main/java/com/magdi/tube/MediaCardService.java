package com.magdi.tube;

import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.support.v4.media.MediaBrowserServiceCompat;
import java.lang.ref.WeakReference;
import java.util.*;

/** A control-only session: WebView remains the only player and audio-focus owner. */
public final class MediaCardService extends MediaBrowserServiceCompat {
 private static final String ROOT="magdi",CURRENT="current";
 private static final Map<TubeView,State> observations=new WeakHashMap<>();
 private static WeakReference<TubeView> selected=new WeakReference<>(null);
 private static WeakReference<MediaCardService> running=new WeakReference<>(null);
 private static final MediaCardBinding binding=new MediaCardBinding();
 private MediaSessionCompat session;
 private int diagnosticPlayback=Integer.MIN_VALUE;
 private boolean available,metadataPublished;
 private ThumbnailCache thumbnails;
 private String requestedArtwork="",publishedArtwork="";
 private android.net.Uri artwork;
 private long artworkGeneration;
 private long statePublishedAt,lastPosition;
 private int lastPlaybackState=-1;
 private long lastActions=-1;
 private String publishedTitle="",publishedAuthor="";
 private WeakReference<TubeView> lastStateTarget=new WeakReference<>(null);
 static final class State {
  final boolean playing,muted,ready;final long position;
  final long epoch=CarController.epoch(),request=CarController.request(),owner=CarController.owner();
  boolean valid(TubeView view){return CarController.accepts(view,epoch,request)&&CarController.owner()==owner&&CarController.fresh();}
  final ThumbnailCache.Art art;
  State(boolean playing,boolean muted,boolean ready,long position,ThumbnailCache.Art art){this.playing=playing;this.muted=muted;this.ready=ready;this.position=position;this.art=art;}
 }
 static void observe(TubeView view,boolean playing,boolean muted,boolean ready,long position){
  observe(view,playing,muted,ready,position,null);
 }
 static void observe(TubeView view,boolean playing,boolean muted,boolean ready,long position,ThumbnailCache.Art art){
  if(!view.carAvailable()||!CarController.fresh())return;
  State old=observations.put(view,new State(playing,muted,ready,position,art));TubeView current=selected.get();
  // Muted feed previews must not take the car video's controls. Keep a paused target.
  if(ready&&!muted&&(current==null||(!current.isCarView()&&view.isCarView()))){selected=new WeakReference<>(view);Diagnostics.event("Media card target selected: "+(view.isCarView()?"car":"phone"));}
  if(selected.get()==view&&running.get()!=null&&(old==null||old.playing!=playing||old.ready!=ready))Diagnostics.event("Media card state reported: playing="+playing+"; ready="+ready+"; muted="+muted);
  if(selected.get()==view){binding.ensure(view.getContext());refresh();}
 }
 static void paused(TubeView view){/* Commands do not constitute observed playback state. */}
 static void clearArtwork(TubeView view){State s=observations.get(view);if(s!=null)observe(view,s.playing,s.muted,s.ready,s.position,null);}
 static TubeView target(){return selected.get();}
 static boolean wantsArtwork(TubeView view){return running.get()!=null&&(selected.get()==null||selected.get()==view||view.isCarView());}
 static boolean retains(TubeView view){return running.get()!=null&&selected.get()==view;}
 static void forget(TubeView view){observations.remove(view);boolean chosen=selected.get()==view;if(chosen)selected=new WeakReference<>(null);refresh();if(chosen)binding.release();}
 private static void refresh(){MediaCardService service=running.get();if(service!=null)service.publish();}
 // This session only controls an already selected video; it has no searchable catalog.
 @android.annotation.SuppressLint("MissingOnPlayFromSearch")
 @Override public void onCreate(){super.onCreate();thumbnails=new ThumbnailCache(this);running=new WeakReference<>(this);session=new MediaSessionCompat(this,"MagdiTubeAudio");
  session.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS|MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
  session.setCallback(new MediaSessionCompat.Callback(){
   public void onPlay(){command(true);}
   public void onPause(){command(false);}
   public void onStop(){CarController.stop(CarController.epoch());}
   public void onFastForward(){step("forward");}
   public void onRewind(){step("rewind");}
   private void step(String action){
    if(CarController.can(action))CarController.command(action,0,CarController.epoch(),CarController.request(),CarController.owner());
   }
   public void onSkipToNext(){skip(true);}
   public void onSkipToPrevious(){skip(false);}
   public void onPlayFromMediaId(String id,Bundle extras){if(CURRENT.equals(id))command(true);}
  });
  setSessionToken(session.getSessionToken());publish();Diagnostics.event("Media card service connected; no additional audio focus requested");
 }
 private boolean ar(){return getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ar");}
 @Override public BrowserRoot onGetRoot(String pkg,int uid,Bundle hints){
  boolean trusted=uid==android.os.Process.myUid();
  if(!trusted&&"com.google.android.projection.gearhead".equals(pkg))try{trusted=getPackageManager().getApplicationInfo(pkg,0).uid==uid;}catch(Exception ignored){}
  if(!trusted)return null;
  Diagnostics.event("Media card browser accepted");return new BrowserRoot(ROOT,null);
 }
 @Override public void onLoadChildren(String parent,Result<List<MediaBrowserCompat.MediaItem>> result){
  if(!ROOT.equals(parent)||!available){result.sendResult(Collections.emptyList());return;}
  MediaDescriptionCompat description=new MediaDescriptionCompat.Builder().setMediaId(CURRENT).setTitle(publishedTitle).setIconUri(artworkUri()).setSubtitle(publishedAuthor).build();
  result.sendResult(Collections.singletonList(new MediaBrowserCompat.MediaItem(description,available?MediaBrowserCompat.MediaItem.FLAG_PLAYABLE:0)));
 }
 private void publish(){
  if(session==null)return;State state=observations.get(selected.get());boolean now=state!=null&&state.valid(selected.get())&&state.ready;
  updateArtwork(now?state.art:null);
  ThumbnailCache.Art details=now?state.art:null;
  String title=details!=null&&!details.title.isEmpty()?details.title:(ar()?"صوت الفيديو الحالي":"Current video audio");
  String author=details!=null&&!details.author.isEmpty()?details.author:now?"MM Tube":(ar()?"اختر فيديو في MM Tube أولًا":"Choose a video in MM Tube first");
  String icon=artworkUri().toString();boolean changed=!metadataPublished||now!=available||!icon.equals(publishedArtwork)||!title.equals(publishedTitle)||!author.equals(publishedAuthor);
  if(changed){metadataPublished=true;publishedArtwork=icon;publishedTitle=title;publishedAuthor=author;session.setMetadata(now?new MediaMetadataCompat.Builder().putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID,CURRENT).putString(MediaMetadataCompat.METADATA_KEY_TITLE,title).putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE,title).putString(MediaMetadataCompat.METADATA_KEY_ARTIST,author).putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE,author).putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI,icon).putString(MediaMetadataCompat.METADATA_KEY_ART_URI,icon).putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI,icon).build():null);}
  long actions=0;if(now){if(CarController.can("play"))actions|=PlaybackStateCompat.ACTION_PLAY|PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID;if(CarController.can("pause"))actions|=PlaybackStateCompat.ACTION_PAUSE;if(actions!=0)actions|=PlaybackStateCompat.ACTION_PLAY_PAUSE;actions|=PlaybackStateCompat.ACTION_STOP;}
  if(now&&CarController.can("forward"))actions|=PlaybackStateCompat.ACTION_FAST_FORWARD|PlaybackStateCompat.ACTION_REWIND;
  if(details!=null){if(details.next&&CarController.can("next"))actions|=PlaybackStateCompat.ACTION_SKIP_TO_NEXT;if(details.previous&&CarController.can("previous"))actions|=PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS;}
  long elapsed=android.os.SystemClock.elapsedRealtime();String phase=CarController.state().optString("phase");int playback=!now?PlaybackStateCompat.STATE_NONE:"buffering".equals(phase)?PlaybackStateCompat.STATE_BUFFERING:"ended".equals(phase)?PlaybackStateCompat.STATE_STOPPED:state.playing?PlaybackStateCompat.STATE_PLAYING:PlaybackStateCompat.STATE_PAUSED;
  long position=now?state.position:0,expected=lastPosition+(lastPlaybackState==PlaybackStateCompat.STATE_PLAYING?elapsed-statePublishedAt:0);
  // Android extrapolates progress between updates. Publish transitions/seeks immediately.
  if(actions!=lastActions||playback!=lastPlaybackState||lastStateTarget.get()!=selected.get()||Math.abs(position-expected)>2500||elapsed-statePublishedAt>=10000){
   if(diagnosticPlayback!=playback){diagnosticPlayback=playback;String diagnosticState=playback==PlaybackStateCompat.STATE_PLAYING?"playing":playback==PlaybackStateCompat.STATE_PAUSED?"paused":playback==PlaybackStateCompat.STATE_BUFFERING?"buffering":playback==PlaybackStateCompat.STATE_STOPPED?"stopped":playback==PlaybackStateCompat.STATE_ERROR?"error":"none";Diagnostics.event("Media card observation="+diagnosticState);}
   session.setPlaybackState(new PlaybackStateCompat.Builder().setActions(actions).setState(playback,position,now&&state.playing?1f:0f).build());
   lastActions=actions;lastPlaybackState=playback;lastPosition=position;statePublishedAt=elapsed;lastStateTarget=new WeakReference<>(selected.get());
  }
  // Browser connections alone must not claim media controls; paused content still can.
  if(session.isActive()!=now){session.setActive(now);Diagnostics.event("Media card observation="+(now?"session-active":"session-inactive"));}
  available=now;if(changed)notifyChildrenChanged(ROOT);
 }
 private android.net.Uri artworkUri(){return artwork!=null?artwork:android.net.Uri.parse("android.resource://"+getPackageName()+"/drawable/ic_tube");}
 private void updateArtwork(ThumbnailCache.Art art){
  String url=art==null?"":art.url;if(url.equals(requestedArtwork))return;
  requestedArtwork=url;artwork=null;long generation=++artworkGeneration;
  if(art==null)return;
  Diagnostics.event("Media card thumbnail requested: YouTube artwork; no frame capture");
  thumbnails.load(art,uri->{
   if(session==null||generation!=artworkGeneration)return;
   if(uri!=null)try{grantUriPermission("com.google.android.projection.gearhead",uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(RuntimeException e){uri=null;}
   artwork=uri;Diagnostics.event(uri==null?"Media card thumbnail unavailable; app icon fallback":"Media card YouTube thumbnail ready");publish();
  });
 }
 void command(boolean play){
  TubeView view=selected.get();State state=observations.get(view);
  if(view==null||state==null||!state.valid(view)||!state.ready){Diagnostics.event("Media card command ignored: no current video");publish();return;}
  Diagnostics.event("Media card command: "+(play?"PLAY":"PAUSE")+" target="+(view.isCarView()?"car":"phone"));
  if(play&&getSystemService(android.media.AudioManager.class).getMode()!=android.media.AudioManager.MODE_NORMAL)return;
  CarController.command(play?"play":"pause",0,state.epoch,state.request,state.owner);
 }
 void skip(boolean next){
  TubeView view=selected.get();State state=observations.get(view);ThumbnailCache.Art details=state==null?null:state.art;
  if(view==null||state==null||!state.valid(view)||!state.ready||details==null||!(next?details.next:details.previous)){Diagnostics.event("Media card skip unavailable");return;}
  if(getSystemService(android.media.AudioManager.class).getMode()!=android.media.AudioManager.MODE_NORMAL)return;
  CarController.command(next?"next":"previous",0,state.epoch,state.request,state.owner);
 }
 @Override public void onDestroy(){if(running.get()==this)running=new WeakReference<>(null);artworkGeneration++;if(thumbnails!=null)thumbnails.close();if(session!=null){session.setActive(false);Diagnostics.event("Media card observation=session-inactive");session.release();session=null;}Diagnostics.event("Media card service disconnected");super.onDestroy();}
}
