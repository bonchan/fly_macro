# DJI UI kit 5.17

A copy of DJI's UI kit: widgets, map and settings pages. MIT license, see `LICENSE.txt`.

Source: `SampleCode-V5/android-sdk-v5-uxsdk` in https://github.com/dji-sdk/Mobile-SDK-Android-V5 at tag V5.17.0.
Everything is as DJI wrote it, except the changes below. Keep them few, so the kit stays easy to update.

## Our changes
Each one has a `FlyMacro change` or `FlyMacro addition` comment in the code.

| File | Change | Why |
|---|---|---|
| `core/base/DJISDKModel` | Passes every call to a `DroneSource` | Demo mode can answer instead of a drone |
| `core/base/DroneSource`, `RealDroneSource` | New. The second one holds DJI's original calls | Same |
| `core/widget/gpssignal/GPSSignalWidgetModel` | Two values go through `DJISDKModel` | It went around it, so demo mode could not answer |
| `core/ui/hsi/HSIWidgetModel` | The camera's direction goes through `DJISDKModel` | Same |
| `visualcamera/zoom/FocalZoomWidgetViewModel` | Zoom goes through `DJISDKModel` | Same |
| `core/widget/systemstatus/SystemStatusWidgetModel` | Ignores the real status in demo mode | It would always say "disconnected" |
| `core/widget/battery/BatteryInfoWidgetModel` | `reset()` no longer says "disconnected" | The battery page of the menu froze the app |
| `core/ui/setting/ui/SettingMenuFragment` | The cross closes the drawer | It did nothing |
| `map/MapWidget` | The drone's icon also turns when the map does, and as soon as it is there | It pointed the wrong way until the drone turned |
| `mapkit/maplibre/map/MaplibreStyle` | OpenFreeMap instead of Mapbox styles | Mapbox needs an account and a token |
| `mapkit/maplibre/provider/MaplibreProvider` | Starts the map without a token | Same |
| `build.gradle` | Written for this project. Google play-services 17.0.0 instead of 16.0.x | 16.0.x needs Android's old support libraries |

To see the exact changes, compare `src` with DJI's folder.
