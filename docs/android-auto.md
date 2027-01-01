# Android Auto Guide

How to build the `vagcan` Android Auto app (`apps/android/`), sideload it onto a real car head unit without a Google Play Console account using **Shizuku** + **KingInstaller**, and import your car profile.

> **Read-only by design.** The Android app talks to the ESP32-C3 dash over BLE and never sends UDS write requests or clears fault codes.

## Why sideloading needs KingInstaller + Shizuku

Android Auto's Desktop Head Unit (DHU) accepts plain `adb install` builds in developer mode, but a **real car head unit** runs `CAR.VALIDATOR` against Android's `PackageManager.getInstallSourceInfo()` metadata. On Android 14+, `CAR.VALIDATOR` checks **two** separate fields for `CarAppService` (`<uses name="template" />`) apps:

| Field | Required for Android Auto | What `adb install -i com.android.vending` writes |
|---|---|---|
| `installerPackageName` (*Installed by*) | `com.android.vending` | `com.android.vending` |
| `initiatingPackageName` (*Requested by*) | System Package Installer (`com.google.android.packageinstaller` or OEM equivalent) — **never** `com.android.shell` | `com.android.shell` (**denied**) |

Because of that split:

- **`adb install -i com.android.vending`** and silent Shizuku installers (such as *Install with Options* or `pm install`) always record `initiatingPackageName = com.android.shell`, so `CAR.VALIDATOR` denies the package even with Android Auto's *Unknown sources* enabled.
- **Post-install rewriting** (`pm set-installer`) is blocked by a certificate check for every UID, including shell and root.
- **KingInstaller** works by launching the stock system Package Installer UI (`ACTION_INSTALL_PACKAGE`) with `EXTRA_INSTALLER_PACKAGE_NAME = com.android.vending` and `EXTRA_NOT_UNKNOWN_SOURCE = true`. In **Shizuku mode**, it starts that activity as UID `2000` (`com.android.shell`, which holds `INSTALL_PACKAGES`) so the system installer honors the extras, while tapping **Install** in the system dialog commits the session from the system Package Installer itself (`initiatingPackageName = com.google.android.packageinstaller`).

## 1. Get the APK

Either download the latest prebuilt APK from GitHub Releases (rebuilt automatically on every push to `master`):

- **[`vagcan-android-auto.apk` (`latest`)](https://github.com/pashokitsme/vagcan/releases/download/latest/vagcan-android-auto.apk)**

Or build locally — requires JDK 21, the Android SDK, and NDK r28 (`just aa-build` resolves or provisions `cargo-ndk` and the `aarch64-linux-android` target automatically):

```sh
just aa-build          # debug APK:   apps/android/app/build/outputs/apk/debug/app-debug.apk
just aa-build-release  # release APK: apps/android/app/build/outputs/apk/release/app-release.apk
```

Copy the resulting single APK to the phone (USB, file server, messenger, etc.).

> Single-APK builds work with this method; split APK bundles (`.apks`/`.xapk`) cannot receive the required install-source metadata.
>
> **Signing note:** `.github/workflows/android-release.yml` signs the `latest` release APK with a persistent keystore when the repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` are configured. For local builds (`just aa-build` and `just aa-build-release`) to use the same key so debug/release builds update in place over CI releases, set `VAGCAN_KEYSTORE_PATH`, `VAGCAN_KEYSTORE_PASSWORD`, `VAGCAN_KEY_ALIAS`, and `VAGCAN_KEY_PASSWORD` in the environment or in `~/.vagcan/android-signing.env` (`chmod 600`). Without those variables, builds fall back to the default Android debug keystore.

## 2. Install Shizuku-Next and KingInstaller

Download and install both APKs normally on the phone:

- **[Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next/releases/latest)** — actively maintained fork of Shizuku with Android 15–17 support and the same API. *(If the original `RikkaApps/Shizuku` is already installed, uninstall it first — the signing keys differ.)*
- **[KingInstaller](https://github.com/fcaronte/KingInstaller/releases/latest)** (`v2.6.4+`).

> **Shizuku does not need to stay running.** It is only needed while installing or updating the APK. Once `dev.vagcan.dash` is installed, Android stores the install-source metadata permanently across reboots — you can stop Shizuku and leave auto-start disabled.

## 3. Install `vagcan` for Android Auto

1. **First install only:** uninstall any previous `dev.vagcan.dash` that was installed via `adb` (otherwise the old shell initiator can remain).
2. Open **Shizuku-Next** and start the server via **Wireless debugging** (enable *Wireless debugging* in Android Developer options and pair with the code). Wait until it shows **Running**.
3. Open **KingInstaller**:
   - Turn on the **Shizuku** toggle and grant Shizuku permission when prompted.
   - Pick the downloaded or built APK (`vagcan-android-auto.apk`, `app-release.apk`, or `app-debug.apk`), tap **Install**, and confirm in the system Package Installer dialog.
   - Verify KingInstaller's post-install check turns green:
     - **Installed by:** `Play Store` (`com.android.vending`)
     - **Requested by:** `Package Installer` (`com.google.android.packageinstaller`)

Device notes:

| Phone / ROM | Recommended KingInstaller method |
|---|---|
| Pixel (Android 15–17) | **Shizuku** (or **Classic** on stock Android 16 if it passes the check) |
| Xiaomi / POCO / Redmi (HyperOS / MIUI) | **Shizuku** — also enable *Install via USB* and *USB debugging (Security settings)* in Developer options |
| Samsung (One UI, Android 16–17) | **Classic** (no switch) — One UI strips extras when launched from shell |

Optional CLI verification over ADB:

```sh
adb shell dumpsys package dev.vagcan.dash | grep -E "installerPackageName|initiatingPackageName|packageSource"
```

Expected: `installerPackageName=com.android.vending` and `initiatingPackageName=com.google.android.packageinstaller` (or OEM package installer, never `com.android.shell`).

## 4. Enable Unknown Sources in Android Auto

This is Android Auto's own developer toggle, separate from Android's *Install unknown apps*:

1. On the phone, open **Settings → Android Auto** (or search *Android Auto* in Settings).
2. Scroll to **Version** and tap it **10 times** to unlock Developer mode.
3. Open the **⋮** menu → **Developer settings** → turn on **Unknown sources**.
4. Open Android's **App info** for **Android Auto** → **Force stop** and **Clear cache** so `CAR.VALIDATOR` drops any cached denial.
5. Reopen **Android Auto → Customize launcher** and confirm **vagcan** appears in the list.

## 5. Import the car profile

Export the car's single-source `.vagprofile` from the laptop and serve it over HTTP with a QR code:

```sh
vagcan export-profile --qr
```

If the phone reaches the laptop over a VPN/Tailscale interface instead of local Wi-Fi, pass the reachable IPv4 address explicitly:

```sh
vagcan export-profile --qr --host <IP>
```

Open **vagcan** on the phone, scan the QR code to import the profile, then connect the phone to the car. When the ESP32-C3 dash is powered on, `vagcan` connects over BLE automatically and streams live telemetry, `0–100` stopwatch data, and read-only ECU faults to the head unit.

## Updating and troubleshooting

- **Updating the APK:** install new builds **on top** through KingInstaller (no need to uninstall `vagcan` or re-import the profile). Never overwrite it with plain `adb install -r`, which resets `initiatingPackageName` to `com.android.shell` and hides the app from the car.
- **Desktop Head Unit testing:** for desk development without a car, `just aa-install` + `just aa-dhu` works directly with Android Auto's DHU.
- **App missing from the car:** check the `CAR.VALIDATOR` log tag (via `adb logcat -s CAR.VALIDATOR` or Shizuku-Next's built-in log viewer), confirm `initiatingPackageName` is not `com.android.shell`, verify *Unknown sources* is enabled in Android Auto Developer settings, and clear Android Auto's cache.
