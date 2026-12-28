package cn.zimu.local;

import android.app.Activity;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class PlayerActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private VideoView video;
    private TextView subtitle;
    private Captions captions;
    private int position;
    private boolean prepared,resumed,play=true;
    private void matchLanguage(MediaPlayer mp){
        String lang=Packs.prefs(this).getString("last_media_lang","");
        if(lang.isEmpty())return;
        try {
            MediaPlayer.TrackInfo[] tracks=mp.getTrackInfo();
            int selected=-1;
            for(int i=0;i<tracks.length;i++){
                MediaPlayer.TrackInfo track=tracks[i];
                if(track.getTrackType()!=MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)continue;
                String code=track.getLanguage();
                if(code==null)continue;
                code=code.toLowerCase(java.util.Locale.ROOT).split("[-_]",2)[0];
                if(!code.equals(lang)&&!code.equals("ja".equals(lang)?"jpn":"eng"))continue;
                if(selected<0)selected=i;
                MediaFormat format=track.getFormat();
                if(format!=null&&format.getInteger(MediaFormat.KEY_IS_DEFAULT,0)==1){
                    selected=i;break;
                }
            }
            if(selected>=0&&selected!=mp.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO))
                mp.selectTrack(selected);
        }catch(RuntimeException ignored){ /* Some vendor players only support the default track. */ }
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(prepared){
                String s=captions.at(video.getCurrentPosition());
                if(!s.contentEquals(subtitle.getText())){
                    subtitle.setText(s);
                    subtitle.setVisibility(s.isEmpty()?View.INVISIBLE:View.VISIBLE);
                }
            }
            ui.postDelayed(this,85);
        }
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(0);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);
        if(Build.VERSION.SDK_INT>=35)frame.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(in.left,in.top,in.right,in.bottom);return i;});
        setContentView(frame);
        video=new VideoView(this);
        frame.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        MediaController control=new MediaController(this);control.setAnchorView(video);video.setMediaController(control);
        TextView back=new TextView(this);back.setText("‹  返回");back.setTextColor(Color.WHITE);
        back.setTextSize(16);back.setBackgroundColor(0xA122211B);back.setPadding(dp(14),dp(11),dp(14),dp(11));
        back.setOnClickListener(v->finish());
        frame.addView(back,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START));
        LinearLayout captionsBox=new LinearLayout(this);captionsBox.setGravity(Gravity.CENTER);
        captionsBox.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        params.setMargins(dp(15),0,dp(15),dp(46));frame.addView(captionsBox,params);
        subtitle=new TextView(this);subtitle.setTextSize(19);subtitle.setTextColor(Color.WHITE);
        subtitle.setBackgroundColor(0xD122211B);subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(dp(8),dp(4),dp(8),dp(4));subtitle.setVisibility(View.INVISIBLE);
        captionsBox.addView(subtitle,-2,-2);
        // Keep captions near the picture on tall screens, and on the picture in landscape.
        Runnable align=()->{
            int empty=frame.getHeight()-frame.getPaddingBottom()-video.getBottom();
            int gap=Math.max(dp(35),empty-captionsBox.getHeight()-dp(12));
            if(params.bottomMargin!=gap){params.bottomMargin=gap;captionsBox.setLayoutParams(params);}
        };
        video.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->frame.post(align));
        captionsBox.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(b-t!=ob-ot)frame.post(align);
        });
        captions=new Captions(LocalJob.result(this));
        video.setOnPreparedListener(mp->{
            prepared=true;
            matchLanguage(mp);
            if(position>0)video.seekTo(position);
            if(resumed&&play)video.start();
        });
        video.setOnErrorListener((mp,a,b)->{Toast.makeText(this,"无法播放原文件，请导出 SRT 并用其他播放器打开。",Toast.LENGTH_LONG).show();finish();return true;});
        video.setOnCompletionListener(mp->{subtitle.setText("");subtitle.setVisibility(View.INVISIBLE);play=false;control.show(0);});
        video.setVideoURI(Uri.parse(Packs.prefs(this).getString("last_media","")));
    }
    @Override protected void onResume(){super.onResume();resumed=true;tick.run();if(prepared&&play)video.start();}
    @Override protected void onPause(){
        resumed=false;
        ui.removeCallbacks(tick);
        if(prepared){position=video.getCurrentPosition();play=video.isPlaying();}
        video.pause();
        super.onPause();
    }
    @Override protected void onDestroy(){video.stopPlayback();super.onDestroy();}
}
