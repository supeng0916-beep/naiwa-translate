package cn.zimu.local;

import static java.nio.charset.StandardCharsets.UTF_8;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

// Standalone smoke test only. Never compile this class into the app.
public final class NaiwaLLM {
    static { System.loadLibrary("naiwallm"); }
    private static native long open(byte[] path, int threads);
    private static native byte[] generate(long handle, byte[] prompt, int maxTokens);
    private static native void close(long handle);
    private static native void cancel(long handle);

    private static byte[] prepare(String context, String s) {
        return ("<｜hy_begin▁of▁sentence｜><｜hy_User｜>" + context +
                "\n参考上面的信息，把下面的文本翻译成中文，注意不需要翻译上文，也不要额外解释：\n" +
                s + "<｜hy_Assistant｜>").getBytes(UTF_8);
    }
    private static String translate(long h, byte[] prompt) {
        String result = new String(generate(h, prompt, 96), UTF_8);
        System.out.println(result);
        check(result.codePoints().anyMatch(cp -> cp >= 0x4e00 && cp <= 0x9fff));
        return result;
    }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        check(open(new byte[0], 4) == 0);
        check(open("nonexistent.gguf".getBytes(UTF_8), 4) == 0);
        long h = open(args[0].getBytes(UTF_8), 4);
        check(h > 0);
        byte[] a = prepare("I went to the bank to get some cash.", "It was closed.");
        byte[] b = prepare("電車はもう出たよ。", "じゃあ、次のに乗ろう。");
        byte[] c = prepare("We are making a movie. ".repeat(30), "Take it from the top.");
        try {
            check(generate(h,null,128).length == 0);
            check(generate(h,new byte[17000],128).length == 0);
            check(generate(h,a,257).length == 0);
            check(generate(h,a,1).length == 0);
            String first = translate(h,a);
            translate(h,b);
            check(translate(h,a).equals(first));
            check(translate(h,a).equals(first));
            translate(h,c);
            check(generate(h,prepare("ABC ".repeat(1600),"Hello"),128).length == 0);
            FutureTask<byte[]> future = new FutureTask<>(() -> generate(h,prepare("Mouse. ".repeat(200),"Hi."),96));
            new Thread(future).start();
            Thread.sleep(40);
            cancel(h);
            check(future.get(10, TimeUnit.SECONDS).length == 0);
            check(generate(h,a,128).length == 0);
        } finally {
            close(h);
        }
        close(h);
        cancel(h);
        check(generate(h,a,64).length == 0);
        System.out.println("JNI smoke OK");
    }
}
