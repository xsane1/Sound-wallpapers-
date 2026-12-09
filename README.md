# Sound Wallpapers

Android wallpaper app built with Flutter and a native Kotlin live wallpaper service. Initial prototype; not yet production tested.

Run `python3 bootstrap.py`, `flutter pub get`, and `flutter build apk --debug` after installing Flutter, Java 17 and FFmpeg. GitHub Actions also builds a debug APK. The included demo is a procedural spectrum animation; no third-party wallpaper assets are used. Configure the HTTPS catalog with `--dart-define=CATALOG_URL=https://your-domain.example/catalog.json`. Production server, ads, final wallpapers and signing are not configured.
