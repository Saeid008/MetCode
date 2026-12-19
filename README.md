# MetCode

[Persian version](README.fa.md)

## English

**SYNOP & METAR Encoder**

[![Latest Release](https://img.shields.io/github/v/release/Saeid008/MetCode?display_name=tag)](https://github.com/Saeid008/MetCode/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Saeid008/MetCode/total)](https://github.com/Saeid008/MetCode/releases)

MetCode is an Android application designed to help meteorological observers prepare SYNOP (FM-12) and METAR (FM-15) reports. It brings report encoding, station information, and supporting meteorological calculations together in one interface. The application is available in English and Persian.

### Download

**[Download the latest MetCode APK](https://github.com/Saeid008/MetCode/releases/latest/download/MetCode.apk)**

See [all releases](https://github.com/Saeid008/MetCode/releases) for version history and release notes.

MetCode is distributed as an APK through GitHub. Depending on your Android version and device settings, you may need to allow installation for the browser or file manager used to open the downloaded APK. Keep Google Play Protect enabled and follow any security prompts shown during installation.

### Features

- **SYNOP encoding (FM-12):** Build supported report groups from observer-entered values and code selections, including temperature, pressure, wind, clouds, visibility, present and past weather, precipitation, snow, soil conditions, sunshine, and wind extremes.
- **METAR encoding (FM-15):** Prepare report elements for wind, visibility, clouds, weather, temperature, dew point, and QNH. Wind speeds entered in metres per second are converted to knots for METAR output.
- **Meteorological calculations:** Barometer corrections; QFE, QFF, and QNH; 850 hPa pressure-level height; dew point; relative humidity; wet-bulb temperature; and pressure tendency.
- **Station database:** 419 station records with station names, WMO and ICAO identifiers, elevations, and coordinates.
- **Observation history:** Store station-specific temperature and QFE observations by UTC hour to help complete subsequent reports.
- **Bilingual interface:** English and Persian, with right-to-left layout support for Persian.
- **Configurable appearance:** Adjustable text sizes and optional custom fonts loaded from local asset files.

> MetCode is an observer's aid. Always check generated reports against the applicable WMO publications and national procedures before operational transmission.

### Build from source

#### Requirements

- Android Studio
- JDK 17 or newer
- Android SDK Platform 34
- Internet access to download Gradle and Android dependencies

#### Build a debug APK

Clone the repository:

```bash
git clone https://github.com/Saeid008/MetCode.git
cd MetCode
```

On Windows:

```powershell
.\gradlew.bat assembleDebug
```

On macOS or Linux:

```bash
bash gradlew assembleDebug
```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Release builds require the maintainer's local signing configuration. The signing keystore and its passwords are intentionally not stored in this repository.

**Never commit signing keys, passwords, or local signing properties.**

### In-app updates

MetCode checks this repository's latest public GitHub Release for an available APK. When a newer version is found, the application downloads the APK, validates it, and opens the Android package installer for the user to approve.

The updater supports these APK asset names:

- **MetCode.apk:** Preferred filename for current and future releases.
- **app-release.apk:** Supported as a fallback for compatibility with older releases.

When both files are attached to a release, the updater prefers `MetCode.apk`.

The repository used by the updater is configured in:

```text
app/src/main/assets/app_config.txt
```

Current setting:

```properties
update_repo = Saeid008/MetCode
```

#### Publishing an update

To publish a version that can be detected by the in-app updater:

1. Create a new GitHub Release that is neither a draft nor a prerelease, and assign it a new tag such as `v0.1.1`.
2. Attach the signed APK using the filename `MetCode.apk`.
3. Increase Android's `versionCode` for every update. The updater does not treat an equal or lower `versionCode` as a newer version.
4. Keep the application ID (`com.metcode`) unchanged.
5. Sign every release with the same signing key used for previously installed versions.

The public GitHub Releases API does not require a GitHub access token.

### Project structure

```text
MetCode/
├── app/
│   └── src/
│       └── main/
│           ├── java/com/metcode/  Kotlin application code
│           ├── assets/            Language, station, update, and style files
│           └── res/               Android layouts and resources
├── gradle/                        Gradle Wrapper files
└── README.md                      Project documentation
```

### Feedback

Report bugs, suggest improvements, or request features through [GitHub Issues](https://github.com/Saeid008/MetCode/issues).

### License

Copyright © 2026. All rights reserved.

This repository is public for source-code inspection, but the project is **not** released under an open-source license. No permission is granted to use, modify, or redistribute the source code or bundled assets without prior written permission from the copyright holder.
