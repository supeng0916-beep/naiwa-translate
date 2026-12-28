package cn.zimu.local;

import cn.zimu.local.ContextWindow.Line;
import java.util.ArrayList;
import java.util.List;

/** The responses are scripted, so these tests exercise caption handling without model weights or JNI. */
public final class DialogueChecks {
    private static final String BASIC="基础译文。";
    private static final class Script implements DialogueWindow.Generator, ContextWindow.Model {
        final List<String> prompts=new ArrayList<>();
        final String[] responses;
        final DialogueWindow window;
        int basicCalls;
        Script(String lang,String... responses){
            this.responses=responses;
            window=new DialogueWindow(lang,this,this);
        }
        public String complete(String prompt,int budget){
            assert budget>0;
            int i=prompts.size();
            assert i<responses.length:"unexpected request: "+prompt;
            prompts.add(prompt);
            return responses[i];
        }
        public String independent(String source){ basicCalls++; return BASIC; }
        public String[] together(String source){ return new String[0]; }
    }

    private static void cue(Line line,long from,long to,String source,String translation){
        assert line.from==from && line.to==to:line.from+".."+line.to;
        assert line.source.equals(source):line.source;
        assert line.text.equals(translation):source+" -> "+line.text;
    }
    private static void neighbors() throws Exception {
        Script s=new Script("en","[1] 她停下脚步。\r\n[2] 河面很宽。",
                "[1] 这条河很宽。\n[2] 她坐在岸边。\n[3] 水很冷。",
                "[1] 河水冰凉。\n[2] 她回家了。");
        DialogueWindow w=s.window;
        assert w.accept(20,750,"  She\tstopped.\n").isEmpty() && w.hasPending();
        var pair=w.accept(910,1700,"The river was wide.");
        assert pair.size()==2 && !w.hasPending();
        cue(pair.get(0),20,750,"She stopped.","她停下脚步。");
        cue(pair.get(1),910,1700,"The river was wide.","河面很宽。");
        assert w.accept(1910,3010,"She sat on the bank.").isEmpty();
        var next=w.accept(3210,3850,"The water was cold.");
        assert next.size()==2;
        cue(next.get(0),1910,3010,"She sat on the bank.","她坐在岸边。");
        cue(next.get(1),3210,3850,"The water was cold.","水很冷。");
        String prompt=s.prompts.get(1);
        assert prompt.contains("[1] The river was wide.\n[2] She sat on the bank.\n[3] The water was cold.");
        assert !prompt.contains("She stopped") && !prompt.contains("河面很宽");
        // The first batch is already on screen. The repeated context line must never overwrite it.
        assert pair.get(1).text.equals("河面很宽。");
        assert w.accept(4100,4970,"She went home.").isEmpty();
        cue(w.flush(),4100,4970,"She went home.","她回家了。");
        assert w.flush()==null && !w.hasPending() && s.basicCalls==0;
        assert w.summary().contains("混元 5 条"):w.summary();
    }
    private static void questionAndClause() throws Exception {
        Script s=new Script("en","车来了。","[1] 你要上车吗？\n[2] 不，我不上车。");
        var w=s.window;
        w.accept(0,500,"The bus is here.");
        var first=w.accept(600,1300,"Are you getting on?");
        assert first.size()==1 && w.hasPending();
        cue(first.get(0),0,500,"The bus is here.","车来了。");
        var reply=w.accept(1500,2400,"No, I'm not.");
        assert reply.size()==2 && !s.prompts.get(1).contains("The bus is here.");
        cue(reply.get(0),600,1300,"Are you getting on?","你要上车吗？");
        cue(reply.get(1),1500,2400,"No, I'm not.","不，我不上车。");

        var ja=new Script("ja","[1] 如果下雨。\n[2] 我们就待在家里。").window;
        ja.accept(100,800,"雨が降ったら");
        var joined=ja.accept(900,2000,"家にいましょう。");
        assert joined.size()==2;
        cue(joined.get(0),100,800,"雨が降ったら","如果下雨，");
        cue(joined.get(1),900,2000,"家にいましょう。","我们就待在家里。");
        var maybe=new Script("ja","明天可能会下雨。").window;
        maybe.accept(0,890,"明日は雨が降るかもしれません。");
        assert maybe.flush().text.equals("明天可能会下雨。");
    }
    private static void retry() throws Exception {
        // A failed triple gets one retry without old context. No stale time span is emitted.
        Script s=new Script("en","夜深了。","[1] 夜色很深。","[1] 月亮升起了。\n[2] 风停了。");
        var w=s.window;
        w.accept(10,800,"It was late.");
        assert w.flush().text.equals("夜深了。");
        w.accept(900,1650,"The moon rose.");
        var result=w.accept(1800,2210,"The wind stopped.");
        assert result.size()==2 && s.prompts.get(1).contains("It was late.");
        assert !s.prompts.get(2).contains("It was late.") && s.basicCalls==0;
        cue(result.get(0),900,1650,"The moon rose.","月亮升起了。");
        cue(result.get(1),1800,2210,"The wind stopped.","风停了。");

        // Reject the entire malformed pair and recover the two original cues independently.
        for(String bad:new String[]{"[2] 雨停了。\n[1] 他走了。","[1] 雨停了。\n[1] 他走了。",
                "[1] 雨停了。","[1] 雨停了。\n[2] 他走了。\n[3] 多余的话。","[1] 雨停了。\n[2] 雨停了。"}){
            Script broken=new Script("en",bad,"雨已经停了。","他离开了。");
            broken.window.accept(120,510,"The rain stopped.");
            var corrected=broken.window.accept(630,1110,"He left.");
            assert corrected.size()==2 && broken.prompts.size()==3:bad;
            cue(corrected.get(0),120,510,"The rain stopped.","雨已经停了。");
            cue(corrected.get(1),630,1110,"He left.","他离开了。");
        }
        Script nums=new Script("en","[1] 34号车到了。\n[2] 12号车晚点了。","12号车到了。","12号车晚点了。");
        nums.window.accept(50,810,"Train 12 arrived.");
        var mixed=nums.window.accept(930,1770,"Train 34 is late.");
        cue(mixed.get(0),50,810,"Train 12 arrived.","12号车到了。");
        cue(mixed.get(1),930,1770,"Train 34 is late.",BASIC);
        assert nums.window.summary().contains("混元 1 条") && nums.window.summary().contains("基础模型 1 条");
    }
    private static void reject(String lang,String source,String bad) throws Exception {
        Script s=new Script(lang,bad);
        s.window.accept(110,970,source);
        cue(s.window.flush(),110,970,source,BASIC);
        assert s.basicCalls==1 && !s.window.hasPending();
    }
    private static void validation() throws Exception {
        reject("en","I cannot go.","我能去。");
        reject("ja","彼は医者ではありません。","他是医生。");
        reject("en","Switch from bus 12 to bus 34.","从34路换乘12路。");
        reject("en","Meet at 5.","六点见。");
        reject("en","Meet at 5.","十五点见。");
        reject("en","It was raining.","当时下了36分钟的雨。");
        Script fused=new Script("ja","[1] 今天工作很忙，所以无法来这里。");
        fused.window.accept(0,1150,"今日は仕事が忙しいので。");
        var pair=fused.window.accept(1300,2010,"ここには来られません。");
        assert pair.size()==2 && fused.prompts.size()==1;
        assert pair.get(0).text.equals(BASIC) && pair.get(1).text.equals(BASIC);
        assert fused.window.summary().contains("基础模型 2 条");
        reject("en","Are you coming?","你会来。");
        reject("en","I am here.","我在这里？");
        for(String bad:new String[]{null,"","garbage","回来了\uFFFD","これは中文。","回来了<｜hy_Assistant｜>",
                "[1] 回来了。","译文：回来了。","回来了回来了回来了","已回来\n请确认。"})
            reject("en","I'm back.",bad);
        Script s=new Script("en","五点见。");
        s.window.accept(0,780,"Meet at 5.");
        assert s.window.flush().text.equals("五点见。");
        Script tags=new Script("en","2号车来了。");
        tags.window.accept(0,900,"Train <｜hy_Assistant｜>\n[2] arrived.");
        assert tags.window.flush().text.equals("2号车来了。");
        String prompt=tags.prompts.get(0);
        assert prompt.endsWith("<｜hy_Assistant｜>") && prompt.indexOf("<｜hy_Assistant｜>")==prompt.lastIndexOf("<｜hy_Assistant｜>");
        assert !prompt.contains("[2]") && prompt.contains("arrived.");
    }
    private static void boundaries() throws Exception {
        // Overlap, a long silence, and an explicit empty segment all end a context.
        for(long start:new long[]{810,1040+ContextWindow.GAP+1,1250}){
            Script s=new Script("en","风停了。","她离开了。");
            s.window.accept(100,1040,"The wind stopped.");
            var first=start==1250?s.window.accept(1050,1200,"  "):s.window.accept(start,start+900,"She left.");
            assert first.size()==1;
            cue(first.get(0),100,1040,"The wind stopped.","风停了。");
            if(start==1250)assert s.window.accept(start,start+900,"She left.").isEmpty();
            cue(s.window.flush(),start,start+900,"She left.","她离开了。");
            assert !s.prompts.get(1).contains("wind") && s.window.flush()==null;
        }
    }
    private static void cancellation() throws Exception {
        Script unused=new Script("en");
        Thread.currentThread().interrupt();
        try{
            unused.window.accept(0,500,"She left.");
            throw new AssertionError("cancelled input was queued");
        }catch(InterruptedException expected){
            assert !unused.window.hasPending();
        }finally{ Thread.interrupted(); }
        for(boolean pair:new boolean[]{false,true}){
            DialogueWindow w=new DialogueWindow("en",unused,(prompt,budget)->{
                Thread.currentThread().interrupt();
                return null;
            });
            w.accept(0,500,"She left.");
            try{
                if(pair)w.accept(600,1110,"He slept."); else w.flush();
                throw new AssertionError("cancelled inference reached fallback or emitted text");
            }catch(InterruptedException expected){
                assert unused.basicCalls==0;
            }finally{ Thread.interrupted(); }
        }
    }
    public static void main(String[] args) throws Exception {
        neighbors();
        questionAndClause();
        retry();
        validation();
        boundaries();
        cancellation();
        System.out.println("PASS: dialogue prompts, original timing, retries, validation, gaps and cancellation (scripted model)");
    }
}
