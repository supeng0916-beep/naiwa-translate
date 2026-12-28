package cn.zimu.local;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;

import android.content.res.AssetManager;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Reuse the loaded SenseVoiceSmall model across successive mono, 16 kHz PCM windows. */
public final class Speech implements AutoCloseable {
    private static final int RATE = 16_000;
    private static final Pattern METADATA = Pattern.compile("<\\|[^|>]+\\|>");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]");
    private static final Pattern JA_GAP = Pattern.compile(
            "(?<=[ぁ-ヿ一-鿿]) +(?=[ぁ-ヿ一-鿿、。！？])");
    private final boolean japanese;
    private OfflineRecognizer recognizer;

    public Speech(AssetManager assets, String lang) {
        if (!"ja".equals(lang) && !"en".equals(lang)) {
            throw new IllegalArgumentException("请先选择日语或英语");
        }
        japanese = "ja".equals(lang);
        OfflineRecognizerConfig config = new OfflineRecognizerConfig();
        OfflineModelConfig models = config.getModelConfig();
        models.setProvider("cpu");
        models.setNumThreads(Math.min(3, Runtime.getRuntime().availableProcessors()));
        models.setTokens("models/asr/tokens.txt");
        OfflineSenseVoiceModelConfig sense = models.getSenseVoice();
        sense.setModel("models/asr/model.int8.onnx");
        sense.setLanguage(lang);
        sense.setUseInverseTextNormalization(true);
        recognizer = new OfflineRecognizer(assets, config);
    }

    public synchronized String recognize(float[] mono16k) {
        if (recognizer == null) throw new IllegalStateException("语音识别已停止");
        if (mono16k == null || mono16k.length < RATE / 10) return "";
        // A forced language can make even digital silence decode as a word.
        double energy = 0;
        for (float x : mono16k) energy += x * x;
        if (!Double.isFinite(energy) || energy < mono16k.length * 0.0005 * 0.0005) return "";
        // Give the first short partial a synthetic end without waiting for more input.
        if (mono16k.length <= RATE * 3 / 2) {
            mono16k = Arrays.copyOf(mono16k, mono16k.length + 160 * RATE / 1000);
        }
        return infer(mono16k);
    }

    synchronized long benchmark() {
        float[] silence = new float[RATE];
        infer(silence);
        long start = System.nanoTime();
        infer(silence);
        return (System.nanoTime() - start) / 1_000_000;
    }

    private String infer(float[] mono16k) {
        OfflineStream stream = recognizer.createStream();
        try {
            stream.acceptWaveform(mono16k, RATE);
            recognizer.decode(stream);
            String text = recognizer.getResult(stream).getText();
            text = METADATA.matcher(text).replaceAll("").trim();
            if (!WORD.matcher(text).find()) return "";
            return japanese ? JA_GAP.matcher(text).replaceAll("") : text;
        } finally {
            stream.release();
        }
    }

    @Override public synchronized void close() {
        if (recognizer != null) {
            recognizer.release();
            recognizer = null;
        }
    }
}
