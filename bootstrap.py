from pathlib import Path
import subprocess, tempfile, shutil, xml.etree.ElementTree as ET
root = Path(__file__).resolve().parent
with tempfile.TemporaryDirectory() as tmp:
    dest = Path(tmp)/'sound_wallpapers'
    subprocess.run(['flutter','create','--no-pub','--platforms=android','--org','com.soundwallpapers','--project-name','app','--android-language','kotlin',str(dest)],check=True)
    shutil.copytree(dest/'android',root/'android',dirs_exist_ok=True,ignore=shutil.ignore_patterns('MainActivity.kt'))
    shutil.copy2(dest/'.metadata',root/'.metadata')
manifest=root/'android/app/src/main/AndroidManifest.xml'
ET.register_namespace('android','http://schemas.android.com/apk/res/android')
ns='{http://schemas.android.com/apk/res/android}'
tree=ET.parse(manifest); m=tree.getroot(); app=m.find('application')
for permission in ['android.permission.INTERNET','android.permission.SET_WALLPAPER']:
    ET.SubElement(m,'uses-permission',{ns+'name':permission})
app.set(ns+'label','Sound Wallpapers')
service=ET.SubElement(app,'service',{ns+'name':'.VideoWallpaperService',ns+'exported':'true',ns+'permission':'android.permission.BIND_WALLPAPER',ns+'label':'Sound Wallpapers'})
f=ET.SubElement(service,'intent-filter'); ET.SubElement(f,'action',{ns+'name':'android.service.wallpaper.WallpaperService'})
ET.SubElement(service,'meta-data',{ns+'name':'android.service.wallpaper',ns+'resource':'@xml/video_wallpaper'})
tree.write(manifest,encoding='utf-8',xml_declaration=True)
subprocess.run(['python3',str(root/'generate_demo.py')],check=True)
