# Burning Time

A timer that looks like a fire. Each log is 15 minutes, up to four logs. Each stick of kindling is 5 minutes. When the last log burns down, time is up.

- **Web version:** https://sarrach.github.io/burning-time/
- **Android app:** [burning-time.apk](https://github.com/sarrach/burning-time/releases/latest/download/burning-time.apk) (always the newest build)

## Using it

| Do this | To |
| --- | --- |
| − and + | Take away or add 5 minutes |
| START, or hold the logs | Light the fire |
| Tap the logs while it burns | See the minutes left, in smoke |
| Tap the flame | Turn the sound on or off |
| Tap the logs before lighting | See how many fires you have burned to the end |
| Three dots, top right of the setup screen | Open settings |

Settings cover sound, weather, dimming from 9pm to 6am, and clearing the ash. The Android app adds the quiet phone switch (Do Not Disturb while a fire burns) and the version.

The Android app also has an end alarm, a lock screen notification with "Add a log" and "Put out", a home screen widget, long press shortcuts, and a Quick Settings tile.

## How it is built

There is one app, `index.html`, with no libraries and no build step. The web version is that file served by GitHub Pages. The Android app is the same file inside a small native shell that does what a web page can't.

| File | What it does |
| --- | --- |
| `index.html` | Everything on screen: the fire (`class Fire`), the sound (`class Snd`), the smoke numbers, weather, settings, and the timer |
| `sw.js` | Lets the web version open offline |
| `manifest.webmanifest`, `icon*`, `apple-touch-icon.png` | Name and icons for installing the web version |
| `.github/workflows/android.yml` | Builds, signs and publishes the Android app |

The Android files are in `android/app/src/main/java/io/github/sarrach/burningtime/`:

| File | What it does |
| --- | --- |
| `MainActivity.java` | Shows `index.html` and gives it the `window.Android` bridge |
| `Fire.java` | The saved fire, the alarms, the notification, the widget, Do Not Disturb, and background weather |
| `FireArt.java` | Draws the fire for the widget and the lock screen |
| `FireReceiver.java` | Handles the alarms, the notification buttons and the widget tap |
| `FireWidget.java`, `FireTile.java` | The widget and the Quick Settings tile |

### Things to know before changing it

- **The fire is drawn in two places.** The widget and lock screen can't run the page, so `FireArt.java` is a copy of the drawing in `index.html`. Change both together.
- **The page and the app each hold the fire.** The page sends its state through `Android.state()`. A change made outside the page (a notification button, the tile, the widget) raises a number called `rev`. The page picks that change up in `pull()`, and until it has, the app ignores the page's older state.
- **Settings and the ash count live in the page's local storage.** They survive an update and are lost on an uninstall. The web and Android versions do not share them.
- **Weather** comes from [Open-Meteo](https://open-meteo.com/), using a location rounded to one decimal place. While the app is closed, the widget and lock screen fetch it themselves.
- **The widget moves** by flipping through six stills. The lock screen picture is a single still, redrawn about every five minutes.
- **Recorded sound:** if a file called `fire.mp3` is added next to `index.html`, both versions play it under the generated crackle.

Two addresses help with testing on the web: add `#demo` for a fire where a log lasts 15 seconds, or `#rain`, `#snow`, `#wind` or `#night` to force those conditions.

## Releasing

Push to `main`. GitHub Pages updates the web version. If `index.html` or anything in `android/` changed, the workflow also builds a signed APK and publishes it as release `v1.0.N`, where `N` is the build number and the Android version code.

When files in the web version change, raise the number in `CACHE` at the top of `sw.js`.

The Android app looks at the latest release at most every six hours when it is opened. If there is a newer one, "UPDATE READY" appears at the top of the setup screen, and a tap downloads it.

### The signing key

Android only installs an update over the old app if both are signed with the same key. The key is not in this repository, and must never be. The workflow reads it from two repository secrets, `KEYSTORE_B64` and `KEYSTORE_PASSWORD`. If they are missing, the build uses a throwaway key, and that build will not install over an earlier one.
