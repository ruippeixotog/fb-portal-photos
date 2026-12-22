# meta-portal-fb-photos

**This is an unofficial project. It is not affiliated with, endorsed by or supported by Meta.**

**FB Photos** is an Android app for a Facebook (Meta) Portal that shows your Facebook photos as a full-screen, shuffled
slideshow whenever the Portal is idle.

- Connects with Facebook's device login: the Portal shows a code (and a QR code), you enter it at
  facebook.com/device on your phone.
- The app icon opens the setup screen until Facebook is connected, and the slideshow after that.
  The gear in the slideshow's top-right corner opens settings; a tap anywhere else closes it.
- Settings: which photos (posted by you, tagged with you, or both), how often they change, and whether
  to show the time and weather or the date each photo was posted.
- Clock, date and current weather in the corner of the slideshow. Weather comes from Open-Meteo; the
  location (and °C/°F) from an IP lookup on ipwho.is, refreshed daily.
- A device login lasts about 60 days and can't be extended: Facebook rejects
  `grant_type=fb_extend_sso_token` for it ("The access token was not obtained using single sign-on").
  In the last week the slideshow shows a banner asking to renew, which repeats the device login.
- Re-fetches the photo list every 6 hours (Facebook image URLs expire) and caches up to 400 MB of photos.

## Facebook setup

Follow [docs/facebook-setup.md](docs/facebook-setup.md). It covers registering as a Meta developer,
creating the app, adding the photos permission, turning on device login, and adding Testers.

## Build and install

Needs JDK 17 and the Android SDK (`brew install --cask temurin@17 android-commandlinetools`).
`gradle/gradle-daemon-jvm.properties` makes Gradle run the build on JDK 17 whichever `java` starts
`./gradlew`; Gradle 8.11 does not run on newer JDKs such as 25.

Before the first build:

1. Copy `facebook.properties.example` to `facebook.properties` and fill in your Meta app's App ID and
   client token (see [Facebook setup](#facebook-setup)). The file is git-ignored. Without it the app
   builds but only shows a "no Facebook App ID" message.
2. Point the build at the Android SDK, either with `ANDROID_HOME` or with a git-ignored
   `local.properties` containing `sdk.dir=/opt/homebrew/share/android-commandlinetools`.

Then, with the Portal connected over adb:

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant net.ruippeixotog.metaportalfbphotos android.permission.WRITE_SECURE_SETTINGS
```

The last command lets the app's **Show photos when idle** button set itself as the Portal's screensaver.

The Portal launcher puts its own screensaver back every time it starts (for example after a reboot).
Once FB Photos has been chosen, it restores itself straight away when it's running, within a few
minutes of a reboot, and otherwise within 15 minutes.

If the Immortal launcher is installed, turn off **Settings → Screensaver → Show the photo-frame
screensaver** in Immortal first. Otherwise Immortal opens its own photo frame on top of this one.

## Icon

The launcher icon is drawn in `art/*.svg` and rendered to fixed-size bitmaps, because the Portal
launcher draws vector icons at 1x and scales them up:

```bash
rsvg-convert -w 432 -h 432 art/icon_background.svg -o app/src/main/res/drawable-nodpi/ic_launcher_background.png
rsvg-convert -w 432 -h 432 art/icon_foreground.svg -o app/src/main/res/drawable-nodpi/ic_launcher_foreground.png
```

## License

MIT. See [LICENSE](LICENSE).
