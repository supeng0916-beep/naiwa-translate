# 日语和英语直译简体中文

两个模型分别来自 [shun89](https://huggingface.co/shun89/opus-mt-ja-zh) 和 [Helsinki-NLP](https://huggingface.co/Helsinki-NLP/opus-mt-en-zh)。固定版本和校验值在 upstream.json 中。使用 Apache 2.0 许可的原始权重，在开发机上转换为 CTranslate2 INT8。下载和转换仅供开发者重建所需资源，安装后的手机无需执行。

在包含这些脚本的目录中使用 Python 3.12 环境运行以下命令。为避免覆盖已有模型，运行前请确认 final/ja 和 final/en 目录不存在。

```sh
python3.12 -m venv env
. env/bin/activate
python -m pip install -r requirements.txt
python fetch.py
python convert.py ja
python convert.py en
python smoke.py final/ja ja
python smoke.py final/en en
```

final 目录下的 ja 和 en 各有五个文件。发布程序应随包提供 model-notices.txt。原始检查点无需随包提供。

## 分词与推理

用 source.spm 分词。对英语，在序列最前插入独立词元 `>>cmn_Hant<<` 后可将结果用 Android 系统 ICU 转为简体，或者用 `>>cmn_Hans<<` 直接生成简体。日语无须指定词元。两种语言都在末尾添加独立词元 `</s>`，输出交由 target.spm 还原。为兼容日语模型，脚本保留原始解码器的 `<pad>` 初始向量。若改用 CT2 4.6 的默认转换，部分日语输入会只返回句号。

smoke.py 比较 1 束与 2 束结果，共覆盖 24 个日语输入和 24 个英语输入。默认测试英语繁体输出，可附加 `Hans` 参数测试直接简体输出。脚本只演示模型，未调用手机上的系统繁简转换、界面词表或语音识别。终端计时仅表示本机此轮译文推理时间。短问候和按钮文字存在歧义，原始输出有时会重复或多出与上下文无关的字。
