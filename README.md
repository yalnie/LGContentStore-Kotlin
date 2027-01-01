# LG Content Store but in Kotlin

[![Android CI](https://github.com/yalnie/LGContentStore-Kotlin/actions/workflows/android.yml/badge.svg)](https://github.com/yalnie/LGContentStore-Kotlin/actions/workflows/android.yml)

Unofficial android client for browsing and downloading content from the LG webOS Content Store, with automatic ipk decryption feature!

Built with Kotlin, Jetpack Compose, Retrofit, OkHttp, Gson and Coil.

UI icons are Material Symbols Rounded (Google Fonts, Apache License 2.0) stored as Android vector drawables.

## Screenshots

<table align="center">
  <tr>
    <td align="center"><a href=".github/screenshots/screenshot-1.jpg"><img src=".github/screenshots/screenshot-1.jpg" width="210" alt="Screenshot 1"></a></td>
    <td align="center"><a href=".github/screenshots/screenshot-2.jpg"><img src=".github/screenshots/screenshot-2.jpg" width="210" alt="Screenshot 2"></a></td>
    <td align="center"><a href=".github/screenshots/screenshot-3.jpg"><img src=".github/screenshots/screenshot-3.jpg" width="210" alt="Screenshot 3"></a></td>
  </tr>
  <tr>
    <td align="center"><a href=".github/screenshots/screenshot-4.jpg"><img src=".github/screenshots/screenshot-4.jpg" width="210" alt="Screenshot 4"></a></td>
    <td align="center"><a href=".github/screenshots/screenshot-5.jpg"><img src=".github/screenshots/screenshot-5.jpg" width="210" alt="Screenshot 5"></a></td>
    <td align="center"><a href=".github/screenshots/screenshot-6.jpg"><img src=".github/screenshots/screenshot-6.jpg" width="210" alt="Screenshot 6"></a></td>
  </tr>
  <tr>
    <td align="center"><a href=".github/screenshots/screenshot-7.jpg"><img src=".github/screenshots/screenshot-7.jpg" width="210" alt="Screenshot 7"></a></td>
    <td align="center"><a href=".github/screenshots/screenshot-8.jpg"><img src=".github/screenshots/screenshot-8.jpg" width="210" alt="Screenshot 8"></a></td>
    <td align="center"><a href=".github/screenshots/screenshot-9.jpg"><img src=".github/screenshots/screenshot-9.jpg" width="210" alt="Screenshot 9"></a></td>
  </tr>
  <tr>
    <td align="center" colspan="3"><a href=".github/screenshots/screenshot-10.jpg"><img src=".github/screenshots/screenshot-10.jpg" width="210" alt="Screenshot 10"></a></td>
  </tr>
</table>


## Features

- **Home** mirrors the Content Store discovery feed (featured carousel + regional shelves).
- **TV Shows & Movies** with media details: genre, running time, rating, year, cast/director, trailers/photos and episodes.
- **Season switching** with an *Other Seasons* menu and episode list.
- **Watch Now** links built from the Content Store `exec_list` (Prime Video, Netflix, YouTube and other providers) opened through Android's browser/app handler — no web-search fallback.
- **Apps & Games** using the device-compatible SDP app catalog with real package IDs, ratings, category filters and rank filters.
- **App details** with rating, category, seller, seller ID, version, package ID, numeric web-store package ID, sizes, age rating and screenshots.
- **Customers also installed** and **Recommended apps** fetched from the Content Store recommendation API.
- **Seller apps** dialog using Content Store search, filtered to apps available on the TV.
- **Rate this app** 5-star dialog from the detail title bar. (dont spam it too much u can be banned)
- **Search** with word suggestions (Content Store `auto_keyword` + local catalog matches), popular keywords, persisted **Recent Searches** (max 5) and persisted **Recent Results** / recently viewed items (max 6).
- **Fullscreen image viewer** with swipeable carousel, pinch zoom, download-to-gallery support and a near-black backdrop.
- **Downloads** saved directly to `Download/ContentStore` as installable `com.example.hi_version.ipk` files.
- **Streaming NCG/IPK decryption** with automatic Right Object (RO) CEK exchange when needed.
- **Settings** for store country/language, force-enabling hidden TV Shows/Movies sections, TV file import guide and downloaded packages.

## Requirements

- Android 7.0+ (minSdk 24, targetSdk 37)
- JDK 17
- Android SDK with compile SDK 37.1
- Your own TV files (not bundled with the app):
  - `device.json` — SDX service-request headers from your TV
  - `/proc/cmdline` — used for the TV device identifier when decrypting protected packages

## Getting the TV files

On a rooted(not sure) LG webOS TV:

```sh
luna-send -n 1 -f luna://com.webos.service.sdx/getHttpHeaderForServiceRequest '{}' > /tmp/device.json
cat /proc/cmdline > /tmp/cmdline
```

Import both files in the app's Welcome screen. The app does not include any device headers, MAC address, serial number or account credentials.

## Build

```sh
./gradlew assembleDebug
```

Or with a local Gradle 9.9.x installation:

```sh
gradle assembleDebug
```

## Project structure

```
app/src/main/java/com/webos/app/discovery/
├── MainActivity.kt              # Navigation, tabs, responsive layouts
├── data/
│   ├── drm/                    # NCG v2 + IPK streaming decryptor, RO client, CEK store
│   ├── model/                  # SDP/SADF models, app/media models, locale models
│   ├── network/                # Retrofit service, auth interceptor, device config store
│   └── repository/             # Catalog, search, details, recommendations, downloads
└── ui/
    ├── screens/                 # Home, apps, media, detail, search, settings, welcome
    ├── theme/                   # Material 3 Expressive theme
    └── viewmodel/               # StoreViewModel and UI state
```

## Notes

- You can be banned from lg content store when rating apps(there is no limit like tv), be careful
- LG endpoints and response formats can change without notice.
- Live Right Object requests should be kept rare; fetched CEKs are cached locally.
- See `NCG_DECRYPTION_GUIDE.md` for details about package decryption and the RO exchange.

## Todo

- add kmp with hydraulic conveyor for other OSs

## Special thanks

- **[lenylxx](https://github.com/lennylxx)** for [lg-ipk-download](https://github.com/lennylxx/lg-ipk-download)
