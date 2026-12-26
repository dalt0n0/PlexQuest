# Contributing to PlexQuest

Thanks for helping build a better Plex experience on Meta Quest.

## Getting started

1. Fork the repo and clone your fork
2. Open in Android Studio (Hedgehog or later)
3. Let Gradle sync — no extra setup needed
4. Run on a connected Quest via ADB or Android Studio's wireless debug

## Dev setup for Quest

```bash
# Enable developer mode on your Quest via the Meta Quest companion app
# Then connect via USB or Wi-Fi ADB:
adb connect <quest-ip>:5555
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Project structure

See the table in the [README](README.md#how-it-is-put-together).

## Contribution guidelines

- Keep PRs focused: one feature or fix per PR
- Every screen has to work in a small window. `ScreensTest` renders screens at several sizes into `app/build/outputs/roborazzi`; add yours and look at the pictures
- Anything that must survive the window closing belongs in `AppGraph`, not in a composable
- Run `./gradlew testDebugUnitTest lintDebug` before opening a PR
- Test on a headset when you can

## Roadmap / good first issues

See [ROADMAP.md](ROADMAP.md) for what's planned. Items marked **help wanted** are good starting points.

## Code of conduct

Be respectful. This is a fan project; keep it fun.
