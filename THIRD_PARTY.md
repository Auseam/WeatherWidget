# Third-party notices

## Weather widget

[Weather Widget v3.14 by jhalaga](https://github.com/jhalaga/weather-widget/tree/2b2d4d6e74c95ff45c5519caf736bd8a67a0b709) declares MIT in its [README](https://github.com/jhalaga/weather-widget/blob/2b2d4d6e74c95ff45c5519caf736bd8a67a0b709/README.md). That revision has no standalone license file. The adapted RemoteViews forecast columns, Open-Meteo request and parsing, WMO mapping, network-constrained scheduling and weather symbols retain the [MIT terms](licenses/weather-widget-MIT.txt). Colors and presentation have been modified for this four-day widget.

## Weather data

[Open-Meteo](https://open-meteo.com/) supplies forecasts. [Geocoding](https://open-meteo.com/en/docs/geocoding-api) includes GeoNames data. Observe [API and attribution terms](https://open-meteo.com/en/terms), including the non-commercial limit on free API access. [CMA](https://weather.cma.cn/) supplies domestic forecasts and station names. Xiaomi Weather is a separate installed application, used only when the system allows access.

Station coordinates: Meteostat and its data providers (https://dev.meteostat.net/providers.html). Dataset: https://bulk.meteostat.net/v2/stations/lite.json.gz . CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Filtered by WMO ID and joined to domestic station names and provinces from the China Meteorological Administration (https://weather.cma.cn/api/dict/province), 2026-12-02. Forecasts: China Meteorological Administration.

AndroidX WorkManager, Kotlin, Robolectric and JUnit are resolved by Gradle under their own licenses.

## Gradle Wrapper

The startup scripts `gradlew` and `gradlew.bat` and the binary `gradle/wrapper/gradle-wrapper.jar` come from the [Gradle 8.7.0 source tree](https://github.com/gradle/gradle/tree/v8.7.0). Their original notices apply under [Apache License 2.0](LICENSE-APACHE). The project configures the wrapper to verify the Gradle 8.7 binary distribution.

[Published Gradle release checksums](https://gradle.org/release-checksums/)

| File | SHA-256 |
| --- | --- |
| gradle-wrapper.jar | `cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8` |
| gradle-8.7-bin.zip | `544c35d6bd849ae8a5ed0bcea39ba677dc40f49df7d1835561582da2009b961d` |
