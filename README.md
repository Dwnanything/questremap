# QuestRemap

**Your controllers, your controls.**

QuestRemap is an offline Android utility for editing and saving controller mapping profiles, inspecting game-controller devices, and testing inputs delivered to the app while it is in the foreground.

QuestRemap is an independent community project and is not affiliated with or endorsed by Meta.

## Important platform limitation

QuestRemap does **not** remap controller input system-wide. A regular third-party Android application can inspect devices and handle key/motion events delivered to its own focused window. `InputManager` device discovery does not grant permission to intercept or replace events dispatched to other applications. Android event injection is restricted to privileged/system capabilities, which an ordinary sideloaded app does not have. OpenXR action bindings are scoped to the OpenXR application and do not modify the headset's system input routing. Quest firmware and app policies may further affect whether controller events are exposed to a particular Android activity.

Accordingly, the editor and remapping engine provide local profile editing and an in-app input test/translation path only. They cannot change controls in other Quest games. No root access, privileged permission, accessibility workaround, or system-file modification is used. The app does not claim that a profile is active outside QuestRemap.

The app uses Android's public `InputManager`, `InputDevice`, `KeyEvent`, and `MotionEvent` APIs to enumerate available devices and inspect input delivered to its own activity. Generic gamepad key mappings are best-effort: controller key codes and analog axes can vary by headset firmware, controller generation, and app/runtime. Analog axes are observed as values and are not converted into system-wide button events.

Relevant public API references:

- [Android InputManager](https://developer.android.com/reference/android/hardware/input/InputManager)
- [Android InputDevice](https://developer.android.com/reference/android/view/InputDevice)
- [Android KeyEvent](https://developer.android.com/reference/android/view/KeyEvent)
- [Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent)
- [Khronos OpenXR specification: input actions](https://registry.khronos.org/OpenXR/specs/1.1/html/xrspec.html)
- [Meta Horizon developer documentation](https://developers.meta.com/horizon/documentation/native/android/)

These are API references, not a claim that the Quest 2 exposes every Touch controller control to a third-party Android activity.

## Features

- Independent left/right physical-input mappings, with outputs selectable from either controller.
- Thumbstick direction controls are represented as additional mappable controls.
- One-step mappings support swaps and cycles without recursively translating outputs.
- Duplicate source assignments are prevented; duplicate destinations are reported as conflicts.
- Per-mapping enable switches, global enable switch, and reset to original mappings.
- Local profiles: create, rename, duplicate, delete, and switch; the last selected profile is restored.
- Controller diagram editor and foreground input testing.
- Live app-focused button and thumbstick-direction monitor.
- Live trigger and grip analog-value meters.
- Two-hand controller testing dashboard with reported connection state, live stick positions, pressure meters, and a bounded physical-event history.
- Separate physical event readings from the app-local mapped-output preview; unsupported/unknown-hand devices remain raw and are not translated.
- Controller compatibility details from Android `InputManager`.
- Dedicated system compatibility checker that distinguishes app-local and privileged capabilities.
- JSON profile export/import through Android Storage Access Framework.
- No network, account, personal-data, or unnecessary Android permissions.

## Build

Open this directory in Android Studio with Android SDK Platform 35 installed, or build with Gradle 8.9+ and JDK 17:

```sh
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

To sign release builds, create an untracked `signing.properties` in the project root:

```properties
storeFile=/absolute/path/to/keystore.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Then run `./gradlew assembleRelease`. Without signing properties, Gradle produces an unsigned release APK. Do not commit the signing file or keystore.

## GitHub Actions

The `Android build` workflow runs on pushes to `main` and can also be started with **Actions → Android build → Run workflow**. It uses JDK 17, installs Android SDK Platform 35, runs `./gradlew check`, and uploads the resulting APK as a downloadable artifact.

To have CI build a signed release APK, configure all four repository or organization Actions secrets:

- `KEYSTORE_BASE64` — base64-encoded JKS/PKCS12 keystore file
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

If any signing secret is missing, CI builds and uploads the debug APK instead. Incomplete signing credentials generate a workflow warning; malformed keystore data fails the build rather than silently producing an unsigned release.

## Project layout

- `model/` — controller controls, mappings, and profiles
- `engine/` — deterministic, one-step mapping logic and conflict checks
- `input/` — Android device discovery and event decoding
- `storage/` — local profile persistence
- `ui/` — controller diagram
- `MainActivity.kt` — navigation, screens, and app-focused input test
