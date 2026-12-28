package cn.zimu.local;

import java.util.Arrays;

/** One audio thread owns this buffer. Publish drafts only for the two lower-latency modes. */
final class LiveSegments {
    static final int RATE = 16000;
    static final int FRAME = RATE / 50;
    private static final int PREFIX = 9;
    private final VoiceFloor floor = new VoiceFloor();
    private float envelope;

    interface Listener { void accept(float[] samples, boolean complete); }

    interface TimedListener { void accept(float[] samples, boolean complete, long from, long to); }
    private final TimedListener listener;
    private long clock;
    private final Quality quality;
    private final float[] phrase,levels;
    private final boolean[] voice;
    private int frames,spoken,quiet,next;

    LiveSegments(Quality quality,Listener listener) {
        this(quality,(samples,complete,from,to)->listener.accept(samples,complete));
    }

    LiveSegments(Quality quality,TimedListener listener) {
        this.quality=quality;
        this.listener=listener;
        phrase=new float[quality.liveLimit*FRAME];
        levels=new float[quality.liveLimit];
        voice=new boolean[quality.liveLimit];
    }

    boolean push(float[] samples) {
        clock+=20;
        double energy=0;
        for(float x:samples) energy+=x*x;
        float level=(float)Math.sqrt(energy/FRAME);
        envelope=Math.max(level,envelope*.976f);
        float gate=Math.max(.0018f,Math.min(.012f,envelope*.07f));
        boolean audible=level>Math.max(gate,floor.update(level));
        System.arraycopy(samples,0,phrase,frames*FRAME,FRAME);
        levels[frames]=level;
        voice[frames++]=audible;
        if(audible) {
            if(spoken==0) next=frames-1+quality.first;
            spoken++;
            quiet=0;
        } else if(spoken==0) {
            if(frames>PREFIX) discard(frames-PREFIX);
            return false;
        } else quiet++;

        int pause=floor.pauseFrames(quality);
        if(quiet>=pause || frames==quality.liveLimit) {
            int split=quiet>=pause || quiet>=5 ? frames : Quality.quietCut(levels,frames);
            int end=split==frames ? split-Math.max(0,quiet-6) : split;
            if(spoken>=5) listener.accept(Arrays.copyOf(phrase,end*FRAME),true,clock-frames*20L,clock-(frames-end)*20L);
            // A cut inside a continuous stream carries its tail once, without repeating the old prefix.
            discard(split);
            spoken=quiet=0;
            for(int i=0;i<frames;i++) {
                if(voice[i]) {spoken++;quiet=0;} else if(spoken>0) quiet++;
            }
            next=quality.first;
        } else if(quality.first>0 && spoken>=5 && frames>=next && quiet<5) {
            listener.accept(Arrays.copyOf(phrase,frames*FRAME),false,clock-frames*20L,clock);
            next=frames+quality.step;
        }
        return audible;
    }

    private void discard(int n) {
        frames-=n;
        if(frames==0)return;
        System.arraycopy(phrase,n*FRAME,phrase,0,frames*FRAME);
        System.arraycopy(levels,n,levels,0,frames);
        System.arraycopy(voice,n,voice,0,frames);
    }
}
