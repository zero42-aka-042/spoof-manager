# spoof manager (`io.github.zero42_aka_042.spoofmanager`)

A fork of [whew-inc/FakeGApps](https://github.com/whew-inc/FakeGApps), rewritten for **LSPosed / libxposed API 102** with a Jetpack Compose dark-themed GUI and per-app signature spoofing configuration.

## Features
- **libxposed API 102** support (`XposedModule`, `RemotePreferences`, `META-INF/xposed/*`).
- Per-app spoofing rules:
  - **Disabled (`DISABLED`)** — signature is not spoofed.
  - **From manifest (`MANIFEST`)** — classic FakeGApps behavior (`<meta-data android:name="fake-signature">`, e.g., microG / FakeStore).
  - **Custom signature (`CUSTOM`)** — spoof with a custom DER certificate in hex format.
- Global spoofing toggle and default manifest-spoofing toggle.
- Android 9–17 support (`PackageInfo.signatures` and `PackageInfo.signingInfo`).

## Build
1. Open the project in Android Studio, or build via Gradle Wrapper:
   ```bash
   gradle wrapper
   ./gradlew assembleRelease
   ```
2. Install the APK on a device running a framework that supports **libxposed API 102** (e.g., Vector 2.2+ / LSPosed API 102).
3. Enable **spoof manager** in the **System Framework** (`system`) scope and reboot the device.

> [!WARNING]
> **Potential false-positive antivirus detection**
>
> Some antivirus engines may incorrectly flag certain project files, including R8 mapping files, as malicious (e.g. `Trojan:Script/Wacatac.B!ml`).
>
> This detection was reported to VirusTotal and subsequently changed after reanalysis.
>
> This is believed to be a false positive. However, users are encouraged to verify downloaded files using their own security tools and compare their SHA-256 hashes with the published release checksums.

## Credits

Spoof Manager is a fork of
[whew-inc/FakeGApps](https://github.com/whew-inc/FakeGApps).

Original project authors retain credit for their contributions.
Spoof Manager extends the original project with libxposed API 102
support, a Jetpack Compose interface, and per-app configuration.
