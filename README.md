# 四日天气 · WeatherWidget

[English](README.en.md) · Android 10+ · 简体中文界面

一排四天的天气预报。可切换高低温与降水概率，手选城市不需要定位。

**[下载 v1.3.0 APK](https://github.com/Auseam/WeatherWidget/releases/download/v1.3.0/WeatherWidget-v1.3.0.apk)** · [版本说明](https://github.com/Auseam/WeatherWidget/releases/tag/v1.3.0) · [校验文件](https://github.com/Auseam/WeatherWidget/releases/download/v1.3.0/SHA256SUMS.txt)

<p>
  <img src="docs/screenshots/forecast.png" alt="预览四天高低温" width="288">
  <img src="docs/screenshots/home.png" alt="桌面降水概率，日程和预报均为模拟数据" width="288">
</p>

预览四天高低温 · 桌面降水概率，日程和预报均为模拟数据

## 安装与首次使用

用手机打开上方 APK 链接，下载后点开文件安装。如果 Android 提示，请仅为本次使用的下载应用授权，安装完成后可关闭该权限。确认文件名是 `WeatherWidget-v1.3.0.apk`。

打开「四日天气」，选择 Open-Meteo 并手动选城。确认出现预报后，长按桌面空白处添加「四日天气 4×1」。

<details>
<summary>核验下载文件和签名证书</summary>

本项目使用独立发布签名。若同包名的本地构建签名不同，请先保留原有数据，避免直接卸载。

- APK SHA-256  `e07cb07a26fdc37ca51df86a230b30129e5b8d04a6ffd77950fdd5cf1362cc3f`
- 签名证书 SHA-256  `c73af9864de44979bcf023e85e4023e352348d16b864789ba4c05fa4f2fdf0e4`

~~~powershell
Get-FileHash -Algorithm SHA256 .\WeatherWidget-v1.3.0.apk
~~~

</details>

## 选择预报来源

默认优先尝试兼容设备上的小米天气，也可选择备用城市。在不支持小米天气的设备上可手动切换到 Open-Meteo 或中国气象局预报。可以调整背景透明度，省电设置可能导致刷新延迟。

## 从源码构建

准备 JDK 17 或 21 和 Android SDK 34，首次构建需要联网下载依赖。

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
