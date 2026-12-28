package cn.zimu.local;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;

/** Reads an audio track without copying or decoding the video stream. */
final class LocalAudio {
    interface Observer {
        void check() throws InterruptedException;
        void position(long elapsedUs, long durationUs);
    }

    static final class Problem extends IOException {
        Problem(String text) { super(text); }
    }

    private final LocalSpeech speech;
    private final Observer observer;
    private float[] mono = new float[4096];

    LocalAudio(LocalSpeech speech, Observer observer) {
        this.speech = speech;
        this.observer = observer;
    }

    void decode(Context context, Uri uri, String language) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        try {
            try (AssetFileDescriptor fd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (fd == null) throw new Problem("无法打开文件，请先保存到手机。");
                extractor.setDataSource(fd);
            }
            int selected = -1;
            int best = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                String lang = format.getString(MediaFormat.KEY_LANGUAGE);
                lang = lang == null ? "" : lang.toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
                boolean match = "ja".equals(language) ? lang.equals("jpn") || lang.equals("ja")
                        : lang.equals("eng") || lang.equals("en");
                int score = (match ? 2 : 0) + format.getInteger(MediaFormat.KEY_IS_DEFAULT, 0);
                if (score > best) {
                    best = score;
                    selected = i;
                }
            }
            if (selected < 0) throw new Problem("没有找到可读取的音轨，请选择带声音的文件。");
            extractor.selectTrack(selected);
            MediaFormat format = extractor.getTrackFormat(selected);
            long duration = format.getLong(MediaFormat.KEY_DURATION, -1L);
            observer.check();
            if ("audio/raw".equals(format.getString(MediaFormat.KEY_MIME))) {
                raw(extractor, format, duration);
            } else {
                compressed(extractor, format, duration);
            }
            observer.check();
            speech.finish();
        } finally {
            extractor.release();
        }
    }

    private static int read(MediaExtractor extractor, ByteBuffer input) throws Problem {
        if ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0)
            throw new Problem("音轨受保护，无法读取。");
        input.clear();
        if (extractor.getSampleSize() > input.capacity())
            throw new Problem("音频数据过大，请尝试转为 AAC 或 WAV。");
        return extractor.readSampleData(input, 0);
    }

    private void raw(MediaExtractor extractor, MediaFormat format, long duration) throws Exception {
        ByteBuffer pcm = ByteBuffer.allocateDirect(1024 * 1024);
        while (extractor.getSampleTrackIndex() >= 0) {
            observer.check();
            long pts = extractor.getSampleTime();
            int size = read(extractor, pcm);
            if (size < 0) break;
            pcm.limit(size).position(0);
            consume(pcm, format, pts);
            observer.position(pts, duration);
            if (!extractor.advance()) break;
        }
    }

    private void compressed(MediaExtractor extractor, MediaFormat format, long duration) throws Exception {
        MediaCodec codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
        try {
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MediaFormat output = format;
            boolean eof = false;
            long lastActivity = SystemClock.elapsedRealtime();
            while (true) {
                observer.check();
                int in = eof ? -1 : codec.dequeueInputBuffer(1000);
                if (in >= 0) {
                    long pts = extractor.getSampleTime();
                    int flags = extractor.getSampleFlags();
                    int count = extractor.getSampleTrackIndex() < 0 ? -1 : read(extractor, codec.getInputBuffer(in));
                    if (count < 0) {
                        codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        eof = true;
                    } else {
                        int partial = (flags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) == 0
                                ? 0 : MediaCodec.BUFFER_FLAG_PARTIAL_FRAME;
                        codec.queueInputBuffer(in, 0, count, pts, partial);
                        extractor.advance();
                    }
                }
                int out = codec.dequeueOutputBuffer(info, in < 0 ? 10000 : 0);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    output = codec.getOutputFormat();
                } else if (out >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            ByteBuffer pcm = codec.getOutputBuffer(out);
                            if (pcm == null) throw new Problem("手机解码器未返回音频。");
                            pcm.limit(info.offset + info.size).position(info.offset);
                            consume(pcm, output, info.presentationTimeUs);
                            observer.position(info.presentationTimeUs, duration);
                        }
                    } finally {
                        codec.releaseOutputBuffer(out, false);
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
                long now = SystemClock.elapsedRealtime();
                if (in >= 0 || out != MediaCodec.INFO_TRY_AGAIN_LATER) lastActivity = now;
                if (now - lastActivity > 20000) throw new Problem("解码超时，请换一个本地文件。");
            }
        } finally {
            codec.release();
        }
    }

    private void consume(ByteBuffer pcm, MediaFormat format, long ptsUs) throws Exception {
        int hz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 0);
        int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0);
        if (hz < 1000 || hz > 768000 || channels < 1 || channels > 32)
            throw new Problem("无法读取这条音轨的采样率或声道。");
        int encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
        int bytes;
        switch (encoding) {
            case AudioFormat.ENCODING_PCM_8BIT: bytes = 1; break;
            case AudioFormat.ENCODING_PCM_16BIT: bytes = 2; break;
            case AudioFormat.ENCODING_PCM_24BIT_PACKED: bytes = 3; break;
            case AudioFormat.ENCODING_PCM_32BIT:
            case AudioFormat.ENCODING_PCM_FLOAT: bytes = 4; break;
            default: throw new Problem("暂不支持这种 PCM 音频格式。");
        }
        pcm.order(ByteOrder.LITTLE_ENDIAN);
        int frames = pcm.remaining() / (bytes * channels);
        if (frames > mono.length) mono = new float[frames];
        for (int i = 0; i < frames; i++) {
            float sum = 0;
            for (int ch = 0; ch < channels; ch++) {
                switch (encoding) {
                    case AudioFormat.ENCODING_PCM_8BIT: sum += ((pcm.get() & 255) - 128) / 128f; break;
                    case AudioFormat.ENCODING_PCM_16BIT: sum += pcm.getShort() / 32768f; break;
                    case AudioFormat.ENCODING_PCM_FLOAT: sum += pcm.getFloat(); break;
                    case AudioFormat.ENCODING_PCM_24BIT_PACKED:
                        sum += ((pcm.get() & 255) | ((pcm.get() & 255) << 8) | (pcm.get() << 16)) / 8388608f;
                        break;
                    case AudioFormat.ENCODING_PCM_32BIT: sum += pcm.getInt() / 2147483648f; break;
                }
            }
            mono[i] = sum / channels;
        }
        speech.feed(mono, frames, hz, ptsUs);
    }
}
