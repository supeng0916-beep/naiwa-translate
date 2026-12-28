package cn.zimu.local;

import java.util.regex.Pattern;

/** Stabilize provisional Chinese text. Never concatenate an old hypothesis with a new one. */
final class Drafts {
    private static final Pattern KANA=Pattern.compile("[ぁ-ヿ]");
    private static final Pattern CJK=Pattern.compile("[一-鿿]");
    private static final Pattern TRAILING=Pattern.compile("[，。！？、,.?!…\\s]+$");
    private String prior="", shown="";
    private long active=-1;

    String preview(long id, String value, Quality mode) {
        if(id!=active) { active=id; prior=shown=""; }
        if(mode==Quality.ACCURATE || value==null || value.isEmpty() ||
            KANA.matcher(value).find() || !CJK.matcher(value).find()) return "";
        String now=TRAILING.matcher(value.trim()).replaceAll("");
        if(now.length()<2) return "";
        String earlier=prior;
        prior=now;
        String stable="";
        if(!earlier.isEmpty()) {
            // Only show a previous reading confirmed by the next pass, or an agreed complete clause.
            if(now.startsWith(earlier)) stable=earlier;
            else {
                int prefix=0;
                while(prefix<earlier.length() && prefix<now.length() &&
                      earlier.charAt(prefix)==now.charAt(prefix)) prefix++;
                if(prefix>=4 && prefix<now.length() && "，。！？ ,".indexOf(now.charAt(prefix))>=0)
                    stable=now.substring(0,prefix);
            }
        }
        String candidate=mode==Quality.FAST && shown.isEmpty() ? now : stable;
        if(candidate.isEmpty() || candidate.equals(shown) || candidate.length()<shown.length())return "";
        if(mode==Quality.BALANCED && !candidate.startsWith(shown)) return "";
        shown=candidate;
        return candidate+"…";
    }
}
