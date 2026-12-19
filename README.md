# MetCode

## English / [فارسی](README.fa.md)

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

### In-app updates

MetCode checks this repository's latest public GitHub Release for an available APK. When a newer version is found, the application downloads the APK, validates it, and opens the Android package installer for the user to approve.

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
