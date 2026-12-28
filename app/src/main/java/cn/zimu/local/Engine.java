package cn.zimu.local;

import android.content.Context;
import android.graphics.Bitmap;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** A single worker owns the native resources. Runtime processing never requests model downloads. */
final class Engine implements AutoCloseable {
    final String lang;
    private final Context app;
    private final NativeMT translator;
    private final NaiwaLLM precision;
    private DialogueWindow dialogue;
    private Speech speech;
    private TextRecognizer ocr;
    private String previous = "", translated = "";
    private int previousBeam;
    private boolean previousComplete;
    private final java.util.LinkedHashMap<String,String> screenCache=new java.util.LinkedHashMap<String,String>(96,.75f,true){
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,String> e){return size()>96;}
    };
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{N}]");
    private static final Pattern CN_PUNCT=Pattern.compile("(?<=[一-鿿])\\s*([,!?])");
    private static final Pattern JA = Pattern.compile("[ぁ-ヿ一-鿿々ー]");
    private static final Pattern EN = Pattern.compile("[a-zA-Z]{2,}");

    Engine(Context context, String source) throws Exception {
        lang = "en".equals(source) ? "en" : "ja";
        app = context.getApplicationContext();
        precision = new NaiwaLLM(app);
        translator = new NativeMT(Packs.directory(app, lang));
        try {
            translator.translate("ja".equals(lang) ? "朝です。" : "I am ready.");
        } catch (Exception e) {
            translator.close();
            throw e;
        }
    }

    void prepareSpeech() throws Exception {
        if (speech == null) speech = new Speech(app.getAssets(), lang);
    }

    String recognize(float[] pcm, boolean complete) throws Exception {
        prepareSpeech();
        if(complete) VoiceFloor.attenuate(pcm);
        return speech.recognize(pcm);
    }

    String hear(float[] pcm, Quality quality, boolean complete) throws Exception {
        return translateSpeech(recognize(pcm,complete), quality, complete);
    }

    private final AcousticReview review=new AcousticReview();

    String hearContext(float[] pcm,long from,long to) throws Exception {
        String source=recognize(pcm,true);
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        return "en".equals(lang)?review.review(from,to,pcm,source,speech::recognize):source;
    }
    void releaseAudio(){review.clear();}

    DialogueWindow window() {
        return dialogue = new DialogueWindow(lang, new ContextWindow.Model() {
            public String independent(String source) throws Exception {
                return translateSpeech(source,Quality.ACCURATE,true);
            }
            public String[] together(String source) {
                // Keep the spaces until the individual Chinese lines have been aligned.
                return translator.contextual(source, "ja".equals(lang) ? 4 : 2);
            }
        }, (prompt,budget)->translator.simplify(precision.complete(prompt,budget)));
    }

    void stop(){precision.stop();}
    String report(){
        if(dialogue==null)return "";
        String reason=precision.reason();
        return (reason.isEmpty()?"":reason+"，")+dialogue.summary();
    }

    private String translateSpeech(String source, Quality quality, boolean complete) throws Exception {
        if(source.isEmpty())return "";
        boolean ja=lang.equals("ja");
        int beam=quality.beam(ja,complete);
        // The same transcription may be a low-cost preview followed by a stronger final pass.
        if(source.equals(previous) && previousBeam==beam && previousComplete==complete)return translated;
        StringBuilder output=new StringBuilder();
        for(String unit : SpeechText.units(source,ja)) {
            if(Thread.interrupted())throw new InterruptedException();
            String value=translateUnit(unit,false,beam);
            if(complete && !value.isEmpty()){
                TranslationReview check=new TranslationReview(unit,ja);
                if(check.needsReview(value))
                    value=typeset(check.select(value,translator.alternatives(unit)));
            }
            SpeechText.append(output,value);
        }
        previous=source;
        previousBeam=beam;
        previousComplete=complete;
        return translated=output.toString();
    }

    private String translateUnit(String line, boolean screen, int beam) {
        String value=Glossary.lookup(lang,line,screen);
        if(value==null)value=SpeechText.clean(translator.translate(line,beam));
        // Some short utterances return only punctuation. Try an alternate decoding before dropping one.
        if(!WORD.matcher(value).find())
            value=SpeechText.clean(translator.translate(line,beam==2?1:2));
        return WORD.matcher(value).find()?typeset(value):"";
    }

    private String translateScreen(String text) throws Exception {
        String clean=text.trim();
        if(clean.isEmpty())return "";
        if(clean.equals(previous))return translated;
        StringBuilder output=new StringBuilder();
        for(String line : clean.split("\n")) {
            if(Thread.interrupted())throw new InterruptedException();
            line=line.trim();
            if(line.isEmpty())continue;
            String value=screenCache.get(line);
            if(value==null) {
                value=translateUnit(line,true,2);
                if(!value.isEmpty())screenCache.put(line,value);
            }
            if(value.isEmpty())continue;
            if(output.length()>0)output.append('\n');
            output.append(value);
        }
        previous=clean;
        return translated=output.toString();
    }

    private static String typeset(String text) {
        java.util.regex.Matcher m=CN_PUNCT.matcher(text);
        StringBuffer out=new StringBuffer();
        while(m.find()){
            char ch=m.group(1).charAt(0);
            m.appendReplacement(out,ch==','?"，":ch=='!'?"！":"？");
        }
        return m.appendTail(out).toString().replaceAll("(?<=[一-鿿]) +(?=但|所以|不过|可是|我们|我就|你就|他就|她就|如果|否则|然后|因为)", "，")
                .replaceAll("(?<=[一-鿿]) +(?=[一-鿿，。！？])","")
                .replaceAll("(?<=[，。！？]) +(?=[一-鿿])","").trim();
    }

    String read(Bitmap frame) throws Exception {
        boolean ja = lang.equals("ja");
        if (ocr == null) {
            ocr = ja ? TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build())
                    : TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        }
        Text result = Tasks.await(ocr.process(InputImage.fromBitmap(frame, 0)), 15, TimeUnit.SECONDS);
        StringBuilder visible = new StringBuilder();
        Pattern script = ja ? JA : EN;
        for (Text.TextBlock block : result.getTextBlocks()) {
            String line = block.getText().replace('\n',' ').trim();
            if (!script.matcher(line).find()) continue;
            if (visible.length() > 0) visible.append('\n');
            visible.append(line);
            if (visible.length() >= 650) break;
        }
        return translateScreen(visible.substring(0, Math.min(visible.length(), 700)));
    }

    @Override public void close() {
        precision.close();
        if(dialogue!=null)Packs.prefs(app).edit().putString("precision_v5",report()).apply();
        releaseAudio();
        if (ocr != null) ocr.close();
        try { if (speech != null) speech.close(); } catch (Exception ignored) { }
        translator.close();
    }
}
