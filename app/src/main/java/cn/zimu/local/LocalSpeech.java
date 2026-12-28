package cn.zimu.local;

import java.util.Arrays;
import java.util.Locale;

/** Streaming 16 kHz conversion and pause detection. The selected profile bounds the amount of audio retained. */
final class LocalSpeech {
    interface Sink {
        void segment(long fromMs, long toMs, float[] mono) throws Exception;
    }

    private static final int RATE = 16000;
    private static final int FRAME = 320; // 20 ms
    private final Quality quality;
    private final Sink sink;
    private final VoiceFloor floor = new VoiceFloor();
    private final float[] audio;
    private final float[] rms;
    private final boolean[] speechFrames;
    private int sampleRate, weight, used, quietFrames, activeFrames;
    private float sum, envelope;
    private long startTick;

    LocalSpeech(Quality quality, Sink sink) {
        this.quality = quality;
        audio = new float[FRAME * quality.fileLimit];
        rms = new float[quality.fileLimit];
        speechFrames = new boolean[quality.fileLimit];
        this.sink = sink;
    }

    void feed(float[] input, int count, int hz, long ptsUs) throws Exception {
        long firstTick = ptsUs * RATE / 1_000_000L;
        // Follow the stream clock across edits and gaps, ignoring codec rounding jitter.
        if (hz != sampleRate || Math.abs(firstTick - startTick - used) > RATE / 8) {
            finish();
            startTick = firstTick;
            sampleRate = hz;
        }
        // Fractional box filter. Carry the remainder across buffers even at 44.1 kHz.
        for (int i = 0; i < count; i++) {
            float x = input[i];
            if (!Float.isFinite(x)) x = 0;
            int left = RATE;
            while (left > 0) {
                int w = Math.min(left, hz - weight);
                sum += x * w;
                weight += w;
                left -= w;
                if (weight == hz) {
                    audio[used++] = sum / hz;
                    weight = 0;
                    sum = 0;
                    if (used % FRAME == 0) frame();
                }
            }
        }
    }

    private void frame() throws Exception {
        int n = used / FRAME;
        double power = 0;
        for (int i = used - FRAME; i < used; i++) power += audio[i] * audio[i];
        float level = rms[n - 1] = (float) Math.sqrt(power / FRAME);
        envelope = Math.max(level, envelope * 0.976f);
        float gate = Math.max(0.0018f, Math.min(0.012f, envelope * 0.07f));
        gate = Math.max(gate, floor.update(level));
        speechFrames[n-1] = level > gate;
        if (speechFrames[n-1]) {
            activeFrames++;
            quietFrames = 0;
        } else if (activeFrames == 0) {
            if (n > 7) discard(1);  // Retain 140 ms before speech starts.
            return;
        } else {
            quietFrames++;
        }

        if (quietFrames >= floor.pauseFrames(quality)) {
            emit(n);
        } else if (n >= quality.fileLimit) {
            emit(quietFrames >= 5 ? n : Quality.quietCut(rms, n));
        }
    }

    private void emit(int frames) throws Exception {
        int length = frames * FRAME;
        if (activeFrames >= 4) {
            int tail = length == used ? Math.max(0, quietFrames - 6) * FRAME : 0;
            int samples = length - tail;
            // Keep short replies audible to models that require a minimum input duration.
            float[] pcm = Arrays.copyOf(audio, samples);
            if (samples < RATE / 2) pcm = Arrays.copyOf(pcm, RATE / 2);
            long from = Math.max(0, startTick / 16);
            long to = Math.max(from + 1, (startTick + samples) / 16);
            sink.segment(from, to, pcm);
        }
        discard(frames);
        activeFrames = quietFrames = 0;
        for (int i = 0; i < used / FRAME; i++) {
            if (speechFrames[i]) {
                activeFrames++;
                quietFrames = 0;
            } else if (activeFrames > 0) quietFrames++;
        }
    }

    private void discard(int frames) {
        int offset = frames * FRAME;
        startTick += offset;
        used -= offset;
        if (used > 0) {
            System.arraycopy(audio, offset, audio, 0, used);
            System.arraycopy(rms, frames, rms, 0, used / FRAME);
            System.arraycopy(speechFrames, frames, speechFrames, 0, used / FRAME);
        }
    }

    void finish() throws Exception {
        if (used % FRAME != 0) {
            int padded = (used / FRAME + 1) * FRAME;
            Arrays.fill(audio, used, padded, 0f);
            used = padded;
            frame();
        }
        if (used > 0) emit(used / FRAME);
        sum = envelope = 0;
        floor.reset();
        sampleRate = weight = 0;
    }

    static String time(long ms) {
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d",
                ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000);
    }

    static String cue(int number, long fromMs, long toMs, String text) {
        String line = text.trim().replaceAll("\\s+", " ");
        // Prefer a punctuation break near the middle of wide Chinese subtitles.
        if (line.length() > 22) {
            int mid = line.length() / 2;
            int cut = mid;
            for (int distance = 0; distance <= 5; distance++) {
                int left = mid - distance;
                int right = mid + distance;
                if ("，。！？、；：,.!? ".indexOf(line.charAt(left - 1)) >= 0) { cut = left; break; }
                if ("，。！？、；：,.!? ".indexOf(line.charAt(right - 1)) >= 0) { cut = right; break; }
            }
            if (Character.isLowSurrogate(line.charAt(cut))) cut++;
            line = line.substring(0, cut).trim() + "\n" + line.substring(cut).trim();
        }
        return number + "\n" + time(fromMs) + " --> " + time(toMs) + "\n" + line + "\n\n";
    }
}
