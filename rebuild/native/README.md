# 本地翻译原生库

应用通过 `cn.zimu.local.NativeMT` 调用 `libzimumt.so`。它使用 CTranslate2 的 CPU INT8 路径和 Google 开源的 Ruy 矩阵库，分词和还原由 SentencePiece 完成。整个推理过程在手机上进行，不涉及网络请求。

## 编译

使用 Android NDK r27d、CMake 3.31、Ninja、Git。首次获取上游源码时需要联网。运行脚本时将 `ANDROID_NDK_HOME` 设为本机 NDK 的实际目录。

```sh
export ANDROID_NDK_HOME=/path/to/android-ndk-r27d
bash build-android.sh
```

默认输出为 `build-arm64/libzimumt.so`，将它放入安卓工程 `app/src/main/jniLibs/arm64-v8a/`。脚本面向 Android API 29 及以上，静态链接 C++ 标准库和推理依赖，并设置 16 KB 的 ELF 映射对齐。Java 类名和 JNI 方法不能混淆。若需要重新构建时限制并行度，可在运行脚本前设置 `JOBS`。已有依赖源码可以通过 `THIRD_PARTY_ROOT` 指向同时包含 `CTranslate2` 和 `sentencepiece` 的目录。

`android-pthread.patch` 在 Android 上禁用 CTranslate2 对 `pthread_setaffinity_np` 的调用，让系统调度线程。脚本会在依赖源码上自动应用此修改。上游版本如下，各子模块沿用 CTranslate2 的 Git 锁定版本。

| 组件 | Git 提交 |
| --- | --- |
| CTranslate2 4.6.3 | 91d46ec8e21f49ba19f65e79872e0c87c51f4027 |
| Ruy | 363f252289fb7a1fba1703d99196524698cb884d |
| cpuinfo | 082deffc80ce517f81dc2f3aebe6ba671fcd09c9 |
| spdlog | 76fb40d95455f249bd70824ecfcae7a8f0930fa3 |
| SentencePiece 0.2.1 | 31646a467d2051eb904e0b45de3a73e91fe1c1e3 |

## 模型和验证

语言目录以 `ja` 或 `en` 命名，各自包含 `model.bin`、`config.json`、`shared_vocabulary.json`、`source.spm` 和 `target.spm`。模型须使用与这些词表对应的 Marian 架构。请勿加载未经验证的外部模型。应用释放服务时调用 `close()`，每次会话串行复用模型。

导出的模型必须保留 `<pad>` 权重，配置中使用 `decoder_start_token="<pad>"`、`add_source_eos=false`。原生库对每个输入片段手动追加一次 `</s>`，并在输出中抑制 `<pad>`。速度优先使用束宽 1，均衡使用 2，精度优先在日语整段翻译中用 4，英语用 2。屏幕文字默认用 2。整段复核时可取最多 4 个候选，英语复核路径直接生成简体。Java 层与原生库的 infer 方法需要同步更新，第四个参数从布尔值改为整数 mode。0 对应常规翻译，1 对应单句候选复核，2 对应语境候选。语境候选保留原语言标记，使用日语 4 个或英语 2 个候选。模式 1 和 2 会在输入超过 112 个词元时返回空结果，由 Java 处理回退。日语不加语言标记。英语在分词后插入独立的 `>>cmn_Hant<<` 标记，Android ICU 再把输出转为简体中文。如果系统缺少可用的繁简转换数据，英语改用 `>>cmn_Hans<<` 直接生成简体。短菜单项和问候词的应用词表由 Java 层单独处理。

`TestMT.java` 是独立的 JNI 验证入口，不应打入正式 APK。把它与应用的 `NativeMT.java` 一起用 JDK 17 编译，并将对应的 class 文件用 Android Build Tools 的 d8 编为 `mt-test.jar`。在测试模拟器的独立临时目录中放入此 JAR、上述 SO 文件和语言目录。进入该目录运行以下命令。

```sh
CLASSPATH="$PWD/mt-test.jar" LD_LIBRARY_PATH="$PWD" app_process \
    -Djava.library.path="$PWD" /system/bin cn.zimu.local.TestMT "$PWD/ja" ja
CLASSPATH="$PWD/mt-test.jar" LD_LIBRARY_PATH="$PWD" app_process \
    -Djava.library.path="$PWD" /system/bin cn.zimu.local.TestMT "$PWD/en" en
```

程序会对问候、天气、日常询问、菜单和多行文本执行翻译，检查返回中文、空输入和资源关闭行为，打印各次推理用时。该测试不能代替译文质量审核，也不含采音或语音识别时间。依赖许可见 `native-notices.txt`。
