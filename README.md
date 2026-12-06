<div align="center">

<img src=".github/assets/banner.png" alt="GeoHook" width="100%">

<br>

[![Release](https://img.shields.io/github/v/release/syedtahseen/GeoHook?label=latest&logo=github&style=flat-square)](https://github.com/syedtahseen/GeoHook/releases)
[![Downloads](https://img.shields.io/github/downloads/syedtahseen/GeoHook/total?logo=github&style=flat-square)](https://github.com/syedtahseen/GeoHook/releases)
[![Android](https://img.shields.io/badge/Android-8.1%2B-3DDC84?logo=android&logoColor=white&style=flat-square)](#requirements)
[![License](https://img.shields.io/badge/License-GPL--3.0-orange?style=flat-square)](LICENSE)

**Choose a place on the map. Your apps will believe you are there.**

[Features](#features) · [Install](#install) · [How to use](#how-to-use) · [Help](#help) · [Credits](#credits)

</div>

---

## About

GeoHook is an Android app that lets you set your location to anywhere in the world. Pick a spot on the map, press **Play**, and the apps you choose will see that place as your real location.

It works through the **LSPosed** framework, so it changes the location inside the apps you select instead of using Android's "mock location" setting, which many apps detect or block.

Common uses: protecting your privacy, testing your own app in another city, and using region-based services.

---

## Features

- **Pick on the map**: tap anywhere, or search by place name, category, coordinates or a shared map link.
- **Travel a route**: choose a start and end point, pick walking, cycling or driving, and watch your location move along the way.
- **Floating joystick**: nudge your location while you are inside another app.
- **Natural movement**: optional gentle drift, adjustable accuracy, and realistic speed and direction.
- **Saved places**: keep your favourite spots and jump back to them anytime.
- **Backup and restore**: move your places and settings to a new phone.
- **Several map looks**: Default, Satellite, Terrain and more.

---

## Choose your version

Each release comes in two versions. If you are unsure, choose **Full**.

| | **Full** | **FOSS** |
|---|---|---|
| Map | Google Maps | OpenStreetMap-based |
| Best for | Most people | Privacy-focused users and phones without Google services |

---

## Requirements

- Android 8.1 or newer
- A rooted phone with [LSPosed](https://github.com/LSPosed/LSPosed) (recommended), or [LSPatch](https://github.com/LSPosed/LSPatch) if you do not have root

---

## Install

**With root (LSPosed)**

1. Download the latest APK from the [Releases](https://github.com/syedtahseen/GeoHook/releases) page and install it.
2. Open **LSPosed**, go to **Modules**, and turn **GeoHook** on.
3. Select **System Framework** and each app you want to change the location for.
4. Restart your phone, or force-stop the selected apps.

**Without root (LSPatch)**

1. Use LSPatch to patch the app you want, adding the GeoHook module.
2. Install the patched app.

---

## How to use

1. Open GeoHook and allow location access.
2. Search for a place, or tap the map to drop a pin.
3. Press **Play**. A blue circle shows your active location.
4. Open the app you selected. It now sees your new location.
5. Press **Stop** to return to your real location.

Tapping elsewhere on the map drops a new pin while your active location stays put. Press **Change location** to move the blue circle to the pin.

**To travel a route**, open the **Route** tab, set a start and end, choose how you are travelling, and press **Begin**.

---

## Help

<details>
<summary><b>The other app still shows my real location</b></summary>

Check that GeoHook is turned on in LSPosed and the app is selected. Make sure you pressed **Play**, then force-stop the app and open it again. Turning off Wi-Fi scanning in your phone's location settings can also help.
</details>

<details>
<summary><b>The map is blank (Full version)</b></summary>

The Full version needs a Google Maps key. If you downloaded a release and the map is blank, try the FOSS version.
</details>

<details>
<summary><b>The joystick does not appear</b></summary>

Allow **Display over other apps** for GeoHook in your phone settings, then turn the joystick off and on again in GeoHook's settings.
</details>

---

## Build it yourself

You need Android Studio, or JDK 17 with the Android SDK.

```bash
git clone https://github.com/syedtahseen/GeoHook.git
cd GeoHook
./gradlew assembleFossDebug     # FOSS version
./gradlew assembleFullDebug     # Full version, needs a Google Maps key
```

For the Full version, add your key to a `local.properties` file in the project folder:

```properties
MAPS_API_KEY=your_google_maps_key_here
```

Never commit this file.

---

## Privacy

GeoHook has no accounts and no tracking. Maps, search and routes use outside services, including Google, OpenStreetMap, OpenFreeMap and Esri. When you search or look up a route, what you type and the area you are viewing are shared with those services.

---

## Credits

- **[Syed Tahseen](https://github.com/syedtahseen)**: maintainer of GeoHook.
- **[Android1500](https://github.com/Android1500/GpsSetter)**: original author of GpsSetter, where this started.
- **[jqssun](https://github.com/jqssun/android-gps-setter)**: Android 14+ support, the FOSS build, the joystick and the modern design.
- **[LSPosed](https://github.com/LSPosed/LSPosed)**, **[MapLibre](https://github.com/maplibre/maplibre-native)** and **[microG](https://github.com/microg/GmsCore)**: the open-source projects GeoHook relies on.
- Map styles and ideas from **[Vela](https://github.com/PimpinPumpkin/Vela)**.

---

## License and disclaimer

GeoHook is free software under the [GNU GPL v3.0](LICENSE). It is based on GpsSetter and its forks, so their original license stays in place and any changes must remain open source.

GeoHook is meant for privacy, development and testing. Please follow the terms of the apps you use and your local laws. The authors are not responsible for how it is used.

<div align="center">

<sub>Found a bug or have an idea? <a href="https://github.com/syedtahseen/GeoHook/issues">Open an issue</a>.</sub>

</div>
