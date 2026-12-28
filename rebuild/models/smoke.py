import os,time,sys
from pathlib import Path
os.environ['HF_HOME']=str(Path('work-hf').absolute())
os.environ['HF_HUB_OFFLINE']='1'
os.environ['TRANSFORMERS_OFFLINE']='1'
import ctranslate2, sentencepiece as spm
samples={'ja':['こんにちは。','こんにちは、今日はとてもいい天気です。駅はどこですか。','今日はいい天気です。','駅はどこですか。','ありがとうございます。','設定','保存','この操作をキャンセルしますか？','さようなら。','英語を話せますか？','映画を見に行きましょう。','明日は雨が降るかもしれません。','ちょっと待ってください。','このビデオには字幕がありません。','私は日本人です。','声が小さくて聞こえません。','電車は何時に出発しますか。','今日のニュースを見ましたか？','どうすればいいですか？','このボタンを押してください。','わかりました。','大丈夫？','どこに行くの？','今日はいい天気です。\n駅はどこですか。'],
'en':['Hello.','Good morning. The weather is very nice today. Where is the train station?','Good morning!','Where is the train station?','Thank you very much.','Settings','Save','Are you sure you want to cancel?','Goodbye.','Do you speak English?','Let us go to see a movie.','It might rain tomorrow.','Please wait a moment.','This video has no subtitles.','I am Japanese.','You speak too quietly for me to hear.','What time does the train leave?','Did you watch the news today?','What should I do?','Please press this button.','Okay.','Are you okay?','Where are you going?','Good morning!\nWhere is the train station?']}
path=Path(sys.argv[1])
lang=sys.argv[2]
script=sys.argv[3] if len(sys.argv)>3 else 'Hant'
if script not in ('Hans','Hant'): raise ValueError('Expected Hans or Hant')
pref=[f'>>cmn_{script}<<'] if lang=='en' else []
print('ct2',ctranslate2.__version__,ctranslate2.get_supported_compute_types('cpu'))
src=spm.SentencePieceProcessor(model_file=str(path/'source.spm'))
tgt=spm.SentencePieceProcessor(model_file=str(path/'target.spm'))
tr=ctranslate2.Translator(str(path),device='cpu',compute_type='int8',intra_threads=3)
for text in samples[lang]:
 xs=pref+src.encode(text,out_type=str)+['</s>']
 row=[]
 for beam in [1,2]:
  t=time.perf_counter()
  pred=tr.translate_batch([xs],beam_size=beam,max_decoding_length=min(144,3*len(xs)+8),no_repeat_ngram_size=2,repetition_penalty=1.2)[0].hypotheses[0]
  elapsed=round((time.perf_counter()-t)*1000)
  out=tgt.decode(pred)
  row.append(f'{out} ({elapsed} ms)')
 print(text.replace('\n','｜'),'→',' / '.join(row),flush=True)
