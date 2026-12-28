package cn.zimu.local;

import cn.zimu.local.ContextWindow.Line;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Up to one adjacent past cue and two new cues. Never use generated words as source text. */
final class DialogueWindow {
    interface Generator { String complete(String prompt, int budget); }
    private static final String BEGIN="<｜hy_begin▁of▁sentence｜><｜hy_User｜>";
    private static final String END="<｜hy_Assistant｜>";
    private static final String DIALOG="将以下对话逐句翻译为简体中文，注意保留每行编号，不要额外解释：\n\n";
    private static final String SINGLE="将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\n";
    private static final Pattern ROW=Pattern.compile("^\\[([123])]\\s*(.+)$");
    private static final Pattern INVALID=Pattern.compile("[\\[\\]<>｜\\uFFFDぁ-ヿ\\p{Cntrl}]|(?:以下是|译文[：:]|翻译[：:]|原文[：:]|保留每行编号|额外解释)|(.{3,})\\1\\1");
    private static final Pattern HAN=Pattern.compile("[一-鿿]");
    private static final Pattern NUMBER=Pattern.compile("\\d+");
    private final Generator generator;
    private final ContextWindow.Model model;
    private final String lang;
    private final boolean ja;
    private Line prior,pending;
    private int strong,basic;

    DialogueWindow(String lang,ContextWindow.Model model,Generator generator){
        this.lang=lang;
        this.ja="ja".equals(lang);
        this.model=model;
        this.generator=generator;
    }

    boolean hasPending(){return pending!=null;}
    String summary(){return "混元 "+strong+" 条"+(basic>0?"，基础模型 "+basic+" 条":"");}

    List<Line> accept(long from,long to,String raw) throws Exception {
        check();
        List<Line> out=new ArrayList<>(2);
        String s=raw==null?"":raw.replaceAll("[\\p{Cntrl}\\s]+"," ").trim();
        Line last=pending!=null?pending:prior;
        if(s.isEmpty() || (last!=null && (from<last.to || from-last.to>ContextWindow.GAP))){
            if(pending!=null)out.add(flush());
            prior=null;
            if(s.isEmpty())return out;
        }
        Line here=new Line(from,to,s,"");
        // Save a new question or unfinished conditional for its own answer or conclusion.
        if(pending!=null && leads(s) && !leads(pending.source))out.add(flush());
        if(pending==null){
            pending=here;
        }else{
            render(pending,here);
            out.add(pending);
            out.add(here);
            pending=null;
            prior=here;
        }
        return out;
    }

    Line flush() throws Exception {
        if(pending==null)return null;
        render(pending);
        prior=pending;
        pending=null;
        return prior;
    }

    private boolean open(String s){return ContextWindow.open(s,ja);}
    private boolean leads(String s){return open(s)||ContextWindow.QUESTION.matcher(s).find();}
    private void render(Line... fresh) throws Exception {
        check();
        int offset=prior!=null && !leads(fresh[0].source) && prior.source.length()<=(ja?90:270)?1:0;
        Line[] batch=new Line[offset+fresh.length];
        if(offset!=0)batch[0]=prior;
        System.arraycopy(fresh,0,batch,offset,fresh.length);
        String[] results=batch.length==1?null:group(batch);
        check();
        if(results==null && offset!=0 && fresh.length>1){
            results=group(fresh);
            offset=0;
        }
        // Coupled clauses must be committed together. Combining one independent retry
        // with half of a different translation can silently change the speaker.
        boolean linked=fresh.length==2 && open(fresh[0].source);
        boolean question=fresh.length==2 && ContextWindow.QUESTION.matcher(fresh[0].source).find();
        if(linked && results!=null){
            String first=results[offset],second=results[offset+1];
            if(first.matches(".*(?:所以|因此|于是).+[。！]$") ||
               (ja && second.contains("我") && !first.contains("我") &&
                 !(fresh[0].source+fresh[1].source).matches(".*(私|わたし|僕|ぼく|俺|おれ|自分).*") &&
                 prior!=null && prior.text.matches(".*[他她].*")))results=null;
            else results[offset]=first.replaceFirst("[。…，,、.]+$","")+"，";
        }
        List<Line> backup=null;
        for(int i=0;i<fresh.length;i++){
            check();
            Line cue=fresh[i];
            String text=results==null?null:results[offset+i];
            if(text==null && !linked && !question && !open(cue.source)){
                String answer=generator.complete(BEGIN+SINGLE+plain(cue.source)+END,budget(cue.source.length()));
                text=validate(cue.source,answer);
                check();
            }
            if(open(cue.source) && i+1==fresh.length)text=null;
            if(text!=null){
                cue.text=text;
                strong++;
            }else{
                if(backup==null)backup=backup(batch);
                for(Line old:backup)if(old.from==cue.from && old.to==cue.to)cue.text=old.text;
                if(cue.text.isEmpty())cue.text=model.independent(cue.source);
                if(cue.text==null || cue.text.trim().isEmpty())throw new IllegalStateException("翻译未生成字幕");
                basic++;
            }
        }
    }
    private List<Line> backup(Line[] lines) throws Exception {
        ContextWindow fallback=new ContextWindow(lang,model);
        List<Line> out=new ArrayList<>();
        for(Line l:lines)out.addAll(fallback.accept(l.from,l.to,l.source));
        Line last=fallback.flush();
        if(last!=null)out.add(last);
        return out;
    }

    private String[] group(Line[] batch) throws InterruptedException {
        StringBuilder input=new StringBuilder(BEGIN).append(DIALOG);
        int chars=0;
        for(int i=0;i<batch.length;i++){
            if(i>0)input.append('\n');
            input.append('[').append(i+1).append("] ").append(plain(batch[i].source));
            chars+=batch[i].source.length();
        }
        check();
        String response=generator.complete(input.append(END).toString(),budget(chars));
        if(response==null || response.length()>1400)return null;
        String[] rows=response.trim().split("\\r?\\n");
        if(rows.length!=batch.length)return null;
        String[] out=new String[batch.length];
        for(int i=0;i<rows.length;i++){
            Matcher m=ROW.matcher(rows[i].trim());
            if(!m.matches() || !m.group(1).equals(""+(i+1)))return null;
            out[i]=validate(batch[i].source,m.group(2));
            if(out[i]==null)return null;
            for(int j=0;j<i;j++)if(out[j].equals(out[i]) && !batch[i].source.equals(batch[j].source))return null;
        }
        return out;
    }

    private static String plain(String s){
        return s.replace('<','＜').replace('>','＞').replace('[','【').replace(']','】').replace('｜','|');
    }
    private int budget(int chars){return Math.min(240,48+chars*(ja?2:1));}
    private static String numbers(String text){
        Matcher m=NUMBER.matcher(text);
        StringBuilder s=new StringBuilder();
        while(m.find())s.append('/').append(m.group());
        return s.toString();
    }
    private String validate(String source,String raw){
        if(raw==null || raw.length()>Math.max(28,source.length()*(ja?3:1)+15)
                || INVALID.matcher(raw).find() || !HAN.matcher(raw).find())return null;
        String s=CaptionAlignment.tidy(raw);
        if(s.isEmpty() || s.equals(source) || s.endsWith("："))return null;
        if(source.matches(".*[?？]$") && !s.matches(".*[？吗呢][。]?$"))return null;
        if(!ContextWindow.QUESTION.matcher(source).find() && s.endsWith("？") &&
                !(ja && source.matches(".*(?:か|の)[。]?$")))return null;
        String nums=numbers(source),output=numbers(s);
        if(nums.isEmpty() && !output.isEmpty() &&
            !source.matches("(?i).*(?:[〇零一二三四五六七八九十百千万億]|\\b(?:zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|\\w+teen|\\w+ty|hundred|thousand|million|billion|noon|midnight|first|second|third|\\w+th)\\b).*"))return null;
        if(!nums.isEmpty() && !output.equals(nums)){
            if(!output.isEmpty() || nums.length()!=2 || !s.matches(".*(?<![零一二三四五六七八九十百千万])"+
                    "零一二三四五六七八九".charAt(nums.charAt(1)-'0')+"(?![零一二三四五六七八九十百千万]).*"))
                return null;
        }
        return new TranslationReview(source.replace("かもしれません",""),ja).needsReview(s)?null:s;
    }
    private static void check() throws InterruptedException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
    }
}
