# SoundFerry

Send whatever is playing on your Android phone to HomePod, HomePod mini, Apple TV or other AirPlay speakers over AirPlay 2.

[English](README.en.md) | [简体中文](README.md)

Requires Android 10 or later. No root needed.

## Features

- **Up to 4 speakers at once**: set each one to stereo, left or right, and adjust volume together or one speaker at a time.
- **Switch speakers while casting**, without stopping or granting permission again.
- **Song info on the speaker**: devices with a screen, such as HomeView, can show the title, artist, artwork and progress, and let you pause or skip. When you cast to a HomePod, an iPhone can show and control the song too. Off by default. Turn it on under Settings → Playback; it needs notification access.
- **PINs and passwords** for devices that show a code on screen and speakers with a password. You only enter them once.
- **Four latency modes**, from a very stable 2 s to an adjustable 80–240 ms. Measure your network first to pick one.
- **Handy controls**: phone volume keys, notification and Quick Settings tile. The phone is muted while casting, and playback pauses on disconnect.
- **Two-way volume sync**: when the volume changes on the speaker, by Siri or from an iPhone, the slider in the app follows. Changing HomePod volume from an iPhone is experimental and off by default. Turn it on under Experimental in Settings; song info must be on first.
- **Recovery after a drop**: with several speakers, the others keep playing when one disconnects, and that one reconnects by itself.
- **Weak Wi-Fi options**: duplicate audio packets, lossless ALAC compression, scheduled reconnect.
- **Two interface styles**: Material 3 Expressive with wallpaper colors, or Liquid Glass. Dark mode, English and Chinese.
- **Update checks** through GitHub Releases. File, package name, version and signature are verified before installing.
- **Diagnostics**: latency chart, log, and exportable detailed recordings.

## Getting started

1. Download the APK from [Releases](../../releases) and install it.
2. Connect the phone and speaker to the same Wi-Fi network, open the app, and allow access to nearby devices.
3. Tap **Choose speaker** and select your speakers.
4. Tap **Start** in the top-right corner and allow screen sharing. Only audio is used; the picture is never sent.
5. If the speaker shows a PIN or has a password, enter it on the phone.

## Troubleshooting

**Speaker not found**: make sure both devices are on the same subnet, turn off AP isolation on the router, and allow multicast. You can also enter the IP address by hand; the port is usually 7000.

**The speaker refused the connection**: in the Home app on your iPhone, go to More → Home Settings → Speakers & TV, and allow anyone on the same network.

**Noise after hours of playback**: turn on scheduled reconnect under Settings → Advanced.

**An app is silent**: Android lets apps block audio capture. Those apps can't be cast.

## Building from source

You need JDK 17 and Android SDK 37.

```bash
git clone https://github.com/jerrychiuX/SoundFerry.git
cd SoundFerry
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Without `keystore.properties` it is signed with the debug key and can't be installed over an official release.

## Credits

- [HomePod-Plus](https://github.com/M-Pennn/HomePod-Plus) (M-Pennn, Apache-2.0): this project is a modified version of it
- [AirBridge](https://github.com/kerrybob46644-commits/AirBridge) (Apache-2.0): the casting engine in HomePod-Plus comes from here
- [home-pod-link](https://gitee.com/hello_unibody/home-pod-link) (hello_unibody): ideas for dual speakers, channel split and linked volume
- [airplay2-sender-cpp](https://github.com/akustikrausch/airplay2-sender-cpp) (Apache-2.0): AirPlay 2 wire format and clock setup
- [pair_ap](https://github.com/ejurgensen/pair_ap) (MIT), [pyatv](https://github.com/postlund/pyatv) (MIT): authentication, pairing and encryption
- [owntone-server](https://github.com/owntone/owntone-server) (GPL-2.0): audio streaming behavior and song info format
- [Music Assistant](https://github.com/music-assistant/server) (Apache-2.0): the relay idea behind HomePod volume from an iPhone
- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Apache-2.0): blur and refraction in the glass style
- [FFmpeg](https://github.com/FFmpeg/FFmpeg) (LGPL-2.1+): `AlacCodec.kt` is ported from its ALAC encoder

## License

[Apache License 2.0](LICENSE). `AlacCodec.kt` stays under LGPL-2.1+.

This project is not affiliated with Apple. HomePod, AirPlay and Apple TV are trademarks of Apple Inc.
