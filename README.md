# 四日天气 · WeatherWidget

Android 桌面 4×1 小组件，按预报城市的日期排出今天和接下来三天。支持手动选城、自动刷新、高低温显示与背景透明度调整。使用 Open-Meteo 时还可查看降水概率。缺少预报时保留提示，避免把后一天当成今天。

## 开始使用

1. 使用 JDK 17 或 21 和 Android SDK 34，在仓库根目录执行下方命令。首次构建需要联网下载依赖。
2. 安装 `weather/build/outputs/apk/debug/weather-debug.apk`，打开「四日天气」并选择城市。
3. 长按桌面进入小组件列表，添加「四日天气 4×1」。默认优先尝试兼容设备上的小米天气，可设置备用城市。

~~~sh
./gradlew :weather:testDebugUnitTest :weather:assembleDebug
~~~

Windows 使用 `.\gradlew.bat`。最低支持 Android 10。系统省电限制可能推迟后台刷新，小米天气接口的可用性取决于系统版本。

设备测试会重建测试应用的天气缓存和偏好。仅在独立模拟器上运行设备测试。上面的本地单元测试命令不会连接手机。

## 位置与数据

手动选城无需定位。开启随行切换时，系统会请求大致位置，后台切换需额外授权。城市搜索词和用于预报的城市坐标或站号会传给对应的天气服务。项目没有预置个人城市，也没有自己的收集服务器。

天气来自[中国气象局](https://weather.cma.cn/)、[Open-Meteo](https://open-meteo.com/)或设备上的小米天气。站点坐标来自 Meteostat 及其数据提供方，已筛选并关联站名。使用 Open-Meteo 免费接口前请查看其[用量与非商业使用条件](https://open-meteo.com/en/terms)。

## 许可

原创部分可选择 [MIT](LICENSE-MIT) 或 [Apache-2.0](LICENSE-APACHE)。上游代码、资源和数据按各自的[第三方说明](THIRD_PARTY.md)使用。
