package cn.zimu.local;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Captions {
    private static final Pattern ITEM=Pattern.compile("(?m)^\\d+\\n(\\d+:\\d\\d:\\d\\d,\\d{3}) --> (\\d+:\\d\\d:\\d\\d,\\d{3})\\n(.+(?:\\n.+)*)");
    private static long millis(String time){
        String[] parts=time.split("[:,]");
        return ((Long.parseLong(parts[0])*60+Integer.parseInt(parts[1]))*60+
                Integer.parseInt(parts[2]))*1000+Integer.parseInt(parts[3]);
    }
    private static final class Entry {
        long from,to;
        String text;
        Entry(Matcher m) {
            from=millis(m.group(1));to=millis(m.group(2));text=m.group(3);
        }
    }
    private final ArrayList<Entry> list=new ArrayList<>();
    Captions(String srt){
        Matcher m=ITEM.matcher(srt.replace("\r",""));
        while(m.find())list.add(new Entry(m));
    }
    String at(long time){
        int low=0,high=list.size()-1;
        while(low<=high){
            int mid=(low+high)>>>1;
            Entry e=list.get(mid);
            if(time<e.from)high=mid-1;
            else if(time>=e.to)low=mid+1;
            else return e.text;
        }
        return "";
    }
    static String recent(String s){
        Matcher m=ITEM.matcher(s.substring(Math.max(0,s.length()-4000)));
        ArrayList<String> lines=new ArrayList<>();
        while(m.find()){
            String time=m.group(1);
            lines.add(time.substring(time.startsWith("00:")?3:0,time.indexOf(','))+"   "+m.group(3).replace("\n",""));
        }
        return String.join("\n",lines.subList(Math.max(0,lines.size()-3),lines.size()));
    }
}
