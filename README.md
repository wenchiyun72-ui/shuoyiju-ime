# 说一句 · 离线语音输入法

<p align="center"><img src="docs/logo.webp" width="160" alt="说一句 logo"></p>

一个极简的 Android 离线语音输入法：点一下麦克风说话，文字边说边上屏。识别全部在手机本地完成，不上传录音、没有 API 费用。

基于 Telegram 工程师开源的 [TinyASR](https://github.com/dkaraush/tinyasr)（Apache 2.0），模型来自 [TelegramMessenger/TinyASR](https://huggingface.co/TelegramMessenger/TinyASR)（Apache 2.0），语音活动检测用 [Silero VAD](https://github.com/snakers4/silero-vad)（MIT）。

## 功能

- **极简语音界面**：输入法弹出时只有右下角一个圆形麦克风按钮，不占屏幕。点一下开始说话（震动提示、按钮变红），再点一下结束定稿。长按麦克风展开底排（⌨ / 空格 / 回车 / 删除），长按空格也能说话、松手结束。
- **中文识别，中英夹杂**：内置中文模型，句子里夹几个英文词（如 Apple、Mac mini）可以识别，带自动标点。
- **多语言模型下载/切换**：App 内「语音模型」可下载粤语、英语、韩语、日语等 20 多种语言包（直连官方模型库 Hugging Face，每个约 30–38 MB），下载后点「切换」使用；下载慢可自行下载模型文件后「手动导入」。只有点下载时才联网，识别始终离线。
- **内置全键盘**：英文字母（角标小符号、长按滑动选符号）、九宫格数字、分类符号页（引号/常用/粘贴）、剪贴板条与常用收藏（可拖拽排序）、按键放大预览、Shift 三态。没有拼音词库，打中文请语音，或长按 ⌨ 切回原输入法。
- **按键反馈可调**：按键声音、震动反馈都有开关，改完立即生效。
- **剪贴板条**：复制内容后打开全键盘，顶部工具栏显示刚复制的内容，点一下整段粘贴，粘贴后该条自动消失（同一次复制只提示一次）；历史记录在「粘贴」页保留。
- **检查更新**：主界面与关于页可手动检查 GitHub 最新 Release；打开 App 时每天最多自动检查一次，有新版才提示下载。
- **关于 / 意见反馈**：App 内关于页写明开源情况、引用来源与许可，反馈邮箱可点开邮件或一键复制。

## 安装

到 [Releases](../../releases) 下载 APK 安装（arm64，Android 8.0+）。装好后打开 App「说一句」，按引导授予麦克风权限、启用输入法、切换到它即可。

## 隐私

语音识别完全在本地运行，录音不上传、不联网。联网仅用于你主动下载其他语言模型（直连 Hugging Face 官方模型库）与检查更新（查 GitHub 最新 Release）。剪贴板历史与常用收藏只存在手机本地。

## 从源码构建

无 Gradle 的手动流水线（aapt2 + javac + d8 + zipalign + apksigner），见 `build.sh`。需要自备：

1. Android SDK build-tools 与 android-34 平台、JDK 17；
2. TinyASR 原生库：克隆 [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr)，用 Rust 交叉编译 `aarch64-linux-android`，把 `tinyasr.h` 放到 `app/jni/`，用 NDK 编译 `app/jni/tinyasr_jni.c` 并链接，产物 `libtinyasr_jni.so` 放到 `app/build/lib/arm64-v8a/`；
3. 模型文件（不入仓）：从 [TelegramMessenger/TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) 下载 `models/zh.tzf.gz` 与 Silero VAD，放到 `app/assets/models/`（`zh.tzf.gz`、`silero_vad.onnx.gz`）；
4. 自己的签名密钥（keystore 不入仓）。

然后运行 `./build.sh`（环境变量见脚本注释）。

## 引用与许可

- [TinyASR](https://github.com/dkaraush/tinyasr) — Apache 2.0
- [TelegramMessenger/TinyASR 模型](https://huggingface.co/TelegramMessenger/TinyASR) — Apache 2.0
- [Silero VAD](https://github.com/snakers4/silero-vad) — MIT

本项目以 Apache 2.0 开源，见 [LICENSE](LICENSE)。

## 意见反馈

邮箱：wenchiyun72@gmail.com，或在 GitHub 提 Issue。
