package cn.zimu.local;

/** Identify a low, steady background in recent 20 ms frames. Use a longer pause to distinguish quieter syllables from a gap. */
final class VoiceFloor {
    private final float[] history = new float[55];
    private int cursor, size;
    private float bed;
    float update(float rms) {
        history[cursor] = rms;
        cursor = (cursor + 1) % history.length;
        size = Math.min(history.length, size + 1);
        if (size < 8) return 0f;
        // One isolated low sample, e.g. at a codec boundary, should not set the floor.
        float low = Float.MAX_VALUE, second = Float.MAX_VALUE, peak = 0;
        for (int i=0; i<size; i++) {
            float value = history[i];
            peak = Math.max(peak, value);
            if (value < low) { second = low; low = value; }
            else second = Math.min(second, value);
        }
        if (second < .0011f || second > .018f) {bed=0;return 0f;}
        int stable = 0;
        for (int i=0; i<size; i++)
            if (history[i] >= second && history[i] < second*1.35f) stable++;
        // Raise the threshold for a steady bed only after a much louder voice has been heard.
        // Hold it through long pauses, without learning a sustained quiet vowel as noise.
        if (stable >= 5 && peak > second*2.8f) bed = second;
        else if (second < bed*.65f || second > bed*1.45f) bed = 0;
        if (bed > .006f) return Math.min(.032f, bed*1.90f);
        return stable >= 5 && second <= .009f ? Math.min(.012f, second*1.65f) : 0f;
    }
    int pauseFrames(Quality mode) {
        return bed > .006f ? Math.max(mode.pause,mode==Quality.FAST ? 30 : 31) : mode.pause;
    }

    // The caller passes a private copy of one utterance. Leave clean and low-contrast speech alone.
    // In steady noise, smoothly lower the level between syllables without clipping the voiced peaks.
    static void attenuate(float[] pcm) {
        final int frame=320;
        int n=pcm.length/frame;
        if(n<35)return;
        float[] rms=new float[n];
        for(int i=0;i<n;i++){
            double energy=0;
            for(int j=i*frame;j<(i+1)*frame;j++)energy+=pcm[j]*pcm[j];
            rms[i]=(float)Math.sqrt(energy/frame);
        }
        float[] sorted=rms.clone();
        java.util.Arrays.sort(sorted);
        float noise=sorted[n/10];
        if(noise<.003f || noise>.023f || sorted[n/40]<noise*.66f ||
           sorted[n/5]>noise*1.45f || sorted[n*9/10]<noise*2.6f)return;
        for(int i=0;i<n;i++)rms[i]=Math.max(.05f,Math.min(1f,rms[i]/noise-.8f));
        for(int i=0;i<pcm.length;i++){
            int pos=Math.max(0,i-frame/2);
            int k=Math.min(n-1,pos/frame);
            float gain=rms[k]+(rms[Math.min(n-1,k+1)]-rms[k])*(pos%frame)/(float)frame;
            pcm[i]*=gain;
        }
    }

    void reset() { cursor = size = 0; bed = 0; }
}
