package cn.zimu.local;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.os.SystemClock;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;

/** Offline-only. All inputs are signed APK assets. CTranslate2 and llama.cpp use private files. */
final class Packs {
    static volatile boolean ready, busy, precisionReady;
    static volatile String status = "检查本机资源";
    static volatile int percent;
    private static final String VERSION = "offline-v2";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    static File directory(Context c,String lang){ return new File(new File(c.getNoBackupFilesDir(),VERSION),lang); }

    static synchronized void start(Context context, boolean repair){
        if(busy || (ready && !repair))return;
        Context app=context.getApplicationContext();
        busy=true;
        ready=false;
        precisionReady=false;
        percent=0;
        status="检查本机资源";
        new Thread(()->{
            String phase="离线资源";
            try {
                long begin=SystemClock.elapsedRealtime();
                AssetManager assets=app.getAssets();
                String index;
                try (InputStream in=assets.open("index.tsv"); ByteArrayOutputStream output=new ByteArrayOutputStream()){
                    byte[] buf=new byte[2048];int n;
                    while((n=in.read(buf))!=-1)output.write(buf,0,n);
                    index=output.toString("UTF-8");
                }
                String[] rows=index.trim().split("\n");
                String tag=VERSION+"-"+index.hashCode();
                boolean quick=!repair&&prefs(app).getBoolean(tag,false);
                long total=0,done=0;
                for(String row: rows){
                    String[] parts=row.split("\t");
                    total+=Long.parseLong(parts[1]);
                    if(!parts[0].startsWith("asr/")&&new File(app.getNoBackupFilesDir(),VERSION+"/"+parts[0]).length()!=Long.parseLong(parts[1]))quick=false;
                }
                boolean precisionMissing=false;
                if(!quick){
                    prefs(app).edit().putBoolean(tag,false).apply();
                    byte[] buffer=new byte[256*1024];
                    for(String row:rows){
                        String[] parts=row.split("\t");
                        String name=parts[0];long length=Long.parseLong(parts[1]);
                        boolean speech=name.startsWith("asr/");
                        boolean hy=name.startsWith("precision/");
                        phase=speech?"语音识别":hy?"混元翻译":name.startsWith("ja/")?"日语翻译":"英语翻译";
                        status=(speech?"校验":"准备")+phase;
                        File out=new File(app.getNoBackupFilesDir(),VERSION+"/"+name);
                        File staged=new File(out.getPath()+".new");
                        if(!speech) {
                            if(!out.getParentFile().isDirectory()&&!out.getParentFile().mkdirs())throw new IOException("文件夹不可用");
                            if(out.getParentFile().getUsableSpace()+staged.length()<length+12582912L){
                                if(hy){precisionMissing=true;done+=length;continue;}
                                throw new IOException("请腾出 300 MB 空间后重试");
                            }
                        }
                        MessageDigest sha=MessageDigest.getInstance("SHA-256");
                        long count=0;
                        try(InputStream in=assets.open("models/"+name,AssetManager.ACCESS_STREAMING);
                            FileOutputStream sink=speech?null:new FileOutputStream(staged)){
                            int n;
                            while((n=in.read(buffer))!=-1){
                                if(sink!=null)sink.write(buffer,0,n);
                                sha.update(buffer,0,n);
                                count+=n;percent=(int)(86*(done+count)/total);
                            }
                            if(sink!=null)sink.getFD().sync();
                        }
                        StringBuilder hex=new StringBuilder();
                        for(byte b:sha.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
                        if(count!=length||!hex.toString().equals(parts[2]))throw new IOException("安装包校验失败，请重新安装");
                        if(!speech)Files.move(staged.toPath(),out.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
                        done+=length;
                    }
                    for(String lang:new String[]{"ja","en"}){
                        boolean ja="ja".equals(lang);
                        phase=ja?"日语翻译":"英语翻译";
                        status="试运行"+phase;percent=ja?88:92;
                        try(NativeMT translator=new NativeMT(directory(app,lang))){
                            String result=translator.translate(ja?"今日はいい天気です。":"It might rain tomorrow.");
                            if(result==null||!java.util.regex.Pattern.compile("[一-鿿]").matcher(result).find())throw new IOException("未生成中文");
                        }
                    }
                    status="试运行语音识别";phase="语音识别";percent=96;
                    try(Speech speech=new Speech(assets,"en")){
                        long took=speech.benchmark();
                        prefs(app).edit().putLong("asr_check",took).putLong("init_cost",SystemClock.elapsedRealtime()-begin)
                                .putBoolean(tag,!precisionMissing).apply();
                    }
                }
                precisionReady=!precisionMissing;
                percent=100;status=precisionReady?"离线就绪":"基础模型就绪";ready=true;
            } catch(Exception|LinkageError|OutOfMemoryError problem){
                String message=problem.getMessage();
                status=(message!=null&&(message.startsWith("请腾出")||message.startsWith("安装包校验")))?
                    message:phase+"未就绪，请点按重试";
                android.util.Log.w("OfflineCheck",phase+" "+problem.getClass().getSimpleName()+" "+problem.getMessage());
            } finally {busy=false;}
        },"LocalSetup").start();
    }
    private Packs(){}
}
