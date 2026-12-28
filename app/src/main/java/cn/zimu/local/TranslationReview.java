package cn.zimu.local;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only consult alternate model outputs when a checkable part of a finished utterance may be missing. */
final class TranslationReview {
    private static final Pattern ORIGIN=Pattern.compile(
            "(?i)\\b(?:bus|train|subway|metro|taxi|flight|ferry|tram|coach|plane|boat|shuttle)\\s+from\\b(?!.*\\bto\\b)");
    private static final Pattern EN_NEGATION=Pattern.compile(
            "(?i)(?:\\b(?:not|never|cannot|no|nothing|nobody)\\b|n['’]t\\b)(?!\\s+(?:only|until|wonder)\\b)");
    private static final Pattern JA_NEGATION=Pattern.compile("ません|なかった|ない[。！？、]|じゃない|ではない");
    private static final Pattern NEGATION=Pattern.compile("[不没无未非别莫勿休免禁难拒错否甭缺]");
    private static final Pattern NUMBER=Pattern.compile("[0-9]+");
    private static final Pattern CHINESE=Pattern.compile("[一-鿿]");
    private static final Pattern KANA=Pattern.compile("[ぁ-ヿ]");

    private final boolean origin, negative;
    private final String source;
    TranslationReview(String text,boolean japanese) {
        source=text;
        origin=!japanese && ORIGIN.matcher(text).find();
        negative=(japanese ? JA_NEGATION : EN_NEGATION).matcher(text).find();
    }

    boolean needsReview(String value) {
        if(origin && !value.contains("从"))return true;
        if(negative && !NEGATION.matcher(value).find())return true;
        if(KANA.matcher(value).find())return true;
        return !hasNumbers(value);
    }

    private boolean hasNumbers(String value) {
        Matcher numbers=NUMBER.matcher(source);
        while(numbers.find()) {
            String number=numbers.group();
            if(number.length()<2)continue; // small numbers commonly use Chinese characters.
            Matcher translations=NUMBER.matcher(value);
            boolean found=false;
            while(translations.find()) if(translations.group().equals(number)) {found=true;break;}
            if(!found)return false;
        }
        return true;
    }

    String select(String original, String[] candidates) {
        // Keep the original if no translation preserves all constraints. Never manufacture missing words.
        if(!needsReview(original))return original;
        for(String candidate:candidates) {
            candidate=SpeechText.clean(candidate);
            if(candidate.length()*2<original.length() || !CHINESE.matcher(candidate).find() || needsReview(candidate))
                continue;
            if(!negative && NEGATION.matcher(original).find() != NEGATION.matcher(candidate).find())continue;
            return candidate;
        }
        return original;
    }
}
