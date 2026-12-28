package cn.zimu.local;
import java.util.*;
class Checks{
 public static void main(String[] args){
  String s=LocalSpeech.cue(1,4,1582,"今天天气很好。")+LocalSpeech.cue(2,1900,2580,"下雨了。")+LocalSpeech.cue(3,2590,5700,"周末休息的时候我们打算去海边玩。你想跟我们一起去吗？");
  System.out.print(s);
  for(String src :new String[]{s,s.replace("\n","\r\n")}){
   Captions c=new Captions(src);
   assert c.at(3).isEmpty();assert c.at(4).equals("今天天气很好。");
   assert c.at(1581).equals("今天天气很好。");assert c.at(1582).isEmpty();
   assert c.at(1900).equals("下雨了。");assert c.at(2580).isEmpty();
   assert c.at(2590).contains("\n");assert c.at(5700).isEmpty();
  }
  assert Captions.recent(s).contains("想跟我们一起去吗");
  List<Integer> spans=new ArrayList<>();
  LiveSegments seg=new LiveSegments(Quality.FAST,(pcm,fin)->spans.add((fin?-1:1)*pcm.length/16));
  float[] frame=new float[320];Arrays.fill(frame,0.025f);float[] quiet=new float[320];
  for(int i=0;i<35;i++)seg.push(frame);
  assert spans.size()==0;
  seg.push(frame);assert spans.get(0)==720;
  for(int i=0;i<45;i++)seg.push(frame);
  for(int i=0;i<34;i++)seg.push(quiet);
  assert spans.get(2)<0;
  VoiceFloor level = new VoiceFloor();
  for(int i=0;i<12;i++) assert level.update(0)==0;
  for(int i=0;i<60;i++) level.update(.004f);
  float gate=level.update(.0042f);
  assert gate>.0042f && gate<.009f;
  assert level.update(.025f)<.025f;
  level.reset();
  assert level.update(.004f)==0;
  List<Integer> finals=new ArrayList<>();
  LiveSegments noisy=new LiveSegments(Quality.FAST,(pcm,fin)->{ if(fin) finals.add(pcm.length); });
  float[] background=new float[320]; Arrays.fill(background,.004f);
  for(int i=0;i<3;i++){
   for(int j=0;j<44;j++)noisy.push(frame);
   for(int j=0;j<29;j++)noisy.push(background);
  }
  assert finals.size()==3 : finals.size();
  System.out.println("PASS: ambient level, reset and separation with steady background noise");
  System.out.println("PASS: SRT cue timing, active subtitle seeking, wraps, preview, 720ms submission and final pause. "+spans);
 }
}
