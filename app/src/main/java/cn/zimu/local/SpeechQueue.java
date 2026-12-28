package cn.zimu.local;

import java.util.ArrayDeque;

/** Called under the service lock. Only uncommitted revisions may replace one another. */
final class SpeechQueue {
    static final class Piece {
        final long id,from,to,captured;
        final float[] samples;
        final boolean complete;
        Piece(long id, float[] samples, boolean complete,long from,long to,long captured) {
            this.from=from;
            this.to=to;
            this.captured=captured;
            this.id=id;
            this.samples=samples;
            this.complete=complete;
        }
    }

    private final ArrayDeque<Piece> completed=new ArrayDeque<>();
    private Piece draft;
    private long current;
    private int pendingSamples;

    boolean offer(float[] samples, boolean complete) {
        return offer(samples,complete,0,0,0);
    }
    boolean offer(float[] samples, boolean complete,long from,long to,long captured) {
        if(complete) {
            // Never silently skip an earlier line or allow unbounded memory use on a throttled device.
            if(completed.size()>=32 || pendingSamples+samples.length>LiveSegments.RATE*32) return false;
            completed.addLast(new Piece(current++,samples,true,from,to,captured));
            pendingSamples+=samples.length;
            draft=null;
        } else if(completed.isEmpty()) {
            draft=new Piece(current,samples,false,from,to,captured);
        }
        return true;
    }
    Piece poll() {
        Piece p=completed.pollFirst();
        if(p!=null) pendingSamples-=p.samples.length;
        else {p=draft; draft=null;}
        return p;
    }
    boolean isCurrent(Piece p) { return p.complete || p.id==current; }
    boolean isEmpty() { return draft==null && completed.isEmpty(); }
    void clear() { completed.clear(); draft=null; pendingSamples=0; current++; }
}
