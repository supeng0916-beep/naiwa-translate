package cn.zimu.local;

/** Time parameters use 20 ms audio frames. The persisted IDs are independent of ordinal(). */
enum Quality {
    FAST(0,"速度优先",36,43,23,320,340),
    BALANCED(1,"均衡",65,45,25,395,445),
    ACCURATE(2,"精度优先",0,0,32,490,575);

    final int id, first, step, pause, liveLimit, fileLimit;
    final String title;

    Quality(int id,String title,int first,int step,int pause,int liveLimit,int fileLimit){
        this.id=id;
        this.title=title;
        this.first=first;
        this.step=step;
        this.pause=pause;
        this.liveLimit=liveLimit;
        this.fileLimit=fileLimit;
    }
    static Quality from(int id) {
        return id==FAST.id ? FAST : id==ACCURATE.id ? ACCURATE : BALANCED;
    }
    int beam(boolean japanese,boolean complete) {
        if(this==FAST) return 1;
        return japanese && complete && this==ACCURATE ? 4 : 2;
    }

    /** At the hard limit, cut between words, keeping every remaining sample for the next unit. */
    static int quietCut(float[] levels, int n) {
        int cut=n;
        float best=Float.POSITIVE_INFINITY;
        for(int i=n-2;i>=Math.max(1,n-80);i--) {
            float sum=levels[i-1]+levels[i]+levels[i+1];
            if(sum < best) {best=sum;cut=i;}
        }
        // No pause at all: avoid losing a word fragment by inventing a tiny trailing unit.
        if (n - cut < 5) return n;
        return best < .00001f || best < (levels[n-1]+levels[n-2]+levels[n-3])*.94f ? cut : n;
    }
}
