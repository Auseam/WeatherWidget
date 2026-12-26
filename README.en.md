# WeatherWidget

[简体中文](README.md) · Android 10+ · App interface in Simplified Chinese

A four-day forecast in a single row. See daily highs and lows or switch to the chance of rain. Choosing a city manually needs no location permission.

**[Download v1.3.0 APK](https://github.com/Auseam/WeatherWidget/releases/download/v1.3.0/WeatherWidget-v1.3.0.apk)** · [Release notes](https://github.com/Auseam/WeatherWidget/releases/tag/v1.3.0) · [Checksums](https://github.com/Auseam/WeatherWidget/releases/download/v1.3.0/SHA256SUMS.txt)

<p>
  <img src="docs/screenshots/forecast.png" alt="Daily highs and lows" width="288">
  <img src="docs/screenshots/home.png" alt="Rain chances on the home screen with fictional events and weather" width="288">
</p>

Daily highs and lows · Rain chances on the home screen with fictional events and weather

## Install

Download `WeatherWidget-v1.3.0.apk` to your phone and open the file. If prompted, allow this download source to install apps. You can switch that permission off afterwards.

Open 四日天气, choose Open-Meteo and select a city. Once the forecast appears, long-press the home screen and add 四日天气 4×1 from the widget picker.

Location following is optional. Forecast requests send the selected coordinates or station ID to the weather provider. Power saving can delay background updates.

<details>
<summary>Verify the download and signing certificate</summary>

This app has its own release key. Android cannot update a build signed with another key in place. Preserve your existing data before considering a reinstall.

- APK SHA-256  `e07cb07a26fdc37ca51df86a230b30129e5b8d04a6ffd77950fdd5cf1362cc3f`
- Signing certificate SHA-256  `c73af9864de44979bcf023e85e4023e352348d16b864789ba4c05fa4f2fdf0e4`

~~~powershell
Get-FileHash -Algorithm SHA256 .\WeatherWidget-v1.3.0.apk
~~~

</details>

## Choose a forecast source

- **Open-Meteo** provides daily lows, highs and precipitation probabilities. Search for a city and check the result before saving. An unavailable day stays empty so later dates do not shift.
- **China Meteorological Administration** provides forecasts for supported stations. The available fields depend on the station.
- **Xiaomi Weather** is an optional local integration. Availability depends on device firmware. If the widget stays empty, choose a fallback city or switch providers.

Use the in-app controls to adjust the background opacity. If updates are delayed, check the last update time and the device's background restrictions before changing location permissions.

## Location and sources

Approximate location and background location are optional for following your location. Search terms, coordinates or station identifiers may go to the selected service. No personal city is configured in the APK.

Forecasts come from [Open-Meteo](https://open-meteo.com/), the [China Meteorological Administration](https://weather.cma.cn/) or Xiaomi Weather on the device. Station metadata uses Meteostat and its providers. Read the provider's [terms](https://open-meteo.com/en/terms) before use.

## Build from source

Use JDK 17 or 21 and Android SDK 34. The first build downloads dependencies.

~~~sh
./gradlew :weather:testReleaseUnitTest :weather:lintRelease :weather:assembleRelease
~~~

Device tests change weather test records and preferences. Use an isolated emulator.

Use `.\gradlew.bat` on Windows. A local release build is unsigned.

## License

Original project work is available under [MIT](LICENSE-MIT) or [Apache-2.0](LICENSE-APACHE), at your option. See [third-party notices](THIRD_PARTY.md) for other components.
