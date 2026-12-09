# Wallpaper preparation (desktop only)

Use original footage or assets whose license explicitly permits commercial wallpaper distribution and any editing performed. Retain source and license records. Blender can create animations; FFmpeg packages completed loops without adding any dependencies to the Android APK.

Install FFmpeg, then run:

```sh
python3 tools/prepare_wallpaper.py original-loop.mp4 output/speaker-01 --seconds 8
```

Outputs: 1080×1920 H.264 MP4 at 30 fps with no audio, a full-size WebP preview, and a 360×640 WebP thumbnail. The input must already loop seamlessly; this tool does not generate animation. Review the video before publishing. Host on HTTPS and use versioned asset URLs. The current catalog accepts image and optional video URLs; use the preview image for now. Separate thumbnail catalog field support is not yet implemented.

Desktop animation and depth tools remain separate from the mobile application. Do not bundle unverified models or restricted assets.
