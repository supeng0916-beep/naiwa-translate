package cn.zimu.local;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.widget.Toast;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/** One explicit source per session. Capture data stays in memory, and never enters a notification. */
public final class LiveService extends Service {
    public static final String ACTION_STOP = "cn.zimu.local.STOP";
    public static volatile boolean running;
    public static volatile String lastStatus = "";
    private static final String CHANNEL = "live_subtitles";
    private static final int ID = 2150;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean mic, screen, started, ready;
    private volatile boolean closed;
    private String label;
    private Quality quality;
    private LiveOverlay overlay;
    private MediaProjection projection;
    private Handler worker;
    private Thread recorder;
    private volatile Engine engine; // Only stop() may be called off the worker
    private volatile long lastSound;
    private long updated;
    private boolean waiting;

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() {
            if (!closed) stopSession("系统已结束共享", false);
        }

        @Override public void onCapturedContentResize(int width, int height) {
            if (screen && !closed && width > 0 && height > 0)
                worker.post(() -> configureScreen(width, height));
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSession("已停止翻译", false);
            return START_NOT_STICKY;
        }
        if (started || closed) return START_NOT_STICKY;
        started = running = true;
        String mode = intent.getStringExtra("mode");
        String lang = "en".equals(intent.getStringExtra("lang")) ? "en" : "ja";
        quality=Quality.from(intent.getIntExtra("quality",Quality.BALANCED.id));
        screen = "screen".equals(mode);
        mic = "mic".equals(mode);
        label = screen ? "屏幕文字" : mic ? "麦克风" : "视频声音";
        lastStatus = "正在启动" + label + "翻译";
        try {
            if (!screen && !mic && !"audio".equals(mode)) {
                stopSession("请选择翻译来源", true);
                return START_NOT_STICKY;
            }
            int type = mic ? (Build.VERSION.SDK_INT >= 30
                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE)
                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            startForeground(ID, notification(lang), type);
            if (!Settings.canDrawOverlays(this)) {
                stopSession("请允许在其他应用上层显示字幕", true);
                return START_NOT_STICKY;
            }
            if (!mic) {
                Intent data = intent.getParcelableExtra("data");
                int code = intent.getIntExtra("code", Activity.RESULT_CANCELED);
                if (code == Activity.RESULT_OK && data != null)
                    projection = getSystemService(MediaProjectionManager.class).getMediaProjection(code, data);
                if (projection == null) {
                    stopSession("请重新授权系统共享", true);
                    return START_NOT_STICKY;
                }
            }
            HandlerThread thread = new HandlerThread("subtitle-inference");
            thread.start();
            worker = new Handler(thread.getLooper());
            if (projection != null) projection.registerCallback(projectionCallback, ui);
            overlay = new LiveOverlay(this, screen, () -> stopSession("已停止翻译", false));
            overlay.show("正在加载离线模型…");
            worker.post(() -> initialize(lang));
            ui.postDelayed(this::poll, 1500);
        } catch (RuntimeException e) {
            stopSession("启动失败，请检查悬浮窗和" + (mic ? "麦克风" : "共享") + "权限", true);
        }
        return START_NOT_STICKY;
    }

    private Notification notification(String lang) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "实时字幕", NotificationManager.IMPORTANCE_LOW));
        int opts = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent tap = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), opts);
        PendingIntent end = PendingIntent.getService(this, 1,
                new Intent(this, LiveService.class).setAction(ACTION_STOP), opts);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(label + "翻译中")
                .setContentText(("ja".equals(lang) ? "日语" : "英语") + " → 中文  ·  " + (screen ? "本机处理" : quality.title))
                .setContentIntent(tap)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(null, "停止翻译", end).build())
                .build();
    }

    private void initialize(String lang) {
        if (closed) return;
        try {
            engine = new Engine(getApplicationContext(), lang);
            if (closed) return;
            if (screen) {
                DisplayMetrics dm = displayMetrics();
                configureScreen(dm.widthPixels, dm.heightPixels);
                if (display != null) ui.post(this::showReady);
            } else {
                engine.prepareSpeech();
                if(quality==Quality.ACCURATE)context=engine.window();
                if (closed) return;
                recorder = new Thread(this::recordAudio, "subtitle-audio");
                recorder.start();
            }
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            fail("无法加载离线模型，请检查语言包和可用内存");
        }
    }

    private void showReady() {
        if (closed) return;
        ready = true;
        updated = lastSound = SystemClock.elapsedRealtime();
        lastStatus = label + "翻译中";
        overlay.show(screen ? "请打开要翻译的画面" : mic ? "请说话" : "请播放视频");
    }

    private void subtitle(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String line = text.trim();
        ui.post(() -> {
            if (closed) return;
            updated = SystemClock.elapsedRealtime();
            waiting = false;
            lastStatus = label + "翻译中";
            overlay.show(line, true);
        });
    }

    private void poll() {
        if (closed) return;
        if (!Settings.canDrawOverlays(this)) {
            stopSession("悬浮窗权限已关闭", true);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        // Do not flash the idle prompt between the end of a sentence and its translation.
        boolean betweenLines=now-lastSound>1800 || now-updated>quality.liveLimit*20L+1800;
        if (ready && !screen && !waitingForContext && now - updated >= 4100 && betweenLines) {
            boolean silent = now - lastSound > 7400;
            if (silent && !waiting) {
                waiting = true;
                lastStatus = mic ? "没有收到语音，请检查麦克风" : "暂无声音，播放器可能限制内录";
                overlay.show(mic ? "没有收到语音，请检查麦克风" : "没有声音？可改用麦克风或导入视频");
            } else if (!silent || now - lastSound > 13500) {
                if (!silent) {
                    waiting = false;
                    lastStatus = label + "翻译中";
                }
                overlay.show(mic ? "听取语音中" : "听取视频中");
            }
        } else if (ready && screen && now - updated > 7200 && !waiting && !hasScreenText) {
            waiting = true;
            lastStatus = "尚未识别到文字，画面可能受保护";
            overlay.show("未识别到文字，请切换画面或移动字幕");
        }
        ui.postDelayed(this::poll, 1000);
    }

    // The audio thread never waits for inference. It owns and releases the recorder.
    private AudioRecord openRecorder() {
        for (int rate : new int[] { 16000, 48000 }) {
            AudioRecord record = null;
            try {
                int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) continue;
                AudioFormat format = new AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
                AudioRecord.Builder builder = new AudioRecord.Builder().setAudioFormat(format)
                        .setBufferSizeInBytes(Math.max(min * 2, rate / 2));
                if (mic) {
                    builder.setAudioSource(MediaRecorder.AudioSource.MIC);
                } else {
                    builder.setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration
                            .Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build());
                }
                // Permissions may have changed while the offline recognizer was loading.
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    throw new SecurityException("RECORD_AUDIO was revoked");
                record = builder.build();
                if (record.getState() == AudioRecord.STATE_INITIALIZED) {
                    record.startRecording();
                    if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING)
                        return record;
                }
            } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException ignored) {
                // Some audio devices only support capture at the native sample rate.
            } catch (RuntimeException e) {
                if (record != null) record.release();
                throw e;
            }
            if (record != null) record.release();
        }
        throw new IllegalStateException("audio device unavailable");
    }

    private void recordAudio() {
        AudioRecord source = null;
        try {
            if (closed) return;
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO); }
            catch (SecurityException ignored) { /* Use the default priority on restricted devices. */ }
            source = openRecorder();
            LiveSegments segments = new LiveSegments(quality,this::enqueue);
            int factor = source.getSampleRate() / LiveSegments.RATE;
            short[] raw = new short[LiveSegments.FRAME * factor];
            float[] pcm = new float[LiveSegments.FRAME];
            int buffered = 0;
            ui.post(this::showReady);
            while (!closed) {
                int n = source.read(raw, buffered, raw.length - buffered, AudioRecord.READ_NON_BLOCKING);
                if (n < 0) throw new IllegalStateException("audio read failed");
                if (n == 0) {
                    Thread.sleep(10);
                    continue;
                }
                buffered += n;
                if (buffered < raw.length) continue;
                buffered = 0;
                for (int i = 0; i < pcm.length; i++) {
                    int sum = 0;
                    for (int k = 0; k < factor; k++) sum += raw[i * factor + k];
                    pcm[i] = sum / (32768f * factor);
                }
                if (segments.push(pcm)) lastSound = SystemClock.elapsedRealtime();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SecurityException revoked) {
            fail("录音或共享授权已失效，请重新允许后再试");
        } catch (RuntimeException e) {
            fail(mic ? "麦克风不可用，请检查权限或关闭占用它的应用" : "无法获取视频声音，可尝试导入视频");
        } finally {
            if (source != null) {
                try { source.stop(); } catch (RuntimeException ignored) {}
                source.release();
            }
        }
    }

    private final SpeechQueue pending = new SpeechQueue();
    private final Drafts drafts = new Drafts();
    private boolean queued;
    // All window state, including the timeout, belongs to the inference looper.
    private DialogueWindow context;
    private volatile boolean waitingForContext;
    private long captured;
    private final Runnable timeout=this::checkContext;
    private volatile boolean overloaded;

    private synchronized void enqueue(float[] samples, boolean complete, long from, long to) {
        if (closed || overloaded) return;
        if (!pending.offer(samples,complete,from,to,SystemClock.elapsedRealtime())) {
            overloaded=true;
            fail("处理速度跟不上播放，请切至速度优先或导入本地视频");
            return;
        }
        if (!queued && !pending.isEmpty()) {
            queued = true;
            worker.post(this::decode);
        }
    }

    private void decode() {
        SpeechQueue.Piece item;
        synchronized(this) {
            if(closed)return;
            item=pending.poll();
            if(item==null){ queued=false; return; }
        }
        try {
            if(context!=null) {
                worker.removeCallbacks(timeout);
                waitingForContext=true;
                String source=engine.hearContext(item.samples,item.from,item.to);
                if(closed)return;
                for(ContextWindow.Line line:context.accept(item.from,item.to,source))
                    publishLine(line);
                if(closed)return;
                waitingForContext=context.hasPending();
                if(!waitingForContext)engine.releaseAudio();
                if(waitingForContext) {
                    captured=item.captured;
                    ui.post(()->{
                        if(closed || !waitingForContext || !displayLines.isEmpty())return;
                        if(!hasSpoken || SystemClock.elapsedRealtime()-updated>5000)
                            overlay.show("正在结合前后文…");
                    });
                    worker.postDelayed(timeout,ContextWindow.delay(SystemClock.elapsedRealtime()-captured,false));
                }
            } else {
                String value=engine.hear(item.samples,quality,item.complete);
                if(!item.complete)value=drafts.preview(item.id,value,quality);
                String caption=value;
                if(!closed)ui.post(()->publish(item,caption));
            }
        } catch(Exception | LinkageError | OutOfMemoryError e) {
            fail("语音翻译失败，请检查离线模型后重试");
            return;
        }
        synchronized(this) {
            queued=!closed && !pending.isEmpty();
            if(queued)worker.post(this::decode);
        }
    }

    private void checkContext(){
        if(closed || !context.hasPending())return;
        synchronized(this) {
            // A recorded successor is already on the worker queue. Let it commit this line.
            if(!pending.isEmpty())return;
        }
        long now=SystemClock.elapsedRealtime();
        long remaining=ContextWindow.delay(now-captured,lastSound>captured && now-lastSound<900);
        if(remaining>0) {
            worker.postDelayed(timeout,Math.min(220,remaining));
            return;
        }
        try {
            publishLine(context.flush());
        } catch(Exception | LinkageError | OutOfMemoryError e) {
            fail("语音翻译失败，请检查离线模型后重试");
            return;
        }
        engine.releaseAudio();
        waitingForContext=false;
    }

    private void publishLine(ContextWindow.Line line){
        if(line==null || closed)return;
        String text=line.text;
        ui.post(()->{if(!closed)offerFinal(text);});
    }

    // UI thread only. If several jobs finished together, give each final caption time to be read.
    private final ArrayDeque<String> displayLines=new ArrayDeque<>();
    private long holdUntil, draftId=-1;
    private boolean hasSpoken;
    private void publish(SpeechQueue.Piece item,String line) {
        if(closed)return;
        if(!item.complete) {
            synchronized(this){if(!pending.isCurrent(item))return;}
            if(line.isEmpty() || !displayLines.isEmpty() || SystemClock.uptimeMillis()<holdUntil)return;
            draftId=item.id;
            showSpeech(line,true);
            return;
        }
        if(line.isEmpty()){
            if(draftId==item.id) {
                draftId=-1;
                overlay.show(mic?"听取语音中":"听取视频中");
            }
            return;
        }
        offerFinal(line);
    }
    private void offerFinal(String line){
        if(displayLines.size()>=20){
            stopSession("字幕积压过多，请切换至本地视频生成字幕",true);
            return;
        }
        displayLines.addLast(line);
        if(displayLines.size()==1)drainLines();
    }
    private void drainLines(){
        if(closed || displayLines.isEmpty())return;
        long now=SystemClock.uptimeMillis();
        if(now<holdUntil){ui.postAtTime(this::drainLines,holdUntil);return;}
        draftId=-1;
        String line=displayLines.removeFirst();
        hasSpoken=true;
        showSpeech(line,false);
        holdUntil=now+(displayLines.isEmpty()?Math.min(1700,800+line.length()*35L):750);
        if(!displayLines.isEmpty())ui.postAtTime(this::drainLines,holdUntil);
    }
    private void showSpeech(String line,boolean draft){
        updated=SystemClock.elapsedRealtime();
        waiting=false;
        lastStatus=label+"翻译中";
        overlay.showSpeech(line,draft);
    }

    // Worker-owned screen resources. Reuse a single virtual display across orientation changes.
    private VirtualDisplay display;
    private ImageReader images;
    private ByteBuffer packed;
    private long nextFrameAt;
    private volatile boolean hasScreenText;

    private DisplayMetrics displayMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(dm);
        return dm;
    }

    private void configureScreen(int width, int height) {
        if (closed || engine == null || width <= 0 || height <= 0) return;
        float scale = Math.min(1f, 1760f / Math.max(width, height));
        int w = Math.max(2, Math.round(width * scale));
        int h = Math.max(2, Math.round(height * scale));
        if (images != null && w == images.getWidth() && h == images.getHeight()) return;
        int density = getResources().getConfiguration().densityDpi;
        ImageReader replacement = null;
        try {
            replacement = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
            replacement.setOnImageAvailableListener(this::readFrame, worker);
            if (display == null) {
                display = projection.createVirtualDisplay("实时文字翻译", w, h, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, replacement.getSurface(),
                        null, worker);
                if (display == null) throw new IllegalStateException("display unavailable");
            } else {
                display.resize(w, h, density);
                display.setSurface(replacement.getSurface());
            }
            if (images != null) images.close();
            images = replacement;
            nextFrameAt = 0;
        } catch (RuntimeException | OutOfMemoryError e) {
            if (replacement != null) replacement.close();
            fail("无法获取画面，请重新授权系统共享");
        }
    }

    private void readFrame(ImageReader source) {
        if (closed || source != images) return;
        // Coalesce callbacks during motion. A delayed pass also handles static screens
        // whose only changed frame arrived during the throttle interval.
        long now = SystemClock.uptimeMillis();
        if (now < nextFrameAt) {
            if (!worker.hasCallbacks(readLatest)) worker.postAtTime(readLatest, nextFrameAt);
            return;
        }
        worker.removeCallbacks(readLatest);
        nextFrameAt = now + 850;
        Bitmap frame = null;
        try {
            try (Image image = source.acquireLatestImage()) {
                if (image == null) return;
                Image.Plane p = image.getPlanes()[0];
                int w = image.getWidth(), h = image.getHeight();
                int stride = p.getRowStride(), bytes = w * 4;
                if (p.getPixelStride() != 4 || stride < bytes) return;
                ByteBuffer src = p.getBuffer();
                frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                if (stride == bytes) {
                    frame.copyPixelsFromBuffer(src);
                } else {
                    if (packed == null || packed.capacity() < bytes * h) {
                        packed = ByteBuffer.allocateDirect(bytes * h);
                    }
                    packed.clear();
                    int offset = src.position();
                    for (int y = 0; y < h; y++) {
                        int start = offset + y * stride;
                        src.limit(start + bytes).position(start);
                        packed.put(src);
                    }
                    packed.flip();
                    frame.copyPixelsFromBuffer(packed);
                }
            }
            if (closed) return;
            String result = engine.read(frame);
            boolean seen = result != null && !result.trim().isEmpty();
            if (seen) {
                subtitle(result);
            } else if (hasScreenText) {
                ui.post(() -> {
                    if (!closed) {
                        updated = SystemClock.elapsedRealtime();
                        overlay.show("等待画面文字");
                    }
                });
            }
            hasScreenText = seen;
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            fail("画面翻译失败，请重新开启或检查离线模型");
        } finally {
            if (frame != null) frame.recycle();
        }
    }

    private final Runnable readLatest = () -> {
        if (images != null) readFrame(images);
    };

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (closed || overlay == null) return;
        overlay.resize();
        if (screen && Build.VERSION.SDK_INT < 34) {
            DisplayMetrics dm = displayMetrics();
            worker.post(() -> configureScreen(dm.widthPixels, dm.heightPixels));
        }
    }

    private void fail(String message) {
        if (!closed) ui.post(() -> stopSession(message, true));
    }

    private void stopSession(String message, boolean error) {
        if (closed) return;
        closed = true;
        lastStatus = message;
        if (error) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    @Override public void onDestroy() {
        if (!closed) lastStatus = "已停止翻译";
        closed = true;
        running = false;
        Engine e=engine;
        if(e!=null)e.stop();
        if(worker!=null && quality==Quality.ACCURATE && !screen)worker.getLooper().getThread().interrupt();
        ui.removeCallbacksAndMessages(null);
        synchronized(this) { pending.clear(); }
        displayLines.clear();
        if (overlay != null) overlay.remove();
        if (recorder != null) recorder.interrupt();
        if (projection != null) {
            try {
                projection.unregisterCallback(projectionCallback);
                projection.stop();
            } catch (RuntimeException ignored) {}
        }
        if (worker != null) {
            worker.postAtFrontOfQueue(() -> {
                try { if (display != null) display.release(); } catch (RuntimeException ignored) {}
                try { if (images != null) images.close(); } catch (RuntimeException ignored) {}
                packed = null;
                context = null;
                try { if (engine != null) engine.close(); } catch (Exception ignored) {}
                worker.getLooper().quit();
            });
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
