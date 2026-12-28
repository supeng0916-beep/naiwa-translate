package cn.zimu.local;
import java.util.*;

public final class ContextChecks {
    static class Model implements ContextWindow.Model {
        final Map<String,String> single=new HashMap<>(), joined=new HashMap<>();
        final List<String> requests=new ArrayList<>();
        public String independent(String s){return single.getOrDefault(s,"这是单句。");}
        public String[] together(String s){
            requests.add(s);
            if(!joined.containsKey(s))return new String[0];
            return new String[]{joined.get(s)};
        }
    }
    private static ContextWindow.Line line(String src,String text) {
        return new ContextWindow.Line(0,1000,src,text);
    }
    private static void reject(ContextWindow.Line a, ContextWindow.Line b, String bad){
        var out=CaptionAlignment.choose(new ContextWindow.Line[]{a,b},new String[]{bad},false);
        assert out==null:bad;
    }
    public static void main(String[] args)throws Exception {
        Model m=new Model();
        String a="The river was wide.", b="She sat on the bank.", c="The water was cold.";
        m.single.put(a,"河水很宽");
        m.single.put(b,"她坐在银行上");
        m.single.put(c,"水很冷");
        m.joined.put(a+" "+b,"河很宽 她坐在银行上");
        m.joined.put(a+" "+b+" "+c,"河很宽,她坐在岸上,水很冷");
        var w=new ContextWindow("en",m);
        assert w.accept(0,950,a).isEmpty() && w.hasPending();
        var first=w.accept(1850,3300,b);
        assert first.size()==1 && first.get(0).from==0 && first.get(0).to==950;
        var middle=w.accept(4000,5100,c);
        assert middle.size()==1 && middle.get(0).text.equals("她坐在岸上");
        assert middle.get(0).from==1850 && middle.get(0).to==3300;
        assert m.requests.equals(List.of(a+" "+b,a+" "+b+" "+c));
        assert w.flush().text.equals("水很冷");
        assert w.flush()==null && !w.hasPending();
        int n=m.requests.size();
        w.accept(25000,26500,b);
        assert w.flush().text.equals("她坐在银行上") && m.requests.size()==n;
        w.accept(30000,31000,a+" "+b+" "+c);
        assert w.flush().text.equals("河很宽。她坐在岸上。水很冷");
        m.requests.clear();
        w.accept(40000,41000,a);
        assert w.accept(45000,46000,b).size()==1;
        assert w.accept(47000,47500,"").size()==1;
        assert w.flush()==null && m.requests.isEmpty();
        w.accept(50000,51000,a);
        assert w.accept(50200,50600,b).size()==1;
        assert w.flush().from==50200 && m.requests.isEmpty();
        assert ContextWindow.delay(2000,false)==0 && ContextWindow.delay(2000,true)>0;
        assert ContextWindow.delay(6000,true)==0;
        // A timed-out utterance is still context for a nearby successor, never replayed as output.
        m.joined.put(a+" "+b,"河很宽 她坐在岸上");
        w.accept(60000,61000,a);assert w.flush()!=null;
        assert w.accept(62400,63500,b).isEmpty();
        assert w.flush().text.equals("她坐在岸上");
        assert w.flush()==null;
        m.requests.clear();
        w.accept(70000,71500,c);
        var question=w.accept(71800,72000,"Do you like tea?");
        assert question.size()==2 && !w.hasPending();
        var reply=w.accept(73000,73600,"Yes, I do.");
        assert reply.size()==1 && reply.get(0).text.equals("是的。") && m.requests.isEmpty();
        assert w.flush()==null;
        m.single.put("明日は雨が降るかもしれません。","明天可能会下雨了。");
        m.single.put("だから傘を持っていってください。","所以，请给我一把雨伞。");
        m.joined.put("明日は雨が降るかもしれません。だから傘を持っていってください。","明天可能要下雨了,所以请带上你的雨伞。");
        var forward=new ContextWindow("ja",m);
        assert forward.accept(10,1010,"明日は雨が降るかもしれません。").isEmpty();
        assert forward.accept(1950,3100,"だから傘を持っていってください。").get(0).text.equals("明天可能要下雨了。");
        assert forward.flush().text.equals("所以请带上你的雨伞。");
        Thread.currentThread().interrupt();
        try {forward.accept(7200,8300,a);throw new AssertionError("cancelled task was not stopped");}
        catch(InterruptedException expected){Thread.interrupted();}
        assert !forward.hasPending();
        var ja=new ContextWindow("ja",m);
        m.single.put("彼は医者ではありません。","他不是一个医生。");
        m.single.put("看護師です。","我是护士。");
        m.joined.put("彼は医者ではありません。看護師です。","他不是医生,他是一名护士。");
        ja.accept(20,1320,"彼は医者ではありません。");
        assert ja.accept(1930,2950,"看護師です。").get(0).text.equals("他不是医生。");
        assert ja.flush().text.equals("他是一名护士。");
        var one=line("Train 12 arrived.","12号车到了");
        var two=line("Train 34 is late.","34号车晚点了");
        reject(one,two,"34号车到了,12号车晚点了");
        reject(one,two,"12号车到了");
        reject(one,two,"12号车到了,12号车到了");
        reject(line(a,"河水很宽"),line(c,"水很冷"),"河水很宽,水有12度很冷");
        reject(line("I cannot go.","我不能去"),line(c,"水很冷"),"我能去,水很冷");
        reject(line("He works here.","他在这里工作"),line(c,"水很冷"),"他在这里工作,我觉得水很冷");
        reject(line(a,"河水很宽"),line(c,"水很冷"),"河水很宽,水很冷吗？");
        reject(line("Wait.","等等"),line("Take the bus.","请坐公共汽车"),"请坐公共汽车");
        var pair=new ContextWindow.Line[]{line("We start at three.","三点开始"),line("Not at 5.","不是从5开始")};
        assert CaptionAlignment.choose(pair,new String[]{"三点开始 不是六点","三点开始 不是五点"},false)[1].equals("不是五点");
        assert AcousticReview.matchCase(a,"She SAT on the bank.","The river was wide, she sat on the bank.").equals(b);
        assert AcousticReview.matchCase(a,"I visited the USA.","The river was wide. I visited the USA.").equals("I visited the USA.");
        assert AcousticReview.matchCase(a,"She SAT on the bank.","She sat on the bank.").contains("SAT");
        assert AcousticReview.matchCase(a,"She SAT on the bank.","The river was wide. She sat in the bank.").contains("SAT");
        var q=new SpeechQueue();
        assert q.offer(new float[320],true,100,120,280);
        var p=q.poll(); assert p.from==100 && p.to==120 && p.captured==280;
        var times=new ArrayList<Long>();
        LiveSegments seg=new LiveSegments(Quality.ACCURATE,(samples,done,x,y)->{
            assert done && samples.length==(y-x)*16;
            times.add(x);times.add(y);
        });
        float[] sound=new float[320], silence=new float[320];Arrays.fill(sound,.08f);
        for(int k=0;k<2;k++){
            for(int i=0;i<40;i++)seg.push(sound);
            for(int i=0;i<50;i++)seg.push(silence);
        }
        assert times.equals(List.of(0L,920L,1620L,2720L)):times;
        System.out.println("PASS: context, repeated source, original times, lookahead, silence, last cue, dialogue and fallback");
    }
}
