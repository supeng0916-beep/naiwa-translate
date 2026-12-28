package cn.zimu.local;

import android.icu.text.Transliterator;
import java.io.File;
import java.nio.charset.StandardCharsets;

/** One Marian translator per source language. No network or Google Play dependency. */
final class NativeMT implements AutoCloseable {
    private long handle;
    private final Transliterator simplified;
    private static native long openModel(byte[] path, boolean english, boolean useHant);
    private static native byte[] infer(long handle, byte[] text, int beam, int mode);
    private static native void releaseModel(long handle);

    static {
        System.loadLibrary("zimumt");
    }

    NativeMT(File modelDir) {
        this(modelDir, modelDir.getName());
    }

    NativeMT(File modelDir, String lang) {
        if (!"ja".equals(lang) && !"en".equals(lang))
            throw new IllegalArgumentException("请选择日语或英语");
        Transliterator icu = null;
        try {
            Transliterator candidate = Transliterator.getInstance("Traditional-Simplified");
            if ("简体中文".equals(candidate.transliterate("簡體中文"))) icu = candidate;
        } catch (RuntimeException | LinkageError unavailable) {
            // Some system images omit transliteration data. The model also provides a direct Hans path.
        }
        simplified = icu;
        handle = openModel(modelDir.getAbsolutePath().getBytes(StandardCharsets.UTF_8), "en".equals(lang), icu != null);
        if (handle == 0) throw new IllegalStateException("离线翻译模型加载失败");
    }

    String simplify(String text) {
        return simplified==null || text.isEmpty()?text:simplified.transliterate(text);
    }

    String translate(String text) {
        return translate(text, 2);
    }

    synchronized String translate(String text, int beamSize) {
        if (handle == 0) throw new IllegalStateException("翻译已停止");
        if (text == null || text.trim().isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String line : text.split("[\\r\\n]+")) {
            String phrase = line.trim();
            if (phrase.isEmpty()) continue;
            byte[] bytes = infer(handle, phrase.getBytes(StandardCharsets.UTF_8), beamSize, 0);
            String result = new String(bytes, StandardCharsets.UTF_8).trim();
            if (result.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(result);
        }
        return simplified == null ? out.toString() : simplified.transliterate(out.toString());
    }

    String[] alternatives(String line) {
        return candidates(line, 4, 1);
    }

    String[] contextual(String line, int beam) {
        return candidates(line, beam, 2);
    }

    private synchronized String[] candidates(String line, int beam, int mode) {
        if (handle == 0) throw new IllegalStateException("翻译已停止");
        byte[] bytes = infer(handle, line.getBytes(StandardCharsets.UTF_8), beam, mode);
        String result = new String(bytes, StandardCharsets.UTF_8);
        if (simplified != null) result = simplified.transliterate(result);
        return result.split("\n");
    }

    @Override public synchronized void close() {
        if (handle != 0) {
            releaseModel(handle);
            handle = 0;
        }
    }
}
