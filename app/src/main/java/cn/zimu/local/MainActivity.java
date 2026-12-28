package cn.zimu.local;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static cn.zimu.local.Skin.*;

public final class MainActivity extends Activity {
    private static final int MATCH=-1, WRAP=-2;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private SharedPreferences pref;
    private LinearLayout body,live,local,results,footer,qualityGroup;
    private TextView badge,status,hint,preview,packAction,description,qualityTip;
    private Skin.Lens tabs,langs,qualityLens;
    private Skin.Action action;
    private Skin.Source choices;
    private ProgressBar bar;
    private final String[] modes={"audio","screen","mic"};
    private static final String[] SOURCES={"听取其他应用播放的声音","识别画面中的日文或英文","听取对话或外放声音"};
    private static final String[] LIVE_TIPS={"先出字幕，边听边修正","稍等片刻，减少字幕改动","混元 1.8B · 结合前后文"};
    private static final String[] FILE_TIPS={"优先加快字幕生成","兼顾速度与断句","混元 1.8B · 对白连贯翻译"};
    private boolean files,shortPage,narrow;
    private String lang,exportText;
    private int choice,quality;
    private long guard;
    private int lastProgress=-1,lastSlot=-2;
    private String lastLocal="";
    private int dp(float n){return dip(this,n);}
    private TextView label(String s,int size,int color,boolean bold){return text(this,s,size,color,bold);}
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private <T extends View>T put(LinearLayout l,T v,int w,int h,int top,int left,float weight){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w>0?dp(w):w,h>0?dp(h):h,weight);
        p.topMargin=dp(top);p.leftMargin=dp(left);l.addView(v,p);return v;
    }
    private <T extends View>T add(LinearLayout p,T v,int top){return put(p,v,MATCH,WRAP,top,0,0);}
    private void pad(View v,int h,int y){v.setPadding(dp(h),dp(y),dp(h),dp(y));}
    private TextView button(String s,int size,Runnable click){
        TextView v=label(s,size,INK,true);v.setGravity(Gravity.CENTER);
        pad(v,6,8);v.setMinHeight(dp(47));v.setOnClickListener(x->click.run());
        accessible(v,false);animatePress(v);return v;
    }
    private LinearLayout card(int gap){
        LinearLayout c=add(body,box(false),gap);
        c.setBackground(shape(this,0xF9FFFEFB,29,0xFFFFFFFF));
        c.setElevation(dp(3));c.setOutlineSpotShadowColor(0x66523A09);c.setOutlineAmbientShadowColor(0x4068430A);
        pad(c,narrow?13:20,shortPage?13:18);return c;
    }
    private int space(int full){return shortPage?Math.round(full*.63f):full;}
    private void chooseLanguage(String s){
        if(locked())return;
        lang=s;pref.edit().putString("lang",s).apply();render();
    }
    private boolean locked(){
        if(!running())return false;
        toast(files?"请先停止生成字幕。":"请先停止当前翻译。");return true;
    }
    private void tab(boolean file){
        if(file==files||locked())return;
        files=file;pref.edit().putBoolean("local",files).apply();render();
        View entering=files?local:live;entering.setAlpha(.05f);entering.setTranslationX((files?1:-1)*dp(11));
        entering.animate().translationX(0).alpha(1).setDuration(250).setInterpolator(EASE).start();
    }
    private void source(int i){
        if(choice==i||locked())return;
        choice=i;pref.edit().putInt("mode",i).apply();render();
        description.setAlpha(0);description.animate().alpha(1).setDuration(235).start();
    }
    private void quality(int i){
        if(quality==i||locked())return;
        quality=i;pref.edit().putInt("quality",i).apply();render();
        qualityTip.setAlpha(.1f);qualityTip.animate().alpha(1).setDuration(220).start();
    }
    private TextView section(LinearLayout parent,String title){
        LinearLayout row=add(parent,box(true),0);
        put(row,label(title,16,INK,true),WRAP,WRAP,0,0,0);
        TextView note=put(row,label("",12,SUB,false),0,WRAP,0,8,1);
        note.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        return note;
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        pref=Packs.prefs(this);choice=Math.max(0,Math.min(2,pref.getInt("mode",0)));
        quality=pref.getInt("quality",1);
        if(quality<0||quality>2)quality=1;
        lang="en".equals(pref.getString("lang","ja"))?"en":"ja";
        files=LocalJob.running||(!LiveService.running&&pref.getBoolean("local",false));
        Packs.start(this,false);
        Configuration config=getResources().getConfiguration();
        narrow=config.screenWidthDp<365;
        shortPage=config.screenHeightDp<775||config.orientation==Configuration.ORIENTATION_LANDSCAPE;
        int width=Math.min(config.screenWidthDp,510);
        int edge=narrow?13:19;
        GradientDrawable backdrop=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFFFE69A,0xFFFFF6DB,0xFFFAF6EC,0xFFF9F4E8});
        ScrollView scroll=new ScrollView(this);
        scroll.setBackground(backdrop);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        if(Build.VERSION.SDK_INT>=35)scroll.setOnApplyWindowInsetsListener((v,i)->{
            Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);return i;});
        body=box(false);body.setPadding(dp(edge),dp(3),dp(edge),dp(12));
        FrameLayout center=new FrameLayout(this);
        center.addView(body,new FrameLayout.LayoutParams(config.screenWidthDp>510?dp(510):MATCH,WRAP,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        scroll.addView(center,new ScrollView.LayoutParams(MATCH,WRAP));setContentView(scroll);

        FrameLayout hero=new FrameLayout(this);
        int heroHeight=shortPage?Math.min(102,(int)(width*.34f)):Math.min((int)(width*.40f),164);
        put(body,hero,MATCH,heroHeight,0,0,0);
        hero.addView(new Skin.Banner(this),new FrameLayout.LayoutParams(MATCH,MATCH));
        LinearLayout brand=box(false);
        FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(dp((int)((width-2*edge)*.485f)),WRAP,Gravity.START|Gravity.CENTER_VERTICAL);
        bp.leftMargin=dp(6);bp.topMargin=dp(6);hero.addView(brand,bp);
        TextView title=add(brand,label("奶娃听译",34,INK,true),0);
        title.getPaint().setFakeBoldText(true);title.setLetterSpacing(-.03f);fit(title,22,shortPage?30:36);
        badge=put(brand,label("",13,GREEN,true),WRAP,WRAP,12,0,0);
        pad(badge,10,6);badge.setGravity(Gravity.CENTER);badge.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.local_badge,0,0,0);
        badge.setCompoundDrawablePadding(dp(5));badge.setBackground(shape(this,0xCFFFFDF4,18,0xA0FFFFFF));
        badge.setOnClickListener(v->packDialog());accessible(badge,false);

        tabs=add(body,new Skin.Lens(this,true,"实时字幕","本地视频",i->tab(i==1)),-2);
        LinearLayout panel=card(space(12));
        add(panel,label("原声语言",16,INK,true),0);
        LinearLayout route=add(panel,box(true),space(10));
        langs=put(route,new Skin.Lens(this,false,"日语","英语",i->chooseLanguage(i==0?"ja":"en")),0,WRAP,0,0,1.7f);
        TextView arrow=put(route,label("→",22,0xFF9B8661,false),0,WRAP,0,0,.38f);arrow.setGravity(Gravity.CENTER);
        TextView target=put(route,label("简体中文",16,INK,true),0,WRAP,0,0,.92f);target.setGravity(Gravity.CENTER);
        fit(target,12,16);
        View sep=put(panel,new View(this),MATCH,1,space(13),0,0);sep.setBackgroundColor(0xFFEFE9DC);
        live=add(panel,box(false),space(13));
        description=section(live,"翻译来源");
        choices=add(live,new Skin.Source(this,this::source,shortPage),space(10));
        local=add(panel,box(false),space(14));
        TextView subtitle=add(local,label("生成中文字幕",17,INK,true),0);
        TextView details=add(local,label("从视频或录音里提取对话，按时间生成字幕。可以在这里回看，也可以保存为 SRT。",14,SUB,false),9);
        details.setLineSpacing(dp(4),1);
        qualityGroup=add(panel,box(false),space(17));
        qualityTip=section(qualityGroup,"翻译档位");
        qualityTip.setTextColor(GREEN);
        qualityTip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        qualityLens=add(qualityGroup,new Skin.Lens(this,false,
                new String[]{"速度优先","均衡","精度优先"},this::quality),space(10));
        bar=add(panel,new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),12);bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF90AC45));
        status=add(panel,label("",14,GREEN,true),12);status.setGravity(Gravity.CENTER);
        action=add(panel,new Skin.Action(this),space(16));action.setOnClickListener(v->perform());
        hint=add(panel,label("",12,SUB,false),space(8));hint.setGravity(Gravity.CENTER);
        results=card(14);
        add(results,label("最近的中文字幕",16,INK,true),0);
        preview=add(results,label("",15,INK,false),12);preview.setLineSpacing(dp(4),1);
        LinearLayout controls=add(results,box(true),14);
        put(controls,button("带字幕播放",14,this::play),0,WRAP,0,0,1).setBackground(shape(this,0xFFFFE599,17,0));
        put(controls,button("导出 SRT",14,this::export),0,WRAP,0,8,1).setBackground(shape(this,0xFFF4EFDE,17,0));
        footer=add(body,box(true),space(12));footer.setGravity(Gravity.CENTER);
        packAction=put(footer,button("离线模型",13,this::packDialog),WRAP,WRAP,0,0,0);
        packAction.setTextColor(SUB);pad(packAction,17,8);
        put(footer,new View(this),1,13,0,0,0).setBackgroundColor(0xFFD7CEB7);
        TextView help=put(footer,button("使用帮助",13,this::help),WRAP,WRAP,0,0,0);
        help.setTextColor(SUB);pad(help,17,8);
        render();
    }
    private boolean running(){return LocalJob.running||LiveService.running;}
    private void render(){
        tabs.setIndex(files?1:0);langs.setIndex(lang.equals("ja")?0:1);
        live.setVisibility(files?View.GONE:View.VISIBLE);local.setVisibility(files?View.VISIBLE:View.GONE);
        choices.setIndex(choice);description.setText(SOURCES[choice]);
        boolean run=running(),busy=Packs.busy,ok=Packs.ready;
        qualityGroup.setVisibility(files||choice!=1?View.VISIBLE:View.GONE);
        qualityLens.setIndex(quality);
        qualityLens.setLocked(run);
        setIfNew(qualityTip,run?"停止后可切换档位":ok&&quality==2&&!Packs.precisionReady?"空间不足，暂用基础模型":(files?FILE_TIPS:LIVE_TIPS)[quality]);
        badge.setText(run?"翻译中":busy?"本机准备中":ok?Packs.status:"点此检查");
        if(!ok&&!run)badge.setCompoundDrawables(null,null,null,null);
        else badge.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.local_badge,0,0,0);
        action.setText(run?(files?"停止生成":"停止翻译"):busy?"正在准备离线模型":!ok?"重新检查模型":files?"选择视频或音频":"开启悬浮字幕");
        action.style(run,!busy);
        hint.setText(!ok?"模型已内置，无需网络":quality==2&&(files||choice!=1)&&!Packs.precisionReady?"请留出 1.5 GB 后点「离线模型」重新检查":files?"换文件前，请先导出需要保留的字幕":choice==1?"仅识别共享画面，拖动悬浮窗能避开原文":quality==2?"大模型出字较慢，长视频建议先在本地生成字幕":choice==2?"仅使用麦克风，关闭悬浮窗即停止":"播放器不允许内录时，可以改用麦克风");
        update();
    }
    private static void setIfNew(TextView target,String text){
        if(!text.contentEquals(target.getText()))target.setText(text);
    }
    private void update(){
        String msg=files?LocalJob.lastStatus:LiveService.lastStatus;
        if(Packs.busy||!Packs.ready)msg=Packs.status+(Packs.busy?"  "+Packs.percent+"%":"");
        if("已停止翻译".equals(msg))msg="";
        setIfNew(status,msg);status.setVisibility(msg.isEmpty()?View.GONE:View.VISIBLE);
        bar.setVisibility(LocalJob.running||Packs.busy?View.VISIBLE:View.GONE);
        bar.setProgress(Packs.busy?Packs.percent:LocalJob.progress);
        int currentSlot=pref.getInt("srt_slot",-1);
        if(files&&!LocalJob.running&&(lastSlot!=currentSlot||lastProgress!=LocalJob.progress||!lastLocal.equals(LocalJob.lastStatus))){
            lastSlot=currentSlot;lastProgress=LocalJob.progress;lastLocal=LocalJob.lastStatus;
            preview.setText(Captions.recent(LocalJob.result(this)));
        }
        results.setVisibility(files&&preview.length()>0&&!LocalJob.running?View.VISIBLE:View.GONE);
    }
    private String signature="";
    private final Runnable tick=new Runnable(){public void run(){
        String next=""+running()+Packs.busy+Packs.ready;
        if(!next.equals(signature)){signature=next;render();}else update();
        ui.postDelayed(this,Packs.busy?140:(running()||SystemClock.elapsedRealtime()<guard+1800)?300:950);
    }};
    @Override protected void onResume(){super.onResume();tick.run();}
    @Override protected void onPause(){ui.removeCallbacks(tick);super.onPause();}
    private void perform(){
        if(SystemClock.elapsedRealtime()<guard) return;
        guard=SystemClock.elapsedRealtime()+600;
        if(LocalJob.running){startService(new Intent(this,LocalJob.class).setAction(LocalJob.CANCEL));return;}
        if(LiveService.running){startService(new Intent(this,LiveService.class).setAction(LiveService.ACTION_STOP));return;}
        if(Packs.busy)return;
        if(!Packs.ready){Packs.start(this,true);render();return;}
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
            &&!pref.getBoolean("asked",false)){
            pref.edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},21);return;
        }
        if(files){
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","audio/*"}).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try{startActivityForResult(pick,10);}
            catch(RuntimeException ex){toast("系统文件选择器不可用，请启用系统的文件管理应用。");}
            return;
        }
        beginLive();
    }
    private void beginLive(){
        if(!Settings.canDrawOverlays(this)){
            new AlertDialog.Builder(this).setTitle("允许显示悬浮字幕")
                .setMessage("在系统设置中找到「奶娃听译」，允许显示在其他应用上层，然后返回。字幕可以拖动，点 × 就会停止。")
                .setPositiveButton("前往设置",(d,w)->{
                    try{startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())),12);}
                    catch(Exception e){toast("请在设置中开启奶娃听译的悬浮窗权限。");}
                }).setNegativeButton("取消",null).show();
            return;
        }
        if(choice!=1&&checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},20);return;
        }
        if(choice==2){launchLive(0,null);return;}
        try{startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),11);}
        catch(RuntimeException e){toast("系统未开放屏幕共享，请改用本地视频。");}
    }
    private void launchLive(int code,Intent data){
        if(running()||Packs.busy)return;
        guard=SystemClock.elapsedRealtime()+900;
        try{
            startForegroundService(new Intent(this,LiveService.class).putExtra("lang",lang).putExtra("mode",modes[choice])
                    .putExtra("quality",quality).putExtra("data",data).putExtra("code",code));
        }catch(RuntimeException e){toast("无法启动，请确认系统授权后重试。");}
    }
    @Override public void onRequestPermissionsResult(int id,String[] names,int[] results){
        super.onRequestPermissionsResult(id,names,results);
        if(id==20){
            if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED) beginLive();
            else toast("安卓要求授权录音才能获取声音，也可选择屏幕文字。");
        }
        if(id==21){guard=0;perform();}
    }
    @Override protected void onActivityResult(int id,int code,Intent data){
        super.onActivityResult(id,code,data);
        if(id==12){if(Settings.canDrawOverlays(this))beginLive();else toast("未开启悬浮窗。");return;}
        if(code!=RESULT_OK||data==null)return;
        if(id==11){launchLive(code,data);return;}
        Uri uri=data.getData();if(uri==null)return;
        if(id==10&&!running()){
            guard=SystemClock.elapsedRealtime()+900;
            try {getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException ignored){}
            lastProgress=-1;
            try{
                startForegroundService(new Intent(this,LocalJob.class).putExtra("lang",lang)
                        .putExtra("quality",quality).putExtra("uri",uri));
            }catch(RuntimeException ex){
                LocalJob.releaseIfUnused(this,uri);
                toast("无法启动本地任务，请回到应用后重试。");
            }
        }
        if(id==13){
            String text=exportText==null?LocalJob.result(this):exportText;
            if(text.isEmpty()) { toast("没有可导出的字幕。");return; }
            new Thread(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException();
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }catch(Exception e){runOnUiThread(()->toast("保存失败，请尝试其他文件夹。"));return;}
                runOnUiThread(()->toast("中文字幕已保存。"));
            }).start();
        }
    }
    private void export(){
        exportText=LocalJob.result(this);
        if(exportText.isEmpty())return;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/x-subrip").putExtra(Intent.EXTRA_TITLE,"奶娃听译-中文字幕.srt"),13);}
        catch(RuntimeException ex){toast("系统保存对话框不可用，请启用系统的文件管理应用。");}
    }
    private void play(){
        if(!running()&&!pref.getString("last_media","").isEmpty())startActivity(new Intent(this,PlayerActivity.class));
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void packDialog(){
        String text=Packs.busy?Packs.status+"  "+Packs.percent+"%":Packs.ready?
            (Packs.precisionReady?"已内置语音和文字识别、基础翻译和混元翻译。":"基础模型就绪。请留出 1.5 GB 后重新检查混元资源。"):"本机检查未完成。"+Packs.status;
        String recent=pref.getString("precision_v5","");
        text+="\n\n精度优先  ·  混元 HY-MT1.5-1.8B\n按需加载，遇到可用内存不足或译文未通过检查，会用基础模型补译。速度优先、均衡与屏幕文字使用基础模型。";
        if(!recent.isEmpty())text+="\n上次精度翻译  ·  "+recent;
        AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("离线模型")
            .setMessage(text+"\n\n日语 → 简体中文\n英语 → 简体中文\n\n全部资源随安装包提供。应用没有联网权限，无需 Wi-Fi 或 Google 翻译服务。")
            .setNegativeButton("关闭",null).setNeutralButton("组件与许可",(dialog,w)->licenses());
        if(!Packs.busy&&!running())d.setPositiveButton("重新检查",(dialog,w)->{Packs.start(this,true);render();});
        d.show();
    }
    private void help(){
        new AlertDialog.Builder(this).setTitle("奶娃听译  ·  使用帮助")
            .setMessage("看视频\n选好原声语言，点「手机声音」并开启悬浮字幕。安卓要求录音与共享授权。选要看的应用，播放视频即可。拖动字幕能移位置，点 × 停止。\n\n"
                +"翻译档位\n点按或滑动切换，手机会记住选择。默认「均衡」，减少字幕反复变化。淡黄色带省略号的是临时字幕，白色是整段翻译结果。想尽快看到字幕可用「速度优先」，听到后半句时译文可能会变。「精度优先」会用混元 1.8B 结合相邻对白翻译。多听一句再出字幕，长停顿时单独翻译末句。连续说话可能积压，手机也更耗电。已保存的视频建议用「本地视频」先生成字幕，播放时按原时间显示。请先停止翻译再换档。\n\n"
                +"识别界面\n选「屏幕文字」可翻译菜单、按钮和已有字幕，不受语音档位影响。受保护画面无法读取。\n\n"
                +"本地视频\n按音轨生成字幕，可直接回看或导出 SRT。请在导入下个视频前先保存结果。\n\n"
                +"隐私\n实时声音和画面只在内存中处理。应用私有目录缓存最近两次本地任务的字幕和当前文件位置。应用不申请联网权限。\n\n"
                +"快速出字的字幕会随语音更新。机器翻译可能有误。")
            .setNeutralButton("组件与许可",(d,w)->licenses()).setPositiveButton("知道了",null).show();
    }
    private void licenses(){
        TextView t=label("",13,INK,false);pad(t,20,14);t.setTextIsSelectable(true);
        StringBuilder info=new StringBuilder("奶娃听译 0.5.0\n\n精度优先 · Powered by Tencent HY\n本工具供个人自用，由使用者在本机部署和运行。腾讯与本工具没有关联，未参与运营、赞助或背书。\n使用须遵守下附混元许可和使用限制，许可地区不包括欧盟、英国及韩国。\n\n文字识别使用随包提供的 ML Kit 日文与拉丁文模型。\nhttps://developers.google.com/ml-kit/terms\n\n");
        for(String name:new String[]{"Notice.txt","License.txt","llama-notices.txt","model-notices.txt","native-notices.txt","speech-notices.txt"}){
            try(InputStream stream=getAssets().open(name)){
                ByteArrayOutputStream buf=new ByteArrayOutputStream();byte[] temp=new byte[8192];int n;
                while((n=stream.read(temp))!=-1)buf.write(temp,0,n);
                info.append(buf.toString("UTF-8")).append("\n\n");
            }catch(IOException ignored){}
        }
        t.setText(info);ScrollView s=new ScrollView(this);s.addView(t);
        new AlertDialog.Builder(this).setTitle("组件与许可").setView(s).setPositiveButton("关闭",null).show();
    }
}
