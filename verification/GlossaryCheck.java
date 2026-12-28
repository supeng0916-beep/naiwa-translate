package cn.zimu.local;
import java.util.Objects;
class GlossaryCheck {
 static int count;
 static void test(String lang,String s,boolean screen,String expected){
  String got=Glossary.lookup(lang,s,screen);
  if(!Objects.equals(got,expected))throw new IllegalStateException(s+" → "+got+" expected "+expected);
  count++;
 }
 public static void main(String[] args){
  test("ja","大丈夫？",false,"没事吧？");test("ja","大丈夫。",false,"没事。");test("ja","大丈夫ですか",false,"没事吧？");test("ja","大丈夫じゃない",false,"有问题");test("ja","大丈夫です？",false,null);
  test("ja","ありがとうございます。",false,"谢谢您。");test("ja","ありがとう？",false,null);test("ja","はい",false,"是");test("ja","いいえ",true,"否");test("ja","いいえ",false,"不是");
  test("ja","再生",true,"播放");test("ja","再生",false,null);test("ja","動画を再生しない",true,null);
  test("en","Good   morning!",false,"早上好！");test("en","OK?",false,"可以吗？");test("en","OK.",false,"好的。");test("en","ok",true,"确认");test("en","OK?",true,"可以吗？");
  test("en","No",true,"否");test("en","No",false,"不");test("en","Ｓａｖｅ",true,"保存");test("en","SAVE",false,null);test("en","Don't save",true,null);
  test("en","Hello\nGood morning!",true,null);test("en","Hello, everyone.",false,null);test("en","Where is the train station?",true,null);test("ja","駅はどこですか。",true,null);
  test("en","I’m OK.",false,"我没事。");test("en","I’m not OK.",false,null);test("en",null,false,null);test(null,"okay",false,null);
  System.out.println(count+" glossary checks passed.");
 }
}
