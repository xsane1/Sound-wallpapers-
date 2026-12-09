import 'dart:convert';
import 'dart:io';
import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter_cache_manager/flutter_cache_manager.dart';
import 'package:crypto/crypto.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:video_player/video_player.dart';

const native = MethodChannel('wallpapers/native');
const catalogUrl = String.fromEnvironment('CATALOG_URL');
void main() => runApp(const WallpaperApp());

class Wall {
  final String id, title, category, image;
  final String? video, thumbnail;
  String get galleryImage => thumbnail ?? image;
  const Wall(this.id,this.title,this.category,this.image,[this.video,this.thumbnail]);
  factory Wall.json(Map<String,dynamic> j) => Wall(j['id'] as String,j['title'] as String,j['category'] as String,j['image'] as String,j['video'] as String?,j['thumbnail'] as String?);
}
const demo = [Wall('spectrum','Spectrum · live demo','Equalizer','assets/spectrum.png','assets/spectrum.mp4'),Wall('spectrum_static','Spectrum · still demo','Equalizer','assets/spectrum.png')];

// A single shared disk cache for gallery images; full-screen previews retain resolution.
final imageCache = CacheManager(Config('wallpaperImagesV1',
    stalePeriod: const Duration(days: 14), maxNrOfCacheObjects: 250));
const int mediaBudget = 200 * 1024 * 1024;
const int maxMediaFile = 50 * 1024 * 1024;
final Set<String> pinnedMedia = {};
final Map<String, Future<File>> pendingMedia = {};

Future<void> pruneMedia(Directory dir, String keep) async {
  final entries = <(File, FileStat)>[];
  var total = 0;
  await for (final entry in dir.list(followLinks: false)) {
    if (entry is! File || entry.path.endsWith('.part')) continue;
    try {
      final stat = await entry.stat();
      if (stat.type != FileSystemEntityType.file) continue;
      entries.add((entry, stat)); total += stat.size;
    } on FileSystemException { continue; }
  }
  entries.sort((a,b) => a.$2.modified.compareTo(b.$2.modified));
  final cutoff = DateTime.now().subtract(const Duration(days: 30));
  for (final entry in entries) {
    if (entry.$1.path == keep || pinnedMedia.contains(entry.$1.path)) continue;
    if (total <= mediaBudget && !entry.$2.modified.isBefore(cutoff)) continue;
    try { await entry.$1.delete(); total -= entry.$2.size; }
    on FileSystemException { continue; }
  }
}

Future<File> localFile(String source, {void Function(double?)? onProgress}) async {
  final dir = await getApplicationSupportDirectory();
  final cache = Directory('${dir.path}/wallpapers'); await cache.create(recursive: true);
  final name = sha256.convert(utf8.encode(source)).toString();
  final file = File('${cache.path}/$name');
  final existing = pendingMedia[file.path];
  if (existing != null) return existing;
  final task = _fetchMedia(source, file, cache, onProgress);
  pendingMedia[file.path] = task;
  try { return await task; }
  finally { pendingMedia.remove(file.path); }
}

Future<File> _fetchMedia(String source, File file, Directory cache,
    void Function(double?)? onProgress) async {
  if (await file.exists() && await file.length() > 0) {
    await file.setLastModified(DateTime.now());
    await pruneMedia(cache, file.path);
    onProgress?.call(1);
    return file;
  }
  final part = File('${file.path}.part');
  try {
    if (source.startsWith('assets/')) {
      final bytes = await rootBundle.load(source);
      await part.writeAsBytes(bytes.buffer.asUint8List(bytes.offsetInBytes,bytes.lengthInBytes));
    } else {
      final uri = Uri.parse(source);
      if (uri.scheme != 'https' || uri.host.isEmpty) throw Exception('HTTPS required');
      final client = HttpClient()..connectionTimeout = const Duration(seconds: 15);
      IOSink? sink;
      try {
        final request = await client.getUrl(uri).timeout(const Duration(seconds: 20));
        final response = await request.close().timeout(const Duration(seconds: 30));
        if (response.statusCode != 200) throw Exception('Download failed: ${response.statusCode}');
        if (response.contentLength > maxMediaFile) throw Exception('Wallpaper exceeds 50 MB');
        var received = 0;
        sink = part.openWrite();
        await for (final chunk in response.timeout(const Duration(seconds: 30))) {
          received += chunk.length;
          if (received > maxMediaFile) throw Exception('Wallpaper exceeds 50 MB');
          sink.add(chunk);
          if (response.contentLength > 0) {
            onProgress?.call((received / response.contentLength).clamp(0.0,1.0).toDouble());
          }
        }
        await sink.flush();
        await sink.close();
        sink = null;
        if (received == 0 || (response.contentLength > 0 && received != response.contentLength)) {
          throw Exception('Incomplete wallpaper download');
        }
      } finally {
        client.close(force: true);
        if (sink != null) await sink.close();
      }
    }
    await part.rename(file.path);
    await pruneMedia(cache, file.path);
    onProgress?.call(1);
    return file;
  } finally {
    if (await part.exists()) await part.delete();
  }
}

Widget picture(String source, {BoxFit fit = BoxFit.cover, bool thumbnail = false}) {
  if (source.startsWith('assets/')) {
    return Image.asset(source, fit: fit, cacheWidth: thumbnail ? 400 : null);
  }
  final uri = Uri.tryParse(source);
  if (uri == null || uri.scheme != 'https' || uri.host.isEmpty) {
    return const Center(child: Icon(Icons.broken_image_outlined));
  }
  return CachedNetworkImage(
    imageUrl: source, cacheManager: imageCache, fit: fit,
    memCacheWidth: thumbnail ? 400 : null,
    fadeInDuration: const Duration(milliseconds: 120),
    placeholder: (_, __) => const ColoredBox(color: Color(0xff151d27)),
    errorWidget: (_, __, ___) => const Center(child: Icon(Icons.broken_image_outlined)),
  );
}

class WallpaperApp extends StatelessWidget {
 const WallpaperApp({super.key});
 @override Widget build(BuildContext context)=>MaterialApp(debugShowCheckedModeBanner:false,theme:ThemeData(useMaterial3:true,brightness:Brightness.dark,colorSchemeSeed:const Color(0xff75dbc2),scaffoldBackgroundColor:const Color(0xff0b1017)),home:const Gallery());
}

class Gallery extends StatefulWidget {const Gallery({super.key}); @override State<Gallery> createState()=>_GalleryState();}
class _GalleryState extends State<Gallery> {
 List<Wall> walls=demo; String filter='All'; String search=''; bool loading=false; String? error;
 @override void initState(){super.initState(); if(catalogUrl.isNotEmpty) refresh();}
 Future<void> refresh() async {
  if(catalogUrl.isEmpty || loading)return;
  setState((){loading=true;error=null;}); final client=HttpClient();
  try {
    final uri=Uri.parse(catalogUrl); if(uri.scheme!='https')throw Exception('HTTPS required');
    final r=await(await client.getUrl(uri)).close(); if(r.statusCode!=200)throw Exception('Catalog unavailable');
    final raw=jsonDecode(await r.transform(utf8.decoder).join()) as List;
    final items=raw.map((e)=>Wall.json(Map<String,dynamic>.from(e as Map))).toList();
    if(mounted)setState(()=>walls=items);
  } catch(e){if(mounted)setState(()=>error='Catalog unavailable.');}
  finally{client.close();if(mounted)setState(()=>loading=false);}
 }
 @override Widget build(BuildContext context){
  final items=walls.where((w)=>(filter=='All'||(filter=='Live'&&w.video!=null)||(filter=='Static'&&w.video==null)||w.category==filter)&&w.title.toLowerCase().contains(search.toLowerCase())).toList();
  return Scaffold(
    appBar:AppBar(title:const Text('Sound Wallpapers'),actions:[IconButton(onPressed:catalogUrl.isEmpty?null:refresh,icon:const Icon(Icons.refresh))]),
    body:SafeArea(child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
      const Padding(padding:EdgeInsets.fromLTRB(16,8,16,2),child:Text('Explore wallpapers',style:TextStyle(fontSize:24,fontWeight:FontWeight.bold))),
      Padding(padding:const EdgeInsets.all(16),child:TextField(onChanged:(v)=>setState(()=>search=v),decoration:const InputDecoration(prefixIcon:Icon(Icons.search),hintText:'Search wallpapers',border:OutlineInputBorder()))),
      SizedBox(height:48,child:ListView(scrollDirection:Axis.horizontal,padding:const EdgeInsets.symmetric(horizontal:12),children:[
        for(final f in {'All','Live','Static',...walls.map((w)=>w.category)})
          Padding(padding:const EdgeInsets.symmetric(horizontal:4),child:ChoiceChip(label:Text(f),selected:filter==f,onSelected:(_)=>setState(()=>filter=f)))
      ])),
      if(loading)const LinearProgressIndicator(),
      if(error!=null)Padding(padding:const EdgeInsets.all(12),child:Text(error!)),
      Expanded(child:items.isEmpty?const Center(child:Text('No wallpapers found')):GridView.builder(
        padding:const EdgeInsets.all(14),
        gridDelegate:const SliverGridDelegateWithFixedCrossAxisCount(crossAxisCount:2,crossAxisSpacing:12,mainAxisSpacing:12,childAspectRatio:0.61),
        itemCount:items.length,
        itemBuilder:(context,i){
          final w=items[i];
          return InkWell(onTap:()=>Navigator.push(context,MaterialPageRoute(builder:(_)=>Preview(wall:w))),borderRadius:BorderRadius.circular(16),
            child:ClipRRect(borderRadius:BorderRadius.circular(16),child:Stack(fit:StackFit.expand,children:[
              picture(w.galleryImage, thumbnail: true),
              Positioned(top:10,left:10,child:Chip(visualDensity:VisualDensity.compact,label:Text(w.video==null?'STATIC':'LIVE'))),
              Positioned(bottom:0,left:0,right:0,child:Container(color:Colors.black54,padding:const EdgeInsets.all(12),child:Text(w.title,maxLines:2)))
            ])));
        }))
    ])));
 }
}

class Preview extends StatefulWidget {
  final Wall wall;
  const Preview({super.key,required this.wall});
  @override State<Preview> createState()=>_PreviewState();
}
class _PreviewState extends State<Preview> with WidgetsBindingObserver {
  VideoPlayerController? controller;
  File? file;
  bool busy=true, foreground=true, applying=false;
  bool fit=false, darkDim=false;
  double speed=1, brightness=1;
  int rotation=0;
  String? error;
  double? progress;
  bool get live => widget.wall.video!=null;
  @override void initState(){
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    load();
  }
  Future<void> load() async {
    setState((){busy=true;error=null;progress=null;});
    try {
      final f=await localFile(widget.wall.video??widget.wall.image,
        onProgress:(p){if(mounted)setState(()=>progress=p);});
      if(!mounted)return;
      file=f; pinnedMedia.add(f.path);
      if(live){
        final c=VideoPlayerController.file(f); controller=c;
        await c.initialize();
        if(!mounted)return;
        await c.setLooping(true); await c.setVolume(0);
        await c.setPlaybackSpeed(speed);
        if(foreground && mounted)await c.play();
      }
      if(mounted)setState(()=>busy=false);
    } catch(e){
      final c=controller; controller=null;
      await c?.dispose();
      if(file!=null)pinnedMedia.remove(file!.path);
      file=null;
      if(mounted)setState((){error='Could not load wallpaper';busy=false;});
    }
  }
  @override void didChangeAppLifecycleState(AppLifecycleState state){
    foreground=state==AppLifecycleState.resumed;
    final c=controller;
    if(c!=null&&c.value.isInitialized){
      if(foreground){c.play();}else{c.pause();}
    }
  }
  @override void dispose(){
    WidgetsBinding.instance.removeObserver(this);
    controller?.dispose();
    if(file!=null)pinnedMedia.remove(file!.path);
    super.dispose();
  }
  Future<void> changeSpeed(double value) async {
    try{
      final c=controller;
      if(c!=null&&c.value.isInitialized)await c.setPlaybackSpeed(value);
      if(mounted)setState(()=>speed=value);
    } catch(e){
      if(mounted)ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content:Text('Playback speed not supported')));
    }
  }
  Future<void> settings() async {
    await showModalBottomSheet<void>(
      context:context, showDragHandle:true, isScrollControlled:true,
      builder:(ctx)=>StatefulBuilder(builder:(ctx,update)=>SafeArea(
        child:SingleChildScrollView(padding:const EdgeInsets.fromLTRB(24,8,24,24),child:Column(
          mainAxisSize:MainAxisSize.min,crossAxisAlignment:CrossAxisAlignment.start,children:[
          Text('Live wallpaper settings',style:Theme.of(ctx).textTheme.titleLarge),
          const SizedBox(height:18),
          Text('Playback speed · ${speed.toStringAsFixed(2)}×'),
          Wrap(spacing:8,children:[for(final v in [0.5,0.75,1.0,1.25,1.5,2.0])
            ChoiceChip(label:Text('${v}×'),selected:speed==v,onSelected:(_)async{
              await changeSpeed(v);if(ctx.mounted)update((){});
            })]),
          const SizedBox(height:14),
          Text('Brightness · ${(brightness*100).round()}%'),
          Slider(min:0.25,max:1,divisions:15,value:brightness,onChanged:(v){setState(()=>brightness=v);update((){});}),
          SwitchListTile(contentPadding:EdgeInsets.zero,title:const Text('Dim in system dark mode'),subtitle:const Text('Additional dimming in dark mode'),value:darkDim,onChanged:(v){setState(()=>darkDim=v);update((){});}),
          const SizedBox(height:8),
          Text('Screen fit',style:Theme.of(ctx).textTheme.titleMedium),
          Wrap(spacing:8,children:[
            ChoiceChip(label:const Text('Fill screen'),selected:!fit,onSelected:(_){setState(()=>fit=false);update((){});}),
            ChoiceChip(label:const Text('Fit entire video'),selected:fit,onSelected:(_){setState(()=>fit=true);update((){});}),
          ]),
          ListTile(contentPadding:EdgeInsets.zero,title:Text('Rotation · ${rotation*90}°'),trailing:IconButton(icon:const Icon(Icons.rotate_right),onPressed:(){setState(()=>rotation=(rotation+1)%4);update((){});}),),
          OutlinedButton(onPressed:()async{
            await changeSpeed(1);if(!mounted||!ctx.mounted)return;
            setState((){brightness=1;fit=false;darkDim=false;rotation=0;});update((){});
          },child:const Text('Reset settings')),
          const SizedBox(height:10),
          SizedBox(width:double.infinity,child:FilledButton(onPressed:()=>Navigator.pop(ctx),child:const Text('Done')))
        ])))
      ));
  }
  Future<void> apply() async {
    if(applying||busy||file==null)return;
    setState(()=>applying=true);
    try{
      final applied=await native.invokeMethod<bool>(live?'setLive':'setStatic',{
        'path':file!.path,'speed':speed,'brightness':brightness,'fit':fit,'darkDim':darkDim,'rotation':rotation});
      if(mounted&&applied==true)ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content:Text('Wallpaper set')));
    } catch(e){
      if(mounted)ScaffoldMessenger.of(context).showSnackBar(SnackBar(content:Text('Could not set wallpaper: $e')));
    } finally{if(mounted)setState(()=>applying=false);}
  }
  @override Widget build(BuildContext context){
    final c=controller;
    final ready=c!=null&&c.value.isInitialized&&!busy;
    final dim=brightness*(darkDim&&MediaQuery.platformBrightnessOf(context)==Brightness.dark?0.75:1.0);
    return Scaffold(backgroundColor:Colors.black,body:Stack(fit:StackFit.expand,children:[
      if(!ready)picture(widget.wall.image),
      if(c!=null&&ready)
        ClipRect(child:FittedBox(fit:fit?BoxFit.contain:BoxFit.cover,child:RotatedBox(
          quarterTurns:rotation,child:SizedBox(width:c.value.size.width,height:c.value.size.height,child:VideoPlayer(c))))),
      if(live&&dim<1)IgnorePointer(child:ColoredBox(color:Colors.black.withAlpha(((1-dim)*255).round()))),
      SafeArea(child:Column(children:[
        Padding(padding:const EdgeInsets.symmetric(horizontal:8),child:Row(children:[
          IconButton.filledTonal(onPressed:()=>Navigator.pop(context),icon:const Icon(Icons.arrow_back)),
          const Spacer(),
          if(live)IconButton.filledTonal(onPressed:busy||error!=null||applying?null:settings,icon:const Icon(Icons.settings),tooltip:'Live wallpaper settings')
        ])),
        const Spacer(),
        if(busy)Padding(padding:const EdgeInsets.all(16),child:Column(children:[
          LinearProgressIndicator(value:progress),const SizedBox(height:8),
          Text(progress==null?'Loading wallpaper…':'Loading ${(progress!*100).round()}%')])),
        if(error!=null)Column(children:[Text(error!),OutlinedButton(onPressed:load,child:const Text('Retry'))]),
        Padding(padding:const EdgeInsets.all(18),child:SizedBox(width:double.infinity,child:FilledButton.icon(
          onPressed:busy||applying||error!=null||file==null?null:apply,
          icon:const Icon(Icons.wallpaper),label:Text(applying?'Opening wallpaper picker…':'Set wallpaper'))))
      ]))
    ]));
  }
}
