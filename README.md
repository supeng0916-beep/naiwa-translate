<p align="center">
  <img src="app/src/main/res/drawable-nodpi/naiwa.png" width="128" alt="戴耳机的奶娃">
</p>
<h1 align="center">奶娃听译</h1>
<p align="center">把日语和英语视频翻成中文字幕，安装后全程离线。</p>
<p align="center">
  <strong>仅限个人非商业使用，禁止商用</strong> · <a href="#使用范围">查看使用范围</a>
</p>
<p align="center">
  <a href="https://github.com/supeng0916-beep/naiwa-translate/releases/download/v0.5.0/Naiwa-Translate-0.5.0-arm64.apk"><img src="docs/download.svg" width="264" alt="下载安卓版 APK"></a>
</p>
<p align="center">
  0.5.0 · Android 10 及以上 · ARM64 · 约 1.60 GB<br>
  <a href="https://github.com/supeng0916-beep/naiwa-translate/releases/tag/v0.5.0">版本详情与备用下载</a> ·
  <a href="docs/使用与验证.md">使用说明与字幕对比</a>
</p>

## 手机上怎么用

1. **安装**　点上方「下载安卓版」即可直接下载，无需登录 GitHub。请预留约 5 GB 存储空间。若从版本页下载，在 Assets 中选择以 `.apk` 结尾的文件。
2. **等到「离线就绪」**　语音和翻译模型都在安装包里。首次打开时手机会校验文件，不需要另外下载模型。
3. **选择视频**　进入「本地视频」，选择日语或英语，切到「精度优先」，选择视频。生成后可以「带字幕播放」或导出 SRT。

要给其他播放器加字幕，打开「实时字幕」并选择「手机声音」。部分播放器禁止内录，可以改用麦克风听外放。识别界面里的日文或英文时，选择「屏幕文字」。

| 语音档位 | 适合的情况 |
| --- | --- |
| 速度优先 | 边听边看，先了解大意 |
| 均衡 | 日常使用，兼顾等待时间和译文质量 |
| 精度优先 | 提前生成视频字幕，结合相邻对白翻译，计算时间更长 |

应用没有联网权限。重叠说话、明显背景音乐和人名仍可能导致误识别。精度档会在内存不足时改用基础翻译模型。

## 源码

| 目录 | 内容 |
| --- | --- |
| [app/src/main/java/cn/zimu/local](app/src/main/java/cn/zimu/local) | 界面、音视频读取、识别、语境翻译和字幕播放 |
| [app/src/main/res](app/src/main/res) | 图标、角色图和界面资源 |
| [app/src/main/assets](app/src/main/assets) | 模型校验清单、词表和组件许可 |
| [rebuild](rebuild) | 恢复资源、转换模型、重建 ARM64 推理库 |
| [verification](verification) | 分段、语境、字幕时间和资源完整性检查 |
| [docs](docs) | [技术说明](docs/技术说明.md) · [视觉素材](docs/视觉素材说明.md) · [实测记录](docs/使用与验证.md) |

### 从源码构建

仓库保留完整应用代码。四个权重文件和两个预编译库随同版本 APK 保存。开发者下载上方 APK 后，在项目根目录执行以下命令。还原过程只读取指定的六个文件，核对大小和 SHA-256，不联网，也不会覆盖已有文件。

使用 Python 3.10 及以上、JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0。设置好 `ANDROID_HOME`，把第一行的路径换成安装包实际位置。初次构建时 Gradle 需要联网获取依赖。

```bash
python3 rebuild/restore.py ~/Downloads/Naiwa-Translate-0.5.0-arm64.apk
python3 verification/assets.py
bash verify.sh
./gradlew :app:assembleDebug
```

个人签名密钥未上传。自行构建的调试版签名不同，不能直接覆盖原安装包。

## 使用范围

**本应用和本项目的原创代码仅限个人非商业使用。** 你可以在自己的设备上使用应用，也可以在本地学习、修改、编译和测试原创代码。

- **禁止商用。** 不得出售原版或修改版，不得利用本应用收费代译或通过广告变现，也不得将本应用、修改版或原创代码集成到商业产品或服务中。
- **分享与转载。** 未经相应权利人许可，请勿重新发布安装包、修改版或角色素材。想分享给朋友，可以直接发送[本仓库链接](https://github.com/supeng0916-beep/naiwa-translate)。

### 第三方模型与组件

第三方模型、代码和其他组件遵循各自的许可。可在应用内「离线模型 → 组件与许可」中查看详情。

精度档使用腾讯混元 HY-MT1.5-1.8B。**混元许可地区不包括欧盟、英国和韩国。** 使用前请阅读[模型许可](app/src/main/assets/License.txt)和[版权声明](app/src/main/assets/Notice.txt)。腾讯与本应用无关联，未参与运营、赞助或背书。
