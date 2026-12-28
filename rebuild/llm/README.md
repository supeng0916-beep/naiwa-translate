# 奶娃听译的离线翻译引擎

本目录用于重建 `libnaiwallm.so`。Android 10 以上、arm64-v8a，按 ARMv8-A 基础指令集编译。静态链接 llama.cpp、ggml、C++ 运行库，关闭动态后端、OpenMP 与 GPU 路径。只使用本地 CPU。ELF 加载段按 16 KiB 对齐。应用如采用不解压原生库的方式安装，打包时还需对 APK 内未压缩的 .so 文件执行 16 KiB 对齐。

## 重建

构建时使用 Android NDK r27d（27.3.13750724）、CMake 3.31.10、Ninja 1.13.2、Bash。将 cmake 和 ninja 加入 PATH，切换到本文件所在目录。上游源码固定在 [llama.cpp 的 7b923e60a 提交](https://github.com/ggml-org/llama.cpp/tree/7b923e60af99239b876f33c192b736623ab573cf)。如已具备该提交的完整源码目录，可跳过下载解包，直接将 LLAMA_SOURCE 指向该目录。构建脚本和手机运行过程中均无需联网获取模型。

```bash
export ANDROID_NDK_HOME=/path/to/android-ndk-r27d
export LLAMA_SOURCE="$PWD/../llama.cpp"
export BUILD_DIR="$PWD/../arm64"
curl -fL 'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/7b923e60af99239b876f33c192b736623ab573cf' -o ../llama.tar.gz
echo 'f9de435f3b356d0be32198a3db551c100dcf2f6a4c85afb9c0f69a986a422fc0  ../llama.tar.gz' | shasum -a 256 -c -
mkdir -p "$LLAMA_SOURCE"
tar -xzf ../llama.tar.gz --strip-components=1 -C "$LLAMA_SOURCE"
bash build.sh
bash verify.sh "$BUILD_DIR/libnaiwallm.so"
```

verify.sh 使用 NDK 的 llvm-readelf、llvm-nm 检查 AArch64、ELF 加载段对齐、动态依赖及导出接口。此次构建的 libnaiwallm.so 共 5,273,368 字节，SHA-256 为 `2a5be4e15406fd134fb2e19c1370cd7899b3154dc606a9a09968a4a860298771`。不同工具版本、路径或上游构建信息都可能改变哈希值。请附带 LICENSE-llama.cpp.txt。模型许可与声明应另行保留。

## 与应用对接

将库打入 APK 的 `lib/arm64-v8a/`，Java 类 `cn.zimu.local.NaiwaLLM` 中调用 `System.loadLibrary("naiwallm")`。如使用代码混淆请保留此类及原生方法名称。路径和提示词均为 UTF-8 字节数组，无末尾零字节。Java 接口如下。

```java
private static native long open(byte[] path, int threads);
private static native byte[] generate(long handle, byte[] prompt, int maxTokens);
private static native void cancel(long handle);
private static native void close(long handle);
```

- 仅加载应用校验过且在应用私有目录的官方 HY-MT1.5-1.8B-Q4_K_M.gguf，SHA-256 为 `4383ac0c3c8e476de98ff979c2a3f069f8c4fb385e7860cf2d28da896cc477c7`。open 以 mmap 只读访问，返回正数句柄，失败返回 0。文件使用期间应保持不变。线程数限制在 1 至 6。
- 调用方提供完整提示词，格式为 `<｜hy_begin▁of▁sentence｜><｜hy_User｜>提示词与待译文本<｜hy_Assistant｜>`。原始字幕中若有相似的控制标记应先转义。分词时识别特殊标记，不自动插入首词元。
- 模型上下文 1024 个词元，分批上限 128，输出限额 1 至 256（含结束标记）。输入字节数上限 16384。输入词元数加输出限额不得超过 1024。每步选取概率最高的词元。达到上限前没有结束标记、输入越界、取消、解码失败均返回空字节数组，应用可走备用翻译流程。
- 同一会话仅重用两次输入中逐词元相同的前缀。前一次的输出和变动的输入后缀会从缓存中移除。跨句语境由 Java 显式传入。在新视频开始时通过 close 和 open 创建新会话即可释放旧缓存。
- generate 会阻塞，放到工作线程中。cancel 可从其他线程发起，会终止当前会话，之后的 generate 也会返回空。仍需调用 close 释放资源。close 可重复调用，正在运行的解码结束后释放底层对象。

## 单独测试

同目录的 NaiwaLLM.java 仅用于独立测试，请勿加入应用源码。macOS 可用 JDK 17、Apple Clang、Homebrew 同版本的 llama.cpp 和 ggml 测试相同的 Java 接口及桥接代码。该测试在主机加载 dylib，手机需另做 Android 安装及运行验证。

```bash
export JAVA_HOME=/path/to/jdk17/Contents/Home
export GGUF=/path/to/HY-MT1.5-1.8B-Q4_K_M.gguf
bash host-smoke.sh
```
