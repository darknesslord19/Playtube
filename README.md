# DarknesTube

A lightweight, anonymous YouTube client for Android (Kotlin, Material 3, NewPipeExtractor).

- No Google account, no API keys, no tracking
- Package: `com.play.tube`

## Changes in this fork

- Whole UI in Turkish (default region: Turkey)
- Bottom menu tabs can be switched on/off in Settings -> General (Music, Movies, Shorts, Subscriptions, Downloads)
- New **Filmler** (Movies) tab with category chips (Animasyon, Aksiyon, Fantastik, Bilim Kurgu, Korku, ...);
  categories can be added/removed in Settings -> General -> Movies
- New optional **Shorts** tab (a list of short clips; off by default)
- Turkish dub is the default audio track when a video has one; switch to the original audio in
  Settings -> Video settings or from the player's audio track menu
- The upstream signature check and upstream update server were removed (a fork is signed with its own key)

## Build

```bash
./gradlew assembleDebug      # debug APK -> app/build/outputs/apk/debug/
```

Without any extra files the app is signed with the standard Android debug key.
To sign with your own key, add `app/playtube.keystore` and `app/keystore.properties`
(`storePassword`, `keyAlias`, `keyPassword`). Never commit those two files.

## License and credits

PlayTube is free software, released under the **GNU General Public License v3.0**
(see [`LICENSE`](LICENSE)). It comes with **no warranty**.

PlayTube is a **modified version of [SparkTube](https://github.com/devfahim00/SparkTube) 1.4.2**
by devfahim00, modified by Hridoy Hasan Mishor in 2026. SparkTube is built on
[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) by the NewPipe team.

Third-party libraries and data sources are listed in [`NOTICE`](NOTICE) and inside the app
(Settings -> About app). Privacy: see [`PRIVACY.md`](PRIVACY.md).

Source code: https://github.com/darknesslord19/Playtube
Based on: https://github.com/CyberPuIse/Play-Tube (GPL-3.0, history preserved)

PlayTube is not affiliated with, endorsed by or sponsored by YouTube or Google.
YouTube is a trademark of Google LLC.
