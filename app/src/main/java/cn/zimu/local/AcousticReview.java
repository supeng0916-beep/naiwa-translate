package cn.zimu.local;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Limit the second English recognition pass to ambiguous mid-sentence capitalization. */
final class AcousticReview {
    interface Recognizer { String recognize(float[] pcm); }
    private static final Pattern WORD=Pattern.compile("[a-zA-Z0-9]+");
    private static final Pattern CAPITAL=Pattern.compile("(?<=\\s)[A-Z]{2,8}\\b");
    private static final int LIMIT=8*16000;
    private long lastEnd;
    private String prior;
    private float[] audio;

    void clear(){audio=null;prior=null;}

    String review(long start,long end,float[] current,String source,Recognizer recognizer) {
        if(source.isEmpty()){clear();return "";}
        String result=source;
        if(audio!=null && start>=lastEnd && start-lastEnd<=ContextWindow.GAP &&
                audio.length+current.length<=LIMIT && CAPITAL.matcher(source).find()){
            float[] pair=java.util.Arrays.copyOf(audio,audio.length+current.length);
            System.arraycopy(current,0,pair,audio.length,current.length);
            String again=recognizer.recognize(pair);
            result=matchCase(prior,source,again);
        }
        // At most one previous utterance per engine, released on idle or stop.
        audio=current.length<LIMIT?current:null;
        prior=result;
        lastEnd=end;
        return result;
    }
    private static List<String> words(String s) {
        ArrayList<String> r=new ArrayList<>();
        Matcher m=WORD.matcher(s);
        while(m.find())r.add(m.group());
        return r;
    }
    static String matchCase(String before,String current,String joined){
        List<String> prev=words(before), one=words(current), both=words(joined);
        int offset=both.size()-one.size();
        if(one.size()<3 || offset<1 || prev.isEmpty())return current;
        for(int i=1;i<=Math.min(2,prev.size());i++)
            if(i>offset || !prev.get(prev.size()-i).equalsIgnoreCase(both.get(offset-i)))return current;
        StringBuffer revised=new StringBuffer();
        Matcher m=WORD.matcher(current);
        for(int i=0;m.find();i++){
            String old=m.group(), word=both.get(offset+i);
            if(!word.equalsIgnoreCase(old))return current;
            // Only the case can change. Original punctuation, numbers and word order stay intact.
            if(i>0 && old.matches("[A-Z]{2,8}") && word.matches("[a-z]+"))
                m.appendReplacement(revised,word);
        }
        return m.appendTail(revised).toString();
    }
}
