package cn.zimu.local;

import java.util.*;

public class QualityChecks {
    static final float[] frame=new float[320], quiet=new float[320];
    static { Arrays.fill(frame,.05f); }

    public static void main(String[] args) throws Exception {
        assert Quality.from(-2)==Quality.BALANCED && Quality.from(99)==Quality.BALANCED;
        for(Quality q:Quality.values()){
            assert Quality.from(q.id)==q;
            // 400 ms clause pause stays within the sentence, 800 ms ends it.
            List<String> seen=new ArrayList<>();
            int[] tick={0};
            LiveSegments live=new LiveSegments(q,(pcm,fin)->seen.add((fin?"F":"P")+tick[0]));
            for(int group=0;group<2;group++){
                for(int i=0;i<92;i++){ tick[0]++; live.push(frame); }
                int gap=group==0?20:40;
                for(int i=0;i<gap;i++){ tick[0]++; live.push(quiet); }
            }
            assert seen.stream().filter(x->x.startsWith("F")).count()==1 : seen;
            assert seen.get(seen.size()-1).equals("F"+(204+q.pause));
            if(q.first==0)assert seen.size()==1 : seen;
            else assert seen.get(0).equals("P"+q.first);
            System.out.println(q+" "+seen);
            // No duplication or reordering on a hard cut inside continuous speech.
            List<Float> delivered=new ArrayList<>();
            LiveSegments longTake=new LiveSegments(q,(pcm,fin)->{
                if(fin)for(int i=0;i<pcm.length;i+=320)if(pcm[i]!=0)delivered.add(pcm[i]);
            });
            int n=q.liveLimit*2+68;
            List<Float> expected=new ArrayList<>();
            float[] f=new float[320];
            for(int i=1;i<=n;i++){
                float level=i==q.liveLimit-25?.017f:.03f+i*.00005f;
                Arrays.fill(f,level);expected.add(level);longTake.push(f);
            }
            for(int i=0;i<45;i++)longTake.push(quiet);
            assert delivered.equals(expected):delivered.size()+" vs "+expected.size();
            // Local audio is delivered once in chronological order, including a phrase at EOF.
            List<long[]> cues=new ArrayList<>();
            LocalSpeech local=new LocalSpeech(q,(a,b,pcm)->cues.add(new long[]{a,b}));
            for(int i=0;i<205;i++)
                local.feed(i>=100&&i<120?quiet:frame,320,16000,i*20000L);
            for(int i=205;i<245;i++)local.feed(quiet,320,16000,i*20000L);
            for(int i=245;i<266;i++)local.feed(frame,320,16000,i*20000L);
            local.finish();
            assert cues.size()==2 : cues.size();
            assert cues.get(0)[0]==0 && cues.get(0)[1]>=4100 && cues.get(0)[1]<cues.get(1)[0];
            assert cues.get(1)[1]==5320;
        }

        // A sustained vowel of moderate volume should not teach the pause detector a high floor.
        VoiceFloor floor=new VoiceFloor();
        for(int i=0;i<120;i++)assert floor.update(.015f)<.015f;
        for(Quality mode:Quality.values()) {
            // A bed of fan noise persists through the whole clip, including brief intra-sentence pauses.
            int[] count={0};
            LiveSegments listener=new LiveSegments(mode,(pcm,fin)->{if(fin)count[0]++;});
            List<Long> cues=new ArrayList<>();
            LocalSpeech file=new LocalSpeech(mode,(a,b,pcm)->cues.add(a));
            float[] f=new float[320];
            for(int i=0;i<420;i++){
                int t=i%140;
                boolean voiced=t<32 || (t>=57 && t<90);
                Arrays.fill(f,voiced?.069f:.013f+.00045f*(i%6));
                listener.push(f);
                file.feed(f,320,16000,i*20000L);
            }
            file.finish();
            assert count[0]==3 && cues.size()==3 : mode+" "+count[0]+" "+cues;
        }
        float[] signal=new float[320*100];
        Arrays.fill(signal,.012f);
        Arrays.fill(signal,320*30,320*70,.062f);
        VoiceFloor.attenuate(signal);
        assert signal[0]>.0001f && signal[0]<.006f && signal[50*320]==.062f;
        assert signal[30*320-1]>.006f && signal[30*320-1]<.012f;
        Arrays.fill(signal,0);
        Arrays.fill(signal,320*30,320*70,.062f);
        float[] original=signal.clone();
        VoiceFloor.attenuate(signal);
        assert Arrays.equals(signal,original);
        Arrays.fill(signal,.012f);
        VoiceFloor.attenuate(signal);
        assert signal[50*320]==.012f;
        System.out.println("PASS: steady noise, smooth attenuation, clean and sustained speech");

        SpeechQueue queue=new SpeechQueue();
        assert queue.offer(frame,false);
        SpeechQueue.Piece draft=queue.poll();
        assert !draft.complete && queue.isCurrent(draft);
        for(int i=0;i<10;i++){
            queue.offer(frame,false);
            assert queue.offer(new float[]{i},true);
        }
        assert !queue.isCurrent(draft);
        for(int i=0;i<10;i++){
            SpeechQueue.Piece p=queue.poll();
            assert p.complete && p.id==i && p.samples[0]==i;
        }
        assert queue.isEmpty();
        assert queue.offer(frame,false) && queue.offer(quiet,false);
        assert queue.poll().samples==quiet && queue.isEmpty();
        for(int i=0;i<32;i++)assert queue.offer(frame,true);
        assert !queue.offer(frame,true);
        queue.clear();assert queue.isEmpty();

        Drafts d=new Drafts();
        assert d.preview(0,"明天会下雨。",Quality.ACCURATE).isEmpty();
        assert d.preview(1,"明天会下雨。",Quality.BALANCED).isEmpty();
        assert d.preview(1,"明天不会下雨。",Quality.BALANCED).isEmpty();
        assert d.preview(1,"明天不会下雨，所以出去吧。",Quality.BALANCED).equals("明天不会下雨…");
        assert d.preview(2,"明天不会下雨。",Quality.BALANCED).isEmpty();
        assert d.preview(3,"早上好！",Quality.FAST).equals("早上好…");
        assert d.preview(3,"晚安！",Quality.FAST).isEmpty();
        assert d.preview(4,"こんにちは。",Quality.FAST).isEmpty();
        assert SpeechText.units("Are you ready? No. Wait for me!",false).size()==3;
        assert SpeechText.units("If it's raining, we will stay inside.",false).size()==1;
        assert SpeechText.units("Dr. Lee is here. He's early.",false).size()==2;
        assert SpeechText.units("It costs 3.50 dollars.",false).size()==1;
        assert SpeechText.units("彼は医者ではありません。看護師です。",true).size()==1;
        assert SpeechText.units("行きますか？いいえ、明日です。",true).size()==2;
        assert SpeechText.clean("你<pad>好</s>").equals("你好");
        TranslationReview review=new TranslationReview("Please don't turn off bus 23.",false);
        assert review.select("关闭23号公交车",new String[]{"不要关闭24号公交车","不要关闭23号公交车"}).equals("不要关闭23号公交车");
        review=new TranslationReview("I took the train from home.",false);
        assert review.select("我坐火车回家",new String[]{"我从家里坐火车来"}).equals("我从家里坐火车来");
        assert review.select("我坐火车回家",new String[]{"我去了那里"}).equals("我坐火车回家");
        assert !new TranslationReview("It goes from Kyoto to Tokyo.",false).needsReview("京都开往东京");
        System.out.println("PASS: timing, speech continuity, EOF, FIFO and invalidation, drafts and translation alternatives");
    }
}
