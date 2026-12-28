package cn.zimu.local;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Preserve clauses inside a sentence. Keep a question and its reply in distinct translation requests. */
final class SpeechText {
    private static final Pattern TOKENS=Pattern.compile("(?i)<(?:pad|unk|/?s)>|>>cmn_Han[st]<<");
    private static final Pattern ABBREVIATION=Pattern.compile(
            "(?i).*(?:\\b(?:mr|mrs|ms|dr|prof|st|vs|e\\.g|i\\.e)|\\b[a-z](?:\\.[a-z])*)\\.$");
    private SpeechText(){}

    static String clean(String value){
        return value==null ? "" : TOKENS.matcher(value).replaceAll("").trim();
    }

    static List<String> units(String input, boolean japanese){
        ArrayList<String> units=new ArrayList<>();
        int start=0;
        for(int i=0;i<input.length();i++){
            char c=input.charAt(i);
            boolean boundary="?!！？".indexOf(c)>=0;
            if(c=='.' && !japanese && i+1<input.length() && Character.isWhitespace(input.charAt(i+1))
                && !ABBREVIATION.matcher(input.substring(start,i+1)).matches()) boundary=true;
            if(c=='。') {
                // Keep related declarative Japanese clauses together for pronoun resolution.
                String before=input.substring(start,i).trim();
                boundary=!japanese || before.length()<=4 || before.length()>38 || before.endsWith("ですか") ||
                        before.endsWith("ますか") || before.indexOf('。')>=0;
            }
            if(!boundary)continue;
            while(i+1<input.length() && "?!！？。…”」".indexOf(input.charAt(i+1))>=0)i++;
            String part=input.substring(start,i+1).trim();
            if(!part.isEmpty())units.add(part);
            start=i+1;
        }
        String rest=input.substring(start).trim();
        if(!rest.isEmpty()) units.add(rest);
        return units;
    }

    static void append(StringBuilder out,String text) {
        if(text==null||text.isEmpty())return;
        if(out.length()>0 && "。？！…!?.".indexOf(out.charAt(out.length()-1))<0)out.append('。');
        out.append(text);
    }
}
