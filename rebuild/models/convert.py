"""Run from the parent of org-ja / org-en. Python 3.12. Pinned, standard Marian models."""
import os
from pathlib import Path
os.environ['HF_HOME']=str(Path('work-hf').absolute())
os.environ['HF_HUB_OFFLINE']='1'
os.environ['TRANSFORMERS_OFFLINE']='1'
os.environ['OMP_NUM_THREADS']='3'
import hashlib,sys,json
import ctranslate2
LANG=sys.argv[1]
item=json.loads(Path('upstream.json').read_text())[LANG]
source=Path('org-'+LANG)
target=Path('final')/LANG
for filename,expected in item['files'].items():
    with (source/filename).open('rb') as stream:
        if hashlib.file_digest(stream,'sha256').hexdigest()!=expected:
            raise ValueError('Unexpected input '+filename)
target.parent.mkdir(exist_ok=True,parents=True)
# Marian checkpoints use a learned decoder start (<pad>, index 65000).
# Stock CT2 4.6 drops that vector and starts from all zeroes. Preserve the checkpoint's embedding.
from ctranslate2.converters import transformers as ct
class LearnedStart(ct.MarianMTLoader):
    def get_model_spec(self, model):
        model.config.normalize_before=False
        model.config.normalize_embedding=False
        return ct.BartLoader.get_model_spec(self, model)
    def get_vocabulary(self, model, tokenizer):
        return ct.BartLoader.get_vocabulary(self,model,tokenizer)
    def set_config(self, config, model, tokenizer):
        super().set_config(config,model,tokenizer)
        config.decoder_start_token=tokenizer.pad_token
    def set_decoder(self, spec, decoder):
        spec.start_from_zero_embedding=False
        ct.BartLoader.set_decoder(self,spec,decoder)
ct._MODEL_LOADERS['MarianConfig']=LearnedStart()
converter=ctranslate2.converters.TransformersConverter(str(source),copy_files=['source.spm','target.spm'])
converter.convert(str(target),quantization='int8')
for f in sorted(target.iterdir()): print(f,f.stat().st_size,hashlib.file_digest(f.open('rb'),'sha256').hexdigest())
print((target/'config.json').read_text())
