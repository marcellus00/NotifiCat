# NotifiCat

NotifiCat applies notification settings to all existing notification categories of a selected Android app in one operation. It's especially useful on older phones, such as the Galaxy A50 running Android 11, where the system settings may offer an app-wide notification switch but no way to set sound, vibration, or lock-screen behavior for all categories at once.

## Features

- Turn categories on or off and set alert, silent, pop-up, or minimized behavior.
- Set the notification sound, vibration, app icon badges, lock-screen visibility, and whether a category can bypass Do Not Disturb.
- Leave individual settings unchanged. NotifiCat reads each category back after applying changes and reports any it could not verify.
- Save named profiles on the device and apply them to another app's categories.
- Search for apps by name or package name. Enable **Show system apps** to include system apps.
- Follow the system light or dark theme. The launcher icon includes a monochrome layer for compatible themed launchers on Android 13 and later.

## Requirements

- NotifiCat requires Android 11 or later and was tested on a Samsung Galaxy A50 running Android 11. The firmware must allow Shizuku to read and update other apps' notification categories.
- Install and start [Shizuku](https://shizuku.rikka.app/guide/setup/). The tested setup uses Shizuku started through ADB and does not require root.

## Usage

1. Open NotifiCat, tap **Connect Shizuku**, and grant access.
2. Tap **Select an app**, choose the target app, and select the settings you want to change.
3. Tap **Apply to all categories** and confirm.

Use **Save as profile…** to reuse a set of settings. On another app, open **Apply profile…** and tap the profile name to apply it immediately. The **Show reset prompt** option in the overflow menu controls whether switching apps with pending selections prompts you to clear the form.

NotifiCat updates categories the target app has already created. Android still controls app-wide notification permission and group settings separately. Alert behavior, pop-ups, and minimization all depend on channel importance, so some combinations cannot be applied together.

## Build and install

Use PowerShell, JDK 11, the Android API 30 platform, and Android Build Tools 34. The first build downloads the Shizuku libraries from Maven Central and creates a local signing key in `.toolchain`. Keep that key to install updates over an existing copy.

```powershell
./build.ps1 -AndroidJar 'C:/Android/platforms/android-30/android.jar' -BuildTools 'C:/Android/build-tools/34.0.0'
adb install -r build/NotificationManager.apk
```

## License

NotifiCat is released under the [MIT License](LICENSE).
