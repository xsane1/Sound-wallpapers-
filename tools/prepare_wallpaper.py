"""Prepare an original or appropriately licensed video for the wallpaper catalog.
Requires FFmpeg. Input must already be a seamless loop; this script transcodes,
it does not synthesize movement or automatically make the endpoints seamless.
"""
import argparse
import subprocess
from pathlib import Path

def run(*args):
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *map(str, args)], check=True)

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("input", type=Path)
    p.add_argument("output", type=Path)
    p.add_argument("--seconds", type=float, default=8)
    a = p.parse_args()
    if not a.input.is_file():
        p.error("Input video not found")
    if not 1 <= a.seconds <= 60:
        p.error("Duration must be 1–60 seconds")
    a.output.mkdir(parents=True, exist_ok=True)
    video = a.output / "live.mp4"
    if a.input.resolve() == video.resolve():
        p.error("Input and output video must be different")
    run("-i", a.input, "-t", a.seconds, "-map", "0:v:0", "-an",
        "-vf", "scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,setsar=1,fps=30",
        "-c:v", "libx264", "-preset", "medium", "-crf", "22",
        "-maxrate", "4500k", "-bufsize", "9000k", "-pix_fmt", "yuv420p",
        "-movflags", "+faststart", video)
    run("-i", video, "-frames:v", "1", "-c:v", "libwebp", "-quality", "85", a.output / "preview.webp")
    run("-i", video, "-frames:v", "1", "-vf", "scale=360:640", "-c:v", "libwebp", "-quality", "80", a.output / "thumbnail.webp")
    print("Prepared", video, f"({video.stat().st_size/1024/1024:.2f} MiB)")

if __name__ == "__main__":
    main()
