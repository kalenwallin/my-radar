![MyRadar cover art](.github/readme/cover.png)

# MyRadar

A simple weather radar app for Android, with a matching web version at
<https://radar.kalenwallin.com>.

MyRadar is a personal fork of [wX](https://gitlab.com/joshua.tee/wx) by Joshua Tee. It opens
straight to a full-screen radar for where you are; the rest of wX (forecasts, SPC and WPC
products, models, settings) is still there in the menu.

![MyRadar screenshots](.github/readme/screenshots.png)

## What's different from wX

- **Simple radar start screen**: NEXRAD reflectivity for your location, with a mosaic of
  nearby radars drawn as each one loads
- **Radar picker**: a searchable bottom sheet for choosing which nearby radars are visible
- **Loop and nowcast**: a timeline of the past hour plus a short forecast of where echoes are
  heading
- **Warnings**: county and zone alert shading, with tap-to-read alert details
- **Filters**: toggles for light precipitation and for bird and ground clutter
- **Satellite**: an optional satellite imagery layer
- A redesigned alert details screen, a landscape control panel and a new launcher icon

## Web app

[`web/`](web/README.md) is the radar start screen rebuilt as a web page with TanStack Start on
Cloudflare Workers. Workers Builds deploys it from `master`, and build results are posted to
Discord ([details](web/deployment-notifications/README.md)).

## Build

Requires JDK 17+ and the Android SDK (compile SDK 37, min SDK 29).

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## License

GPL-3.0, like wX. See [COPYING](COPYING) and [COPYING.wX](COPYING.wX); licenses for bundled
third-party code are in [`doc/`](doc).

![Is it raining? Give it 32 minutes.](.github/readme/footer.png)
