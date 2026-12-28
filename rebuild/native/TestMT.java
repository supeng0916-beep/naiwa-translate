package cn.zimu.local;
import java.io.File;

/** Local smoke test for the compiled JNI module on a host JVM or dedicated emulator. */
public final class TestMT {
    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("Usage: TestMT MODEL_DIR en|ja [beam]");
        int beam = args.length > 2 ? Integer.parseInt(args[2]) : 2;
        String[] samples = "ja".equals(args[1]) ? new String[]{
            "こんにちは。", "今日はいい天気です。", "駅はどこですか。",
            "こんにちは。\n駅はどこですか。", "設定", "このボタンを押してください。", "ありがとう。", "明日は雨が降るかもしれません。"
        } : new String[]{
            "Good morning.", "The weather is very nice today.", "Where is the train station?",
            "Good morning!\nWhere is the train station?", "Settings", "Please press this button.", "Thank you.", "It might rain tomorrow."
        };
        long start = System.nanoTime();
        NativeMT mt = new NativeMT(new File(args[0]), args[1]);
        try (NativeMT resource = mt) {
            System.out.println("Open " + (System.nanoTime() - start) / 1000000 + " ms");
            if (!mt.translate("  \n").isEmpty()) throw new AssertionError("Whitespace rejected");
            for (String sample : samples) {
                start = System.nanoTime();
                String result = mt.translate(sample, beam);
                System.out.println(((System.nanoTime() - start) / 1000000) + " ms  " + sample + " → " + result);
                if (!result.matches("(?s).*[一-鿿].*")) throw new AssertionError("No Chinese characters");
            }
        }
        mt.close();
        try {
            mt.translate("closed");
            throw new AssertionError("Use after close was accepted");
        } catch (IllegalStateException ok) { }
        System.out.println("PASS");
    }
}
