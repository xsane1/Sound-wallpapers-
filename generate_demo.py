from pathlib import Path
import math, subprocess
root=Path(__file__).resolve().parent
assets=root/'assets';assets.mkdir(exist_ok=True)
w,h=360,640
fps=30; frames=180
p=subprocess.Popen(['ffmpeg','-y','-loglevel','error','-f','rawvideo','-pix_fmt','rgb24','-s',f'{w}x{h}','-r',str(fps),'-i','-','-an','-c:v','libx264','-pix_fmt','yuv420p','-movflags','+faststart',str(assets/'spectrum.mp4')],stdin=subprocess.PIPE)
for f in range(frames):
    t=2*math.pi*f/frames
    img=bytearray(bytes((8,14,21))*(w*h))
    for b in range(24):
        val=.4+.23*math.sin(3*t+b*.39)+.15*math.cos(7*t-b*.71)
        count=round(24*val)
        for j in range(max(0,count)):
            c=(58,207,171) if j<12 else ((228,189,80) if j<19 else (235,90,84))
            x=14+b*14;y=440-j*10
            for yy in range(y,y+7):
                start=(yy*w+x)*3;img[start:start+30]=bytes(c)*10
    p.stdin.write(img)
p.stdin.close()
if p.wait(): raise SystemExit('Video encoding failed')
subprocess.run(['ffmpeg','-y','-loglevel','error','-i',str(assets/'spectrum.mp4'),'-frames:v','1',str(assets/'spectrum.png')],check=True)
