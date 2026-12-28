package cn.zimu.local;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.MediaCodec;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** One user-selected local file at a time. No microphone, projection or network access. */
public final class LocalJob extends Service implements LocalAudio.Observer {
    public static volatile boolean running;
    public static volatile int progress;
    public static volatile String lastStatus = "";
    public static final String CANCEL = "cn.zimu.local.CANCEL";
    private static final String CHANNEL = "local_subtitles";
    private static final int NOTICE = 14793;
    private static final Object PREVIEW = new Object();

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean cancelled;
    private volatile Engine active;
    private volatile boolean destroyed;
    private Thread worker;
    private int count;
    private long lastEnd, lastNotice;

    private static File preview(Context context) {
        int slot = context.getSharedPreferences("settings", MODE_PRIVATE).getInt("srt_slot", -1);
        return slot < 0 ? new File(context.getNoBackupFilesDir(), "latest.srt") : slotFile(context, slot);
    }

    private static File slotFile(Context context, int slot) {
        return new File(context.getNoBackupFilesDir(), "preview-" + slot + ".srt");
    }

    static void releaseIfUnused(Context context, Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return;
        if (uri.toString().equals(context.getSharedPreferences("settings", MODE_PRIVATE)
                .getString("last_media", ""))) return;
        try {
            context.getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) { /* Providers may only grant temporary access. */ }
    }

    public static String result(Context context) {
        synchronized (PREVIEW) {
            try {
                File file = preview(context);
                return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
            } catch (IOException ignored) {
                return "";
            }
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || CANCEL.equals(intent.getAction())) {
            if (worker == null) stopSelf(startId);
            else cancel("正在停止…");
            return START_NOT_STICKY;
        }
        if (worker != null || running) return START_NOT_STICKY;
        Uri uri = intent.getParcelableExtra("uri");
        if (uri == null || !("content".equals(uri.getScheme()) || "file".equals(uri.getScheme()))) {
            lastStatus = "请在手机上选择本地视频或音频。";
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        String lang = "en".equals(intent.getStringExtra("lang")) ? "en" : "ja";
        running = true;
        progress = 0;
        lastStatus = "正在准备离线模型…";
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "本地字幕进度",
                    NotificationManager.IMPORTANCE_LOW));
            int type = Build.VERSION.SDK_INT >= 35 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            startForeground(NOTICE, notification(), type);
        } catch (RuntimeException e) {
            lastStatus = "系统暂时不允许后台处理，请回到应用后重试。";
            releaseIfUnused(this, uri);
            running = false;
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        Quality quality = Quality.from(intent.getIntExtra("quality", Quality.BALANCED.id));
        worker = new Thread(() -> process(uri, lang, quality), "LocalSubtitles");
        worker.start();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Intent stop = new Intent(this, LocalJob.class).setAction(CANCEL);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle("正在生成中文字幕")
                .setContentText(lastStatus)
                .setProgress(100, progress, progress <= 0)
                .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
                .setContentIntent(PendingIntent.getActivity(this, NOTICE, open, flags))
                .addAction(new Notification.Action.Builder(null, "停止",
                        PendingIntent.getService(this, NOTICE, stop, flags)).build())
                .build();
    }

    private void process(Uri uri, String lang, Quality quality) {
        String outcome;
        String previous = getSharedPreferences("settings", MODE_PRIVATE).getString("last_media", "");
        Engine engine = null;
        try {
            check();
            engine = new Engine(this, lang);
            active = engine;
            Engine current = engine;
            check();
            lastStatus = "正在读取音轨…";
            DialogueWindow context=quality==Quality.ACCURATE?current.window():null;
            LocalSpeech speech = new LocalSpeech(quality, (from, to, pcm) -> {
                check();
                String translation=null;
                java.util.List<ContextWindow.Line> lines=null;
                try {
                    if(context==null)translation=current.hear(pcm,quality,true);
                    else lines=context.accept(from,to,current.hearContext(pcm,from,to));
                } catch(InterruptedException stop){
                    throw stop;
                } catch (Exception e) {
                    throw new LocalAudio.Problem("语音识别或翻译失败，请检查离线模型。");
                }
                check();
                if(lines!=null){
                    if(!context.hasPending())current.releaseAudio();
                    for(ContextWindow.Line line:lines)append(uri,lang,line.from,line.to,line.text);
                } else if(translation!=null && !translation.trim().isEmpty()){
                    append(uri,lang,from,to,translation);
                }
            });
            new LocalAudio(speech, this).decode(this, uri, lang);
            check();
            if(context!=null) {
                // Only the true end of the file drains the window. Codec boundaries are not EOF.
                ContextWindow.Line last=context.flush();
                check();
                if(last!=null)append(uri,lang,last.from,last.to,last.text);
            }
            check();
            progress = 100;
            outcome = count == 0 ? "未识别到清晰语音，请确认音轨和语言。" : "已完成，共 " + count + " 条中文字幕。" + current.report();
        } catch (InterruptedException e) {
            outcome = "已停止。";
        } catch (LocalAudio.Problem e) {
            outcome = e.getMessage();
        } catch (SecurityException e) {
            outcome = "文件读取权限已失效，请重新选择。";
        } catch (MediaCodec.CodecException e) {
            outcome = "手机无法解码这条音轨，请尝试 AAC 或 WAV。";
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            outcome = engine == null ? "模型加载失败，请检查模型和可用内存。" : "读取失败，请换用本地 MP4、MP3 或 WAV 文件。";
        } finally {
            active=null;
            if (engine != null) {
                try { engine.close(); } catch (Exception ignored) { }
            }
            releaseIfUnused(this, uri);
            if (!previous.isEmpty()) releaseIfUnused(this, Uri.parse(previous));
        }
        String done = outcome;
        main.post(() -> {
            if (destroyed) return;
            String status = cancelled ? "已停止。" : done;
            if (count > 0 && (cancelled || progress < 100)) status += " 已保留 " + count + " 条字幕。";
            if (count == 0 && preview(this).isFile()) status += " 仍显示上次结果。";
            lastStatus = status;
            running = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        });
    }

    private void append(Uri uri, String lang, long from, long to, String translation) throws Exception {
        from = Math.max(lastEnd, from);
        to = Math.max(from + 1, to);
        String next = LocalSpeech.cue(count + 1, from, to, translation);
        synchronized (PREVIEW) {
            check();
            SharedPreferences prefs = getSharedPreferences("settings", MODE_PRIVATE);
            int current = prefs.getInt("srt_slot", -1);
            int target = count == 0 ? (current == 0 ? 1 : 0) : current;
            try (FileOutputStream output = new FileOutputStream(slotFile(this, target), count > 0)) {
                output.write(next.getBytes(StandardCharsets.UTF_8));
                if (count == 0) output.getFD().sync();
            } catch (IOException e) {
                throw new LocalAudio.Problem("字幕保存失败，请检查手机剩余空间。");
            }
            if (count == 0) {
                check();
                String oldUri = prefs.getString("last_media", null);
                String oldLang = prefs.getString("last_media_lang", null);
                if (!prefs.edit().putInt("srt_slot", target).putString("last_media", uri.toString())
                        .putString("last_media_lang", lang).commit()) {
                    // A failed commit can still update the in-memory preference map.
                    prefs.edit().putInt("srt_slot", current).putString("last_media", oldUri)
                            .putString("last_media_lang", oldLang).commit();
                    throw new LocalAudio.Problem("无法保存新字幕，请检查手机剩余空间。");
                }
            }
            count++;
            lastEnd = to;
        }
    }

    @Override public void position(long elapsedUs, long durationUs) {
        if (cancelled) return;
        if (durationUs > 0) progress = Math.max(progress, (int) Math.min(99, 100.0 * elapsedUs / durationUs));
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotice < 1000) return;
        lastNotice = now;
        lastStatus = (durationUs > 0 ? progress + "%  ·  " : "正在生成  ·  ") + count + " 条字幕";
        main.post(() -> {
            if (!destroyed && running && !cancelled) {
                try {
                    getSystemService(NotificationManager.class).notify(NOTICE, notification());
                } catch (RuntimeException ignored) { }
            }
        });
    }

    @Override public void check() throws InterruptedException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private void cancel(String status) {
        cancelled = true;
        lastStatus = status;
        Engine e=active;
        if(e!=null)e.stop();
        if (worker != null) worker.interrupt();
    }

    @Override public void onTimeout(int startId, int fgsType) {
        cancel("系统已限制后台处理时长，已生成的字幕仍可导出。");
        destroyed = true;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        destroyed = true;
        if (worker != null && running) {
            if (!cancelled) cancel("本地任务已停止。");
            running = false;
        }
        super.onDestroy();
    }
}
