package cn.zimu.local;

import android.app.ActivityManager;
import android.content.Context;
import java.io.File;
import static java.nio.charset.StandardCharsets.UTF_8;

/** One session, loaded only on first precision request. Only cancel runs off the worker. */
final class NaiwaLLM implements AutoCloseable {
    private static native long open(byte[] path, int threads);
    private static native byte[] generate(long handle, byte[] prompt, int maxTokens);
    private static native void cancel(long handle);
    private static native void close(long handle);

    private final Context app;
    private long handle;
    private boolean tried;
    private volatile boolean stopped;
    private String reason="";
    NaiwaLLM(Context app){this.app=app;}

    private void load(){
        tried=true;
        ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
        app.getSystemService(ActivityManager.class).getMemoryInfo(m);
        if(m.lowMemory || m.availMem < 1450L*1024*1024){
            reason="可用内存不足";
            return;
        }
        File model=new File(Packs.directory(app,"precision"),"hy-mt.gguf");
        if(!Packs.precisionReady || !model.isFile() || model.length()!=1133080512L){
            reason="混元资源未就绪";
            return;
        }
        System.loadLibrary("naiwallm");
        int threads=Math.min(4,Runtime.getRuntime().availableProcessors());
        long h=open(model.getAbsolutePath().getBytes(UTF_8),threads);
        synchronized(this){
            if(stopped){if(h!=0)close(h);return;}
            handle=h;
        }
        if(h==0)reason="混元加载失败";
    }

    String complete(String prompt,int budget){
        if(stopped || Thread.currentThread().isInterrupted() || !reason.isEmpty())return "";
        try{
            if(!tried)load();
            if(stopped || handle==0)return "";
            byte[] out=generate(handle,prompt.getBytes(UTF_8),budget);
            return stopped || out==null?"":new String(out,UTF_8).trim();
        }catch(RuntimeException|LinkageError|OutOfMemoryError ex){
            reason="混元暂不可用";
            return "";
        }
    }
    String reason(){return reason;}
    synchronized void stop(){
        stopped=true;
        if(handle!=0)cancel(handle);
    }
    @Override public void close(){
        long h;
        synchronized(this){stopped=true;h=handle;handle=0;}
        if(h!=0)close(h);
    }
}
