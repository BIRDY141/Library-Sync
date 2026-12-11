# Library Sync

One library for every game you own. Library Sync signs in to your Steam account and shows your
owned games, playtime and achievement progress in a single Material 3 Expressive app.

Built with Kotlin Multiplatform and Compose Multiplatform: one shared UI and one shared data layer
for Android, iOS and desktop.

---

## What works today

- **Steam sign-in** through Steam's own OpenID page, so your password never touches app code.
- **Your Steam library**: owned games, total and two-week playtime, last played, cover art.
- **Achievement progress** per game (unlocked / total, percentage, perfected state), with a
  detail sheet listing achievements, their icons, rarity and unlock dates where Steam reports them.
- **Browse**: search, sort (recently played, most playtime, achievement %, title A-Z), filter by
  platform, favourites, and a compact list mode.
- **Settings**: theme (system / light / dark), Material You dynamic colour, compact list,
  Steam Web API key, and per-platform sync, unlink and last-sync state.
- **Platforms**: Android app, desktop (JVM) app, and an iOS entry point.

## What does not work yet

- **GOG is not implemented.** The platform is listed so the UI is honest about where it is going,
  but `GogRepository` returns "not implemented" and no GOG account can be connected. There is no
  mock data anywhere in the app: if a library is empty, it is empty.
- **Per-achievement unlock state needs a Steam Web API key.** Progress counts (27 of 51) come from
  Steam's batch endpoint and always work. Knowing *which* achievements are unlocked requires
  `ISteamUserStats/GetPlayerAchievements`, which Steam only serves with a Web API key. Without one
  the detail sheet shows the counts, disables the Unlocked/Locked tabs and says so. Add a free key
  at [steamcommunity.com/dev/apikey](https://steamcommunity.com/dev/apikey) and paste it in Settings.
- **Only Steam is a real integration.** Adding a second platform means writing a new repository and
  mapping it to the shared `Game` model; the UI does not need to change.

## Requirements

| Requirement | Version | Notes |
| --- | --- | --- |
| JDK | 21 | Gradle runs on a Java 21 toolchain (see `gradle/gradle-daemon-jvm.properties`). |
| Android SDK | Platform 37, Build-Tools 37 | Needed for the Android app only. |
| Xcode | current | Needed for the iOS app, macOS only. |
| Gradle | 9.5.1 | Installed by the wrapper, nothing to install by hand. |

Kotlin 2.4.21, AGP 9.1.1, Compose Multiplatform 1.12.2, Ktor 3.6.2. Android `minSdk` is 24.

## Build and run

**Android.** Point Gradle at your SDK by creating `local.properties` in the repo root:

```properties
sdk.dir=/path/to/Android/sdk
```

(or export `ANDROID_HOME`), then:

```bash
./gradlew :androidApp:assembleDebug      # APK in androidApp/build/outputs/apk/debug/
./gradlew :androidApp:installDebug       # install on a connected device
```

**Desktop.**

```bash
./gradlew :desktopApp:run
```

**iOS.** Open `iosApp/iosApp.xcodeproj` in Xcode and run it there; the Kotlin framework is built by
the Xcode build phase.

**Tests.**

```bash
./gradlew :shared:jvmTest        # shared logic and ViewModel tests
./gradlew :shared:testAndroidHostTest
```

If `./gradlew` answers `Permission denied` on Linux or macOS, the executable bit is missing from
your checkout: `chmod +x gradlew`.

## Module layout

```
shared/
  commonMain/   All UI, the ViewModel, repositories, models - the real code
  androidMain/  Android actuals: OkHttp, SharedPreferences, RSA via JCA, Steam WebView sign-in
  iosMain/      iOS actuals: Darwin engine, NSUserDefaults, hand-rolled RSA
  jvmMain/      Desktop actuals: OkHttp, JSON file storage
  commonTest/   Tests, using Ktor's MockEngine
androidApp/     Activity entry point only
desktopApp/     Window entry point only
iosApp/         Xcode project and Swift entry point
```

Platform-specific pieces are wired with `expect` / `actual` (`createPlatformHttpClient`,
`createPlatformSessionStorage`, `encryptSteamPasswordRsaPkcs1`, `SteamLoginDialog`, `BackHandler`,
`PlatformColorScheme`). Adding a platform means adding actuals, not touching the UI.

## Where the Steam sign-in lives

- `shared/src/androidMain/kotlin/com/example/librarysync/ui/components/SteamLoginDialog.android.kt`
  - a full-screen `WebView` on Steam's OpenID page, with the URL interception, cookie capture and
  the page-readiness guard Steam's React login needs.
- `shared/src/commonMain/kotlin/com/example/librarysync/data/SteamRepository.kt`
  - everything else: building the OpenID URL, verifying the assertion, resolving the profile,
  fetching the library, batching achievement progress, and the store metadata.

The iOS and desktop targets have their own `SteamLoginDialog` actuals, so they are worth testing on
a real device before assuming sign-in behaves the same there.

## Settings that matter

- **Steam Web API Key** - optional but needed for per-achievement unlock state and unlock dates.
  Stored with your session on the device.
- **Theme** - System / Light / Dark, plus Material You dynamic colour on Android 12+.
- **Compact Library List** - denser rows instead of full cards.

## Known limitations

- The Steam access token, API key and cookies are stored in plaintext (SharedPreferences,
  NSUserDefaults, or a JSON file on desktop). Auto-backup is disabled on Android so they do not
  travel into cloud backups, but encrypted-at-rest storage is still to do.
- No offline cache with a time-to-live: each sync asks Steam again from scratch.
- Library parsing and state writes currently happen on the main thread; large libraries will show
  some jank until that moves off it.
- There is no dependency injection; the ViewModel constructs its repositories.
