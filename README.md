# Laucher Classic 1.0

Launcher para BlackBerry Classic Q20.

[Descargar APK](https://github.com/noemicasilla2002-max/laucher-classic-1.0/releases/latest/download/laucher-classic-1.0.apk)

This is a Java launcher project targeting Android Runtime API 18 (minimum API 15).
Its interface is built with platform `View` classes and a small XML root layout;
it does not use Jetpack, AndroidX, or APIs introduced after Android 4.3.

The APK is built with API 18 framework resources, Java-compatible source, D8
(`--min-api 15`), and a v1 signature for Android 4.3 installations. The launcher
discovers Android apps that publish a launcher activity. BlackBerry 10 `.bar`
apps are not discoverable through Android's PackageManager, so the app provides
manual shortcuts for invocation URIs that the BB10 runtime can resolve.

The modern icon pack is mapped by `IconPackModern.java`. Its 192×192 PNGs live
in `app/src/main/res/drawable-nodpi/` with `ic_*_2025` resource names; Android
resource directories cannot contain nested subfolders. Unmapped apps retain
their PackageManager icon, padded inside the white squircle.

To build in an Android SDK environment with API 18 and Android Gradle Plugin
2.3.3 installed, run:

```sh
gradle assembleDebug
```

The PNGs in `mockups/` are illustrative 720×720 previews, not screenshots from
a BlackBerry device. The home and drawer preview use sample labels to show the
icon artwork; the actual launcher lists only applications installed on-device.
