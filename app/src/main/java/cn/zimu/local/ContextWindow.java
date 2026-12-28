package cn.zimu.local;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** One session, on the inference thread. Only recognized text crosses a segment boundary. */
final class ContextWindow {
    interface Model {
        String independent(String source) throws Exception;
        String[] together(String source) throws Exception;
    }
    static final class Line {
        final long from, to;
        final String source, base;
        String text;
        Line(long from,long to,String source,String base){
            this.from=from; this.to=to; this.source=source;
            this.text=this.base=base;
        }
    }

    static final long GAP=2300;
    static final long WAIT=1350, MAX_WAIT=5400;
    static final Pattern QUESTION=Pattern.compile("[?？]|(?:ですか|ますか|でしょうか|ませんか|なのか|だろうか)[。！!]*$");
    private static final Pattern REPLY=Pattern.compile(
        "(?i)^(?:(?:yes|no|yeah|nope|okay|sure|right|sorry|well)[,!. ]|(?:はい|いいえ|いや|うん|そうですね)[、。！ ])");
    private static final Pattern JA_OPEN=Pattern.compile(
        "(?:ので|けれども|けれど|ないと|なければ|ても|たら|ですが|けど|なのに|ながら|ために|だが|だけど|でしたが|ますが|ましたが|なら|というのは)[。．.]*$");
    private static final Pattern EN_OPEN=Pattern.compile(
        "(?i)^(?:if|unless|even if|because|although|when|while|before|after|as soon as|in case|since|even though)\\b[^,;]+[.]?$");
    private final String lang;
    private final boolean japanese;
    private final Model model;
    private Line left, pending;
    private long questionEnd=-1;

    ContextWindow(String lang, Model model) {
        this.lang=lang;
        japanese="ja".equals(lang);
        this.model=model;
    }

    boolean hasPending(){return pending!=null;}

    /** Time since acquisition, not since recognition. Silence must release a last line promptly. */
    static long delay(long age,boolean speaking) {
        return Math.max(0,(speaking?MAX_WAIT:WAIT)-Math.max(0,age));
    }

    List<Line> accept(long from,long to,String raw) throws Exception {
        List<Line> out=new ArrayList<>(2);
        String source=raw==null?"":raw.trim().replaceAll("[\\r\\n]+"," ");
        if(source.isEmpty()){
            emit(out);left=null;questionEnd=-1;
            return out;
        }
        check();
        boolean question=QUESTION.matcher(source).find();
        String single=shortAnswer(source,from);
        questionEnd=question?to:-1;
        if(single==null)single=within(source,question);
        check();
        if(single==null || single.trim().isEmpty()){
            emit(out);left=null;return out;
        }
        Line here=new Line(from,to,source,CaptionAlignment.tidy(single));
        boolean separate=question || REPLY.matcher(source).find() || Glossary.lookup(lang,source,false)!=null ||
                source.length()>(japanese?85:260);
        Line last=pending!=null?pending:left;
        if(separate || (last!=null && (from<last.to || from-last.to>GAP))){
            emit(out);left=null;
        }
        if(separate){
            out.add(here);
            return out;
        }
        // Pending may already have a reading informed by its left neighbor. A third line
        // can resolve it further, but a later pair must not silently discard that information.
        if(pending!=null || left!=null) {
            Line prior=pending!=null?pending:left;
            boolean continues=open(prior.source);
            String[] joint=null;
            if(pending!=null && left!=null && !continues && !open(here.source)) joint=join(left,pending,here);
            boolean triple=joint!=null;
            if(!triple)joint=join(prior,here);
            if(joint!=null) {
                int k=joint.length-2;
                if(pending!=null && (continues || pending.text.equals(pending.base)
                        || (triple && !CaptionAlignment.losesReference(pending.text,joint[k])))){
                    pending.text=joint[k];
                }
                if(pending!=null && continues && ((pending.text.startsWith("因为") && joint[k+1].startsWith("所以"))
                        || pending.text.startsWith("如果"))){
                    pending.text=pending.text.replaceFirst("[。,.，]*$","，");
                }
                here.text=joint[k+1];
            }
        }
        emit(out);
        pending=here;
        return out;
    }

    // Several short sentences may arrive in one breath. Keep their original single cue.
    private String within(String source,boolean question) throws Exception {
        List<String> units=SpeechText.units(source,japanese);
        if(!question && units.size()>=2 && units.size()<=3) {
            Line[] group=new Line[units.size()];
            for(int i=0;i<units.size();i++){
                String part=units.get(i);
                if(Glossary.lookup(lang,part,false)!=null || REPLY.matcher(part).find())
                    return model.independent(source);
                check();
                group[i]=new Line(0,0,part,CaptionAlignment.tidy(model.independent(part)));
            }
            String[] aligned=join(group);
            if(aligned!=null) {
                StringBuilder out=new StringBuilder();
                for(String line:aligned)SpeechText.append(out,line);
                return out.toString();
            }
        }
        return model.independent(source);
    }

    private String shortAnswer(String source,long from){
        if(japanese || questionEnd<0 || from<questionEnd || from-questionEnd>GAP)return null;
        // English auxiliary-only replies affirm/deny the question; 'do' is not a new action.
        String s=source.replace('’','\'').trim();
        if(s.matches("(?i)yes[, ]+i (do|did|am|have)[.!]*"))return "是的。";
        if(s.matches("(?i)no[, ]+i (don't|didn't|haven't|do not|did not|have not)[.!]*"))return "不。";
        return null;
    }
    private boolean open(String source) { return open(source,japanese); }
    static boolean open(String source,boolean japanese) {
        return source.endsWith(",") || source.endsWith("、") ||
               (japanese?JA_OPEN:EN_OPEN).matcher(source).find();
    }
    private String[] join(Line... group) throws Exception {
        StringBuilder input=new StringBuilder();
        for(int i=0;i<group.length;i++){
            String s=group[i].source;
            if(i>0 && !japanese){
                input.append(' ');
                if(open(group[i-1].source) && s.matches("(?:We|He|She|It|They|You|The|There|This|That)\\b.*"))
                    s=Character.toLowerCase(s.charAt(0))+s.substring(1);
            }
            boolean more=i+1<group.length;
            if(more && open(s))s=s.replaceFirst("[、。,.，]+$","")+(japanese?"、":",");
            else if(more && !s.matches(".*[。.!！…]$"))s+=japanese?"。":".";
            input.append(s);
        }
        check();
        String[] candidates;
        try{candidates=model.together(input.toString());}
        catch(IllegalStateException badWindow){return null;}
        check();
        return CaptionAlignment.choose(group,candidates,japanese);
    }
    private void emit(List<Line> out) {
        if(pending==null)return;
        out.add(pending);
        left=pending;pending=null;
    }
    /** An idle timeout commits the caption once, keeping it as context only while nearby. */
    Line flush() {
        if(pending==null)return null;
        left=pending;pending=null;
        return left;
    }
    private static void check() throws InterruptedException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
}
