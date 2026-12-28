<div align="center">

[Русский](README.md) · **English**

# Glide TV

**A customizable home screen, live wallpapers, and cleanup tools for Android TV and Google TV.**<br>
Built for the remote. Glide Home and in-app updates come in a single APK.

[![Build](https://github.com/Kw3nty/glide-tv/actions/workflows/build.yml/badge.svg)](https://github.com/Kw3nty/glide-tv/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/Kw3nty/glide-tv?color=72ead2)](https://github.com/Kw3nty/glide-tv/releases/latest)
![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-3DDC84?logo=android&logoColor=white)

**[Download APK](https://github.com/Kw3nty/glide-tv/releases/latest)** · [Install](#install) · [Glide Home](#glide-home) · [Screen savers](#screen-savers) · [Turbo](#turbo) · [Build](#build)

<img src="docs/screenshots/glide-peaks-en.jpg" width="900" alt="Glide Home with clock, weather and a translucent app dock over a mountain landscape">

</div>

## What's new in 0.5.1

- **CleanYourTV** now covers 565 TV profiles and 2,298 packages, up from 472 profiles and 2,044 packages. The APK includes [revision eb7624e](https://github.com/Gathin23/cleanyourtv/tree/eb7624ec0eaea2a2d255b114655594d25deb7d63) from December 27, 2026.
- **Recommendations update independently of the APK.** Glide TV and Glide Home check for database updates when opened, at most once a day. In **Settings → CleanYourTV database**, switch off automatic checks or select **Update database** at any time. Updating the database never disables apps automatically.

### Wallpaper and screen savers since 0.5.0

- **Still wallpapers** and rotating landscapes now come from Wallhaven. No key is required.
- **Video search** for Glide Home wallpapers and screen savers now lets you choose between Wikimedia Commons (the default) and Pixabay. GIFs have a separate filter.
- **[Connect Pixabay](#connect-pixabay)** by scanning a one-time QR code with your phone or entering your personal API key with the remote. Confirm on the TV to save the key.

| Dashboard | TV home screen layouts |
|:---:|:---:|
| ![Memory, storage, and the Optimize button](docs/screenshots/dashboard-en.png) | ![Eight home screen layouts with thumbnails and a Preview button](docs/screenshots/home-en.png) |

## Install

1. Download **`glide-tv-vX.Y.Z-release.apk`** from the [latest release](https://github.com/Kw3nty/glide-tv/releases/latest). `SHA256SUMS.txt` is included for manual verification.
2. Open the APK with a file manager on your TV and allow installation when prompted. From a computer, you can use `adb install -r glide-tv-v0.5.1-release.apk`.
3. Open **Home screen → Glide Home → Preview**. You can customize the layout while keeping your TV's existing Home button behavior. Preview works without Turbo.

**Updates:** in the official build, go to **Settings → Check for updates → Download and install**. Glide TV compares the APK's signing certificate with the installed app and checks SHA-256 when GitHub provides it. Confirm the update in the Android installer. Your selected layout stays in place. The debug build (`app.glidetv.debug`) installs alongside the official app (`app.glidetv`) and stores its own settings.

**Compatibility:** Android 5.0+ (API 21), Android TV, Google TV, Android-based boxes, and Fire TV with Fire OS 5–8. Features depend on your firmware. Tizen, webOS, Roku, VIDAA, and Vega OS Fire TV devices cannot run this APK.

## Glide Home

Glide Home is selected on new installations. In **Home screen**, the white outline follows focus and a checkmark marks the selected layout. Press **OK** to select another layout, then **OK** again to preview it. Switching layouts resets columns, app labels, and the background color to the layout's defaults. Reopening the current preview preserves your settings.

| Remote control | Action |
|---|---|
| **← / →** | Browse the dock. The four-square button opens the app library. |
| **Hold OK** or press **Menu** | Pin, move, or hide an app, or open its information page. Android asks before removing a user-installed app. |
| **↑** | Reach the Recently watched cards, then weather, network, RAM, and settings. |
| **Sliders** | Adjust the clock, widgets, focus color, dimming, glass opacity, icon size, and 4–7 dock slots. |
| **Back** | Close a panel or leave the preview. |

| All apps | Customization |
|:---:|:---:|
| ![The app library with icon labels](docs/screenshots/glide-apps-en.jpg) | ![Glide Home customization panel](docs/screenshots/glide-settings-en.jpg) |

### Recently watched

The default cards are **SmartTube → AnimeOn TV → TorrServe**. Hold **OK** on a card to switch its source, or use **Sliders → Widgets → Recently watched** to hide the row.

On Android TV 8+, grant access to TV listings. Glide TV reads playback progress from Watch Next and app channels. SmartTube can show its history. AnimeOn TV (`cc.animeon.tv`) can pass the episode, dub, and playback position through a viewing entry or its `continue2` channel. A TorrServe entry with only a list position is labeled **From list**. Your TV and the installed apps determine which records are available. Glide TV does not save watch history to disk.

### Wallpaper and weather

- A mountain photo, six solid and gradient backgrounds, and a Northern Lights video work offline. Glide Home loads Wallhaven landscapes one at a time, every 15 minutes by default. Use **Live wallpaper → Next photo** to change the image manually.
- Pick a city from the top toolbar. The widget shows its name alongside the temperature and current conditions. City search sends the name to Open-Meteo's geocoding service, which uses GeoNames data. Forecasts use the selected city's coordinates. No device location permission is needed. Weather refreshes every 30 minutes. An ≈ marks cached data up to six hours old when the connection drops.

## Screen savers

Open **Screen savers** and pause on a tab: **Firelight**, **New Year**, **Space**, **Night sky**, **Sea**, or **Mountains**. Glide TV searches [Wallhaven](https://wallhaven.cc/help/api) for photos and [Wikimedia Commons](https://commons.wikimedia.org/) for videos by default. Both work without a key. Results and their order can change. GIFs have a separate Wikimedia Commons filter.

| Firelight search | Space search |
|:---:|:---:|
| ![Firelight results with photo and video badges](docs/screenshots/themes-fire-en.jpg) | ![Nebulae and other space results](docs/screenshots/themes-space-en.jpg) |
| **Format filters** | **Preview** |
| ![Filters for photos, videos, GIFs, and the starter collection](docs/screenshots/themes-filter-en.jpg) | ![Preview with full screen, wallpaper, and screen saver actions](docs/screenshots/themes-preview-en.jpg) |

1. Use **Collection** to browse photos and videos together or choose photos, videos, GIFs, or the starter collection. **More** loads the next page; **Previous** takes you back. Each page shows up to six cards. Search uses the selected theme.
2. Press **OK** to download and preview a file. Choose **Full screen**, **Set screen saver**, or **Set wallpaper**. Wallpaper and screen saver are separate settings. To reopen a saved search result, look for a checkmark in the theme's **Collection** menu. Hold **OK** on a card to see the creator, source, and license.
3. Use **Settings** at the bottom to adjust the Glide Home idle timer and clock. The first remote button press dismisses the screen saver. For use elsewhere, select **Glide Home** in the TV's system screen saver settings if supported. The TV controls that timer.

### Connect Pixabay

<img src="docs/screenshots/video-source-en.png" width="500" alt="Video source: Wikimedia Commons without a key or Pixabay with a personal API key">

1. From a theme tab press **Up → Video · Wikimedia → Pixabay**. Connect your phone to the same home network as the TV and scan the QR code. Keep the dialog open on the TV.
2. On your phone, follow the link to the [Pixabay API page](https://pixabay.com/api/docs/#api_search_videos), sign in and copy your personal key. Return to the form, paste the key and tap **Send to TV**.
3. Confirm on the TV. Glide TV checks the key by searching the current theme and opens the videos. You can also choose **Enter with remote**. Replace or remove the key under **Video · Pixabay**. Removing it switches search back to Wikimedia and keeps your chosen wallpaper and screen saver.

The QR code works once for up to five minutes. The TV serves the form over local HTTP. The browser encrypts the key before sending it. Use a trusted home network, or use the remote on shared networks. The TV protects the key with Android Keystore and excludes it from backups. Glide TV sends it to Pixabay over HTTPS for searches and caches the public search results for 24 hours without the key.

**Your own files:** open **Sliders → Screen saver** in Glide Home and pick a video (MP4/H.264 recommended) or a GIF up to 12 MiB. If your TV has no file picker, Glide TV asks for access to that media type and lists up to 100 recent files. Videos play muted. To use the same clip behind the dock, turn on **Live wallpaper → Use saver as wallpaper**. The landscape slideshow advances every 30 seconds.

<details>
<summary>Internet, cache, and search limits</summary>

The APK includes thumbnails for [36 starter cards](app/src/main/assets/scenes/index.json) from Wikimedia. If search is unavailable, open **Collection → Starter collection**. Full-size media needs internet for the first download. Titles may appear in other languages, and some themes may have few usable GIFs or videos.

Wallhaven uses SFW, General, 16:9 JPEG/PNG images from Full HD up to 6 MiB, resized to at most 1920 pixels wide. Video search uses Wikimedia WebM or Pixabay MP4 with SafeSearch, up to 1080p and 24 MiB. WebM/VP9 playback depends on the TV. The shared media cache holds up to six files and 72 MiB. The thumbnail cache holds up to 48 files and 5 MiB. Android can clear its caches. If a saved screen saver cannot be loaded, Glide TV falls back to landscapes.

</details>

## Set or restore the home screen

**Home screen → Make it the home screen** uses Android's launcher picker or Turbo. The stock launcher often has priority on Android TV and Google TV. Turning it off requires a separate confirmation. If Home still fails to open Glide TV after the switch, the app tries to restore the previous launcher.

> [!IMPORTANT]
> Before uninstalling Glide TV, clearing its data, or resetting the TV, use **Home screen → Put it back** and check the Home button. If Turbo was used to turn off the stock launcher, Turbo is also needed to restore it. If you are moving from the debug build, restore Home from that build first.

Some Google TV devices also require temporarily disabling the first-run setup wizard. If it saved your Wi-Fi settings, Glide TV asks you to reconnect to the network first. Casting from a phone can stop working on some devices. Tests cover the switch order; it has yet to be verified on a physical Google TV with this wizard.

<details>
<summary>Seven classic layouts — screenshots</summary>

| Dock | OLED black |
|:---:|:---:|
| ![Grid with a favorites shelf](docs/screenshots/home-dock-en.png) | ![Pure black grid](docs/screenshots/home-oled-en.png) |
| **Glass** | **Cinema** |
| ![Translucent favorites shelf](docs/screenshots/home-glass-en.png) | ![Large app name and a single shelf of apps](docs/screenshots/home-cinema-en.png) |
| **Zen** | **Tiles** |
| ![Clock and large text list](docs/screenshots/home-zen-en.png) | ![Colored app tiles](docs/screenshots/home-tiles-en.png) |
| **Rows** | |
| ![Separate rows for favorites, apps, and settings](docs/screenshots/home-rows-en.png) | |

Cinema also has a **Continue watching** row on Android TV 8+ using Watch Next. The row is hidden when apps provide no records.

</details>

## Cleanup and applications

| Cleanup | Applications |
|:---:|:---:|
| ![App cache sizes and junk search](docs/screenshots/clean-en.png) | ![Recommendations for disabling bundled apps](docs/screenshots/debloat-en.png) |

- **Optimize** measures the change in free storage and RAM. The separate **RAM** button in Glide Home leaves the app cache alone.
- **Cleanup** lists the largest app caches and finds leftover APKs, logs, temporary files, thumbnail caches, and empty folders. Review the list before confirming deletion.
- **Applications** offers recommendations from [CleanYourTV](https://github.com/Gathin23/cleanyourtv). A checkmark indicates a package selected for disabling or already disabled by Glide TV. Review your selection before applying changes. **Restore all** re-enables packages recorded in the journal. Glide TV has built-in safeguards for core components, launchers, keyboards, and remote-control services.

### CleanYourTV database updates

**Settings → CleanYourTV database** shows the current revision and profile and package counts. Updates work without Turbo. Glide TV requests a small version file from GitHub, downloads newer data over HTTPS, and verifies the size, SHA-256 digest, and contents. Your TV model and list of installed apps stay on the device. If an update fails, Glide TV uses the last verified database or the copy in the APK. Reopen **Applications** to see new recommendations. Updates preserve your selections on the current screen and the journal of disabled apps.

## Turbo

Glide TV's built-in ADB client connects to your TV. Setup needs no computer or Shizuku. Open **Turbo** and follow the on-screen steps. Use a trusted network and approve your own connection request.

| Device | Setup |
|---|---|
| Fire TV with Fire OS 5–8 | Developer options → ADB debugging → approve the request. |
| Android TV 13 and earlier | Enable USB debugging and network debugging if listed separately, then approve the request. |
| Android TV 14+ / Google TV Streamer | Enable wireless debugging and pairing by code. Scan the QR code with a phone on the same network and enter the six digits shown on the TV. |

| Turbo setup | Settings |
|:---:|:---:|
| ![Turbo setup wizard](docs/screenshots/turbo-en.png) | ![Language and animation settings](docs/screenshots/settings-en.png) |

Monitoring, accessible file scanning, previews, and the gallery are available without additional privileges. Freeing RAM on Android 14+, trimming app caches on Android 6+, disabling packages, and setting system animation speeds need Turbo or root. Firmware limits still apply: Fire OS 5, for example, does not allow disabling packages over ADB. AOT compilation for faster app launches requires Android 7 or later.

Once connected, Glide TV can grant itself access to system settings, TV listings, usage stats, files, and overlays. It attempts to restore wireless debugging and reconnect after a reboot. Commands are limited to those defined in [ShellCmd.kt](app/src/main/java/app/glidetv/engine/ShellCmd.kt).

## Build

Use JDK 17 and Android SDK 35. On Windows, use `gradlew.bat` in place of `./gradlew`.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`lintDebug` checks `NewApi`. The UI uses Android Views. See the [design and remote navigation guide](docs/DESIGN.md) (in Russian).

<details>
<summary>Releases, signing, and the app recommendation database</summary>

[GitHub Actions](.github/workflows/build.yml) builds a debug APK for pushes to `main` and pull requests. A `vX.Y.Z` tag publishes a signed APK and `SHA256SUMS.txt`. Before tagging, bump `versionCode` and `versionName` in [app/build.gradle.kts](app/build.gradle.kts). In-app updates need a public repository and the same signing key across releases. To point a fork at its own releases, set `-Pglide.updateRepo=owner/repo`.

Actions secrets: `GLIDE_KEYSTORE_BASE64`, `GLIDE_KEYSTORE_PASSWORD`, `GLIDE_KEY_ALIAS`, `GLIDE_KEY_PASSWORD`. Keep a backup of the signing key outside the repository. Local `assembleRelease` builds fall back to debug signing if no release key is configured. On Windows, `push_to_github.bat`, `setup_release_keys.bat` (initial setup), and `make_release.bat` cover the release workflow.

To refresh the bundled copy, run `python3 tools/gen_debloat_db.py /path/to/cleanyourtv` with a local CleanYourTV Git checkout. This produces `debloat_db.json` and `debloat_manifest.json`. A separate [GitHub Actions workflow](.github/workflows/cleanyourtv.yml) checks upstream daily and publishes changed data to the [cleanyourtv branch](https://github.com/Kw3nty/glide-tv/tree/cleanyourtv). To initialize your own repository, choose **Actions → CleanYourTV database → Run workflow**.

</details>

## Credits

[Third-party components, media, and licenses](THIRD_PARTY_NOTICES.md) · [Starter catalog](app/src/main/assets/scenes/index.json) · [Classic layout inspiration](https://github.com/Gathin23/cleanyourtv/blob/main/SHOWCASE.md)
