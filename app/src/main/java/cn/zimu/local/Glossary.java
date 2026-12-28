package cn.zimu.local;

import java.text.Normalizer;
import java.util.Locale;

/** Exact, single-line terms only. Never substitute a word inside a longer utterance. */
final class Glossary {
    private Glossary() {}

    static String lookup(String lang, String phrase, boolean screen) {
        if (phrase == null || phrase.length() > 64) return null;
        boolean ja = "ja".equals(lang);
        if (!ja && !"en".equals(lang)) return null;
        String s = Normalizer.normalize(phrase, Normalizer.Form.NFKC).trim();
        if (s.isEmpty() || s.contains("\n") || s.contains("\r")) return null;
        s = s.replaceAll("[ \\t]+", " ").replace('’', '\'').toLowerCase(Locale.ROOT);
        if (screen) {
            String label = ja ? japaneseLabel(s) : englishLabel(s);
            if (label != null) return label;
        }
        String end = "";
        if (s.endsWith("?") || s.endsWith("!") || s.endsWith(".") || s.endsWith("。")) {
            end = s.endsWith("?") ? "？" : s.endsWith("!") ? "！" : "。";
            s = s.substring(0, s.length() - 1).trim();
        }
        // An explicit question must never fall through to an affirmative answer.
        if (ja) {
            if (s.equals("大丈夫ですか") || s.equals("大丈夫か") || "？".equals(end) && s.equals("大丈夫"))
                return "没事吧？";
            if (s.equals("わかりましたか") || s.equals("分かりましたか")) return "明白了吗？";
            if ("？".equals(end)) return null;
        } else {
            if (s.equals("are you okay") || s.equals("are you ok")) return "你还好吗？";
            if ("？".equals(end)) return switch (s) {
                case "okay", "ok" -> "可以吗？";
                case "really" -> "真的吗？";
                default -> null;
            };
        }
        String text = ja ? japaneseReply(s) : englishReply(s);
        return text == null ? null : text + end;
    }

    private static String japaneseReply(String s) {
        return switch (s) {
            case "こんにちは" -> "你好";
            case "おはよう", "おはようございます" -> "早上好";
            case "こんばんは" -> "晚上好";
            case "おやすみ", "おやすみなさい" -> "晚安";
            case "ありがとう", "どうもありがとう" -> "谢谢";
            case "ありがとうございます", "ありがとうございました", "どうもありがとうございます" -> "谢谢您";
            case "どういたしまして" -> "不客气";
            case "すみません" -> "不好意思";
            case "ごめん", "ごめんなさい", "申し訳ありません" -> "对不起";
            case "さようなら", "またね" -> "再见";
            case "わかりました", "分かりました", "わかった", "分かった" -> "明白了";
            case "わかりません", "分かりません" -> "我不明白";
            case "なるほど" -> "原来如此";
            case "大丈夫", "大丈夫です" -> "没事";
            case "大丈夫じゃない", "大丈夫ではありません" -> "有问题";
            case "はい" -> "是";
            case "いいえ" -> "不是";
            default -> null;
        };
    }

    private static String englishReply(String s) {
        return switch (s) {
            case "hi", "hello" -> "你好";
            case "good morning" -> "早上好";
            case "good afternoon" -> "下午好";
            case "good evening" -> "晚上好";
            case "good night" -> "晚安";
            case "thanks", "thank you" -> "谢谢";
            case "thank you very much", "thanks a lot" -> "非常感谢";
            case "you're welcome", "you are welcome" -> "不客气";
            case "sorry", "i'm sorry", "i am sorry" -> "对不起";
            case "goodbye", "bye", "see you" -> "再见";
            case "okay", "ok" -> "好的";
            case "yes" -> "是";
            case "no" -> "不";
            case "i'm okay", "i'm ok", "i am okay", "i am ok" -> "我没事";
            case "i see", "got it" -> "明白了";
            default -> null;
        };
    }

    private static String japaneseLabel(String s) {
        return switch (s) {
            case "設定" -> "设置";
            case "再生", "動画を再生" -> "播放";
            case "一時停止" -> "暂停";
            case "再開" -> "继续";
            case "停止" -> "停止";
            case "音量" -> "音量";
            case "字幕" -> "字幕";
            case "全画面" -> "全屏";
            case "戻る" -> "返回";
            case "次へ" -> "下一步";
            case "前へ" -> "上一步";
            case "保存" -> "保存";
            case "キャンセル" -> "取消";
            case "確認", "ok" -> "确认";
            case "閉じる" -> "关闭";
            case "検索" -> "搜索";
            case "削除" -> "删除";
            case "いいえ" -> "否";
            default -> null;
        };
    }

    private static String englishLabel(String s) {
        return switch (s) {
            case "settings" -> "设置";
            case "play", "play video" -> "播放";
            case "pause" -> "暂停";
            case "resume" -> "继续";
            case "stop" -> "停止";
            case "volume" -> "音量";
            case "subtitles", "captions", "closed captions" -> "字幕";
            case "full screen", "fullscreen" -> "全屏";
            case "back" -> "返回";
            case "next" -> "下一步";
            case "previous" -> "上一步";
            case "save" -> "保存";
            case "cancel" -> "取消";
            case "confirm", "ok" -> "确认";
            case "close" -> "关闭";
            case "search" -> "搜索";
            case "delete" -> "删除";
            case "no" -> "否";
            default -> null;
        };
    }
}
