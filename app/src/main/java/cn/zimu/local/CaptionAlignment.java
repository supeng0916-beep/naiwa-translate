package cn.zimu.local;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Align only at model-produced boundaries. No synthesized times, source words or separators. */
final class CaptionAlignment {
    private CaptionAlignment(){}
    private static final Pattern BOUNDARY=Pattern.compile("[。！？!?,，、；;…\\s]+|(?<!\\d)\\.(?!\\d)");
    private static final Pattern DIGITS=Pattern.compile("[0-9]+(?:[.,:][0-9]+)*");
    private static final Pattern CHINESE=Pattern.compile("[一-鿿]");
    private static final Pattern FOREIGN=Pattern.compile("[ぁ-ヿ]|[<>{}]");
    private static final Pattern TRIM=Pattern.compile("[^\\p{L}\\p{N}]");
    private static final Pattern NEGATIVE=Pattern.compile("不(?!仅|但|过|论|错|管|如)|没|从未|无法|不能|并非|没有|禁止|别再|无需");
    private static final Pattern SOURCE_NEG=Pattern.compile(
            "(?i)ません|なかった|ない[。！？、とで]|ではない|じゃない|\\b(?:not|never|cannot|no|nothing|nobody)\\b|n['’]t\\b");
    private static final Pattern PEOPLE=Pattern.compile("[我你他她您]");
    private static final Pattern FIRST=Pattern.compile("私|わたし|僕|ぼく|俺|おれ|自分|(?i)\\b(?:i|we|my|our|us|me)\\b");

    static String tidy(String value){
        String s=SpeechText.clean(value).replace(',','，').replace('?','？').replace('!','！')
            .replaceAll("(?<=[一-鿿])\\.$","。").trim();
        if(s.startsWith("“") && !s.contains("”"))s=s.substring(1);
        if(s.endsWith("”") && !s.contains("“"))s=s.substring(0,s.length()-1);
        return s.trim();
    }

    static boolean losesReference(String known,String proposal) {
        // A weaker subsequent pass must not undo a resolved subject.
        return (known.contains("他") && !proposal.contains("他")) ||
               (known.contains("她") && !proposal.contains("她")) ||
               (!known.contains("我") && proposal.contains("我"));
    }

    private static String numbers(String value){
        Matcher m=DIGITS.matcher(value);
        StringBuilder result=new StringBuilder();
        while(m.find())result.append('/').append(m.group());
        return result.toString();
    }

    private static boolean sameNumbers(String src,String base,String out,String value) {
        if(base.equals(out) && (src.isEmpty() || src.equals(out)))return true;
        // A single digit can be spelled out in a time or quantity, e.g. 8 → 八点.
        if(!out.isEmpty() || src.length()!=2 || (!base.isEmpty() && !src.equals(base)))return false;
        int digit=src.charAt(1)-'0';
        Matcher m=Pattern.compile("(?<![零一二三四五六七八九十百千万])([零一二三四五六七八九])(?=[点时分秒天月年个公里次])").matcher(value);
        return digit>=0 && digit<10 && m.find() && m.group(1).charAt(0)=="零一二三四五六七八九".charAt(digit) && !m.find();
    }

    // LCS of the short normalized lines gives anchors without requiring a literal translation.
    private static int common(String a,String b){
        int[] row=new int[b.length()+1];
        for(int i=0;i<a.length();i++){
            int diag=0;
            for(int j=1;j<row.length;j++){
                int old=row[j];
                row[j]=a.charAt(i)==b.charAt(j-1)?diag+1:Math.max(row[j],row[j-1]);
                diag=old;
            }
        }
        return row[b.length()];
    }

    private static int score(ContextWindow.Line[] group,int index,String s){
        ContextWindow.Line cue=group[index];
        String a=TRIM.matcher(cue.base).replaceAll("");
        String b=TRIM.matcher(s).replaceAll("");
        if(a.isEmpty() || b.isEmpty() || !CHINESE.matcher(s).find() || FOREIGN.matcher(s).find())return -1;
        if(b.length()>a.length()*2+2 || b.length()*2+1<a.length())return -1;
        String digits=numbers(cue.source), oldDigits=numbers(cue.base), newDigits=numbers(s);
        if(!sameNumbers(digits,oldDigits,newDigits,s))return -1;
        if(digits.length()==2 && newDigits.isEmpty())
            a=a.replace(digits.charAt(1),"零一二三四五六七八九".charAt(digits.charAt(1)-'0'));
        boolean negative=NEGATIVE.matcher(s).find();
        boolean explicit=SOURCE_NEG.matcher(cue.source.replace("かもしれません","")).find();
        if(cue.base.contains("可能") && !s.matches(".*(可能|也许|或许|大概|恐怕|说不定).*"))return -1;
        if(s.startsWith("而是") && (index==0 || !group[index-1].base.matches(".*(不是|没有|并不|并非).*")
                || group[index-1].base.contains("如果")))return -1;
        if(explicit && !negative || !negative && NEGATIVE.matcher(cue.base).find())return -1;
        if(negative && !explicit && !NEGATIVE.matcher(cue.base).find()){
            for(int k=0;k<group.length;k++)
                if(k!=index && NEGATIVE.matcher(group[k].base).find())return -1;
        }
        if(s.contains("我") && !cue.base.contains("我") && !FIRST.matcher(cue.source).find()){
            if(!(s.contains("我们") && index+1<group.length && group[index+1].base.contains("我们")))return -1;
        }
        if(index>0 && !PEOPLE.matcher(cue.base).find() &&
                ((s.contains("他") && group[index-1].base.matches(".*(她|母|妈|姐姐|妹妹|女儿).*")) ||
                 (s.contains("她") && group[index-1].base.matches(".*(他|父|爸|哥哥|弟弟|儿子).*"))))return -1;
        if(cue.base.contains("我们") && s.contains("你") && !cue.base.contains("你"))return -1;
        if(cue.base.contains("从") && cue.source.matches("(?i).*\\bfrom\\b.*")){
            int at=cue.base.indexOf('从');
            if(!s.contains(cue.base.substring(at,Math.min(cue.base.length(),at+3))))return -1;
        }
        if(cue.source.contains("彼女") && s.contains("他") && !s.contains("她"))return -1;
        if(s.contains("她") && cue.base.contains("他") || s.contains("他") && cue.base.contains("她"))return -1;
        if((s.contains("他") || s.contains("她")) && !PEOPLE.matcher(cue.base).find() && index==0)return -1;
        int matched=common(a,b);
        if(matched<Math.min(2,a.length()) || matched*5<a.length()+b.length())return -1;
        if(a.length()>6 && b.length()>=4 && a.startsWith(b) && a.length()-b.length()>=2 &&
           !a.substring(b.length()).matches("[了呢啊呀吧吗的！。]+"))return -1;
        // A translated clause that belongs more strongly to an adjacent line is not a safe split.
        for(int k=0;k<group.length;k++){
            if(k==index)continue;
            String neighbor=TRIM.matcher(group[k].base).replaceAll("");
            if(neighbor.equals(b) && !a.equals(b))return -1;
            if(neighbor.length()>2 && common(neighbor,b)>matched+1)return -1;
        }
        return 200*matched/(a.length()+b.length());
    }

    static String[] choose(ContextWindow.Line[] group,String[] alternatives,boolean japanese) {
        if(alternatives==null || group.length<2 || group.length>3)return null;
        for(String raw:alternatives){
            if(raw==null || raw.length()>220 || raw.indexOf('?')>=0 || raw.indexOf('？')>=0)continue;
            String full=tidy(raw);
            List<int[]> cuts=new ArrayList<>();
            Matcher m=BOUNDARY.matcher(full);
            while(m.find()){
                if(m.start()>0 && m.end()<full.length())cuts.add(new int[]{m.start(),m.end()});
            }
            if(cuts.size()<group.length-1 || cuts.size()>12)continue;
            int best=-1;
            String[] result=null;
            int n=group.length;
            for(int i=0;i<cuts.size();i++){
                int[] x=cuts.get(i);
                for(int j=i+1;j<=(n==2?i+1:cuts.size()-1);j++){
                    String[] parts=new String[n];
                    parts[0]=full.substring(0,x[0]);
                    if(n==2)parts[1]=full.substring(x[1]);
                    else{
                        int[] y=cuts.get(j);
                        parts[1]=full.substring(x[1],y[0]);
                        parts[2]=full.substring(y[1]);
                    }
                    int sum=0;
                    for(int k=0;k<n;k++){
                        String p=tidy(parts[k]).replaceFirst("^[.。， ]+","").replaceAll("(?<=[一-鿿])\\s+(?=[一-鿿])","")
                                .replaceAll("(?<=[，。！？])\\s+","").replaceAll("[，、；;。 .]+$","");
                        int fit=score(group,k,p);
                        if(fit<0){sum=-1;break;}
                        sum+=fit;
                        if(japanese && !p.endsWith("！") && !p.endsWith("…"))p+="。";
                        parts[k]=p;
                    }
                    if(sum>best){result=parts;best=sum;}
                }
            }
            if(result!=null)return result;
        }
        return null;
    }
}
