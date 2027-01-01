# SoundFerry

把安卓手机正在播放的声音，通过 AirPlay 2 送到 HomePod、HomePod mini、Apple TV 或其他 AirPlay 音箱。

[简体中文](README.md) | [English](README.en.md)

需要 Android 10 或更高版本，不需要 Root。

## 功能

- **最多同时投 4 台音箱**：每台可单独设为立体声、左声道或右声道，既能一起调音量，也能逐台单独调。
- **投送中切换音箱**：不用停止再重新授权。
- **显示歌曲信息**：HomeView 等带屏幕的设备可以显示歌名、歌手、封面和进度，也能在屏幕上暂停和切歌；投送到 HomePod 时，iPhone 上也能看到并控制。默认关闭，在「设置 → 播放」中打开，需要通知使用权。
- **PIN 和密码**：支持在屏幕上显示配对码的设备，以及设了密码的音箱，输入一次即可。
- **四档延迟**：从 2 秒的最稳，到 80–240 毫秒可调的极速；可以先测量网络再选择。
- **控制方便**：手机音量键、通知栏和快捷开关都能用。投送时手机自动静音，断开后自动暂停播放。
- **音量双向同步**：用音箱、Siri 或 iPhone 改了音量，应用里的滑块会跟着变。用 iPhone 调 HomePod 音量是实验功能，默认关闭，在「设置」的「实验功能」中打开，需要先开启歌曲信息。
- **断线恢复**：同时投多台时，一台断开不影响其他音箱，断开的那台会自动重连。
- **弱网优化**：重复发送音频包、ALAC 无损压缩、定时重连。
- **界面**：可选 Material 3 Expressive 或液态玻璃风格，支持深色模式，提供中文与英文；Material 风格可跟随系统壁纸取色。
- **自动检查更新**：从 GitHub Releases 下载，安装前校验文件、包名、版本和签名。
- **诊断**：延迟曲线、运行日志，可导出详细记录。

## 使用

1. 从 [Releases](../../releases) 下载 APK 并安装。
2. 手机和音箱连接同一个 Wi-Fi，打开应用并允许访问附近设备。
3. 点「选择音箱」，勾选要用的音箱。
4. 点右上角的「开始」，在系统弹窗中允许共享屏幕。应用只取声音，不发送画面。
5. 音箱屏幕上出现 PIN，或音箱设了密码时，在手机上输入。

## 常见问题

**找不到音箱**：确认手机和音箱在同一网段，并在路由器中关闭 AP 隔离、允许多播。也可以在选择音箱时手动输入 IP，端口一般是 7000。

**提示音箱拒绝了连接**：在 iPhone 的「家庭」App 中，点右上角「更多」→「家庭设置」→「扬声器与电视」，允许同一网络上的任何人访问。

**播放很久后有杂音**：在「设置 → 高级」打开定时重连。

**某个应用没有声音**：Android 允许应用禁止其他应用录制它的声音，这类应用无法投送。

## 从源码构建

需要 JDK 17 和 Android SDK 37。

```bash
git clone https://github.com/jerrychiuX/SoundFerry.git
cd SoundFerry
./gradlew assembleRelease
```

APK 位于 `app/build/outputs/apk/release/app-release.apk`。没有 `keystore.properties` 时使用调试签名，这样的安装包无法覆盖安装正式版。

## 致谢

- [HomePod-Plus](https://github.com/M-Pennn/HomePod-Plus)（M-Pennn，Apache-2.0）：本项目由它修改而来
- [AirBridge](https://github.com/kerrybob46644-commits/AirBridge)（Apache-2.0）：HomePod-Plus 的投送引擎来自这里
- [home-pod-link](https://gitee.com/hello_unibody/home-pod-link)（hello_unibody）：双音箱、声道拆分与音量跟随的思路
- [airplay2-sender-cpp](https://github.com/akustikrausch/airplay2-sender-cpp)（Apache-2.0）：AirPlay 2 数据格式与时钟协商
- [pair_ap](https://github.com/ejurgensen/pair_ap)（MIT）、[pyatv](https://github.com/postlund/pyatv)（MIT）：设备认证、配对与加密
- [owntone-server](https://github.com/owntone/owntone-server)（GPL-2.0）：音频传输行为、歌曲信息格式
- [Music Assistant](https://github.com/music-assistant/server)（Apache-2.0）：用 iPhone 调 HomePod 音量的中转思路
- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)（Apache-2.0）：液态玻璃风格的模糊与折射效果
- [FFmpeg](https://github.com/FFmpeg/FFmpeg)（LGPL-2.1+）：`AlacCodec.kt` 移植自它的 ALAC 编码器

## 许可证

[Apache License 2.0](LICENSE)。`AlacCodec.kt` 沿用 LGPL-2.1+。

本项目与 Apple 无关。HomePod、AirPlay 和 Apple TV 是 Apple Inc. 的商标。
