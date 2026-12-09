import 'dart:convert';
import 'dart:io';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';
import 'package:video_player/video_player.dart';

const native = MethodChannel('wallpapers/native');
const catalogUrl = String.fromEnvironment('CATALOG_URL');
void main() => runApp(const WallpaperApp());

class Wall {
  final String id, title, category, image;
  final String? video;
  const Wall(this.id,this.title,this.category,this.image,[this.video]);
  factory Wall.json(Map<String,dynamic> j) => Wall(j['id'] as String,j['title'] as String,j['category'] as String,j['image'] as String,j['video'] as String?);
}
const demo = [Wall('spectrum','Spectrum · live demo','Equalizer','assets/spectrum.png','assets/spectrum.mp4'),Wall('spectrum_static','Spectrum · still demo','Equalizer','assets/spectrum.png')];

Future<File> localFile(String source) async {
  final dir = await getApplicationSupportDirectory();
  final cache = Directory('${dir.path}/wallpapers'); await cache.create(recursive:true);
  final name = base64Url.encode(utf8.encode(source)).replaceAll('=','');
  final file = File('${cache.path}/$name');
  if (await file.exists() && await file.length()>0) return file;
  if(source.startsWith('assets/')) {
    final bytes=await rootBundle.load(source); await file.writeAsBytes(bytes.buffer.asUint8List(bytes.offsetInBytes,bytes.lengthInBytes));
  } else {
    final uri=Uri.parse(source); if(uri.scheme!='https') throw Exception('HTTPS required');
    final client=HttpClient(); final part=File('${file.path}.part');
    try {
      final response=await (await client.getUrl(uri)).close();
      if(response.statusCode!=200) throw Exception('Download failed: ${response.statusCode}');
      await response.pipe(part.openWrite()); await part.rename(file.path);
    } finally {client.close(force:true); if(await part.exists()) await part.delete();}
  }
  return file;
}

Widget picture(String source,{BoxFit fit=BoxFit.cover}) => source.startsWith('assets/') ? Image.asset(source,fit:fit) : Image.network(source,fit:fit,errorBuilder:(_,__,___)=>const Center(child:Icon(Icons.broken_image_outlined)));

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
              picture(w.image),
              Positioned(top:10,left:10,child:Chip(visualDensity:VisualDensity.compact,label:Text(w.video==null?'STATIC':'LIVE'))),
              Positioned(bottom:0,left:0,right:0,child:Container(color:Colors.black54,padding:const EdgeInsets.all(12),child:Text(w.title,maxLines:2)))
            ])));
        }))
    ])));
 }
}

class Preview extends StatefulWidget {final Wall wall; const Preview({super.key,required this.wall}); @override State<Preview> createState()=>_PreviewState();}
class _PreviewState extends State<Preview> with WidgetsBindingObserver {
 VideoPlayerController? controller; File? file; bool busy=true; bool foreground=true; bool applying=false; String? error;
 @override void initState(){super.initState();WidgetsBinding.instance.addObserver(this);load();}
 Future<void> load() async {
  setState((){busy=true;error=null;});
  try{
    final f=await localFile(widget.wall.video??widget.wall.image);if(!mounted)return;file=f;
    if(widget.wall.video!=null){
      final c=VideoPlayerController.file(f);controller=c;
      await c.initialize();if(!mounted)return;
      await c.setLooping(true);await c.setVolume(0);
      if(foreground && mounted)await c.play();
    }
    if(mounted)setState(()=>busy=false);
  }catch(e){if(mounted)setState((){error='Could not load wallpaper';busy=false;});}
 }
 @override void didChangeAppLifecycleState(AppLifecycleState state){
  foreground=state==AppLifecycleState.resumed;final c=controller;
  if(c!=null&&c.value.isInitialized){if(foreground){c.play();}else{c.pause();}}
 }
 @override void dispose(){WidgetsBinding.instance.removeObserver(this);controller?.dispose();super.dispose();}
 Future<void> apply() async {
  if(applying || file==null)return;
  setState(()=>applying=true);
  try{
    await native.invokeMethod(widget.wall.video==null?'setStatic':'setLive',{'path':file!.path});
    if(mounted&&widget.wall.video==null)ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content:Text('Wallpaper set')));
  }catch(e){if(mounted)ScaffoldMessenger.of(context).showSnackBar(SnackBar(content:Text('Could not set wallpaper: $e')));}
  finally{if(mounted)setState(()=>applying=false);}
 }
 @override Widget build(BuildContext context){
  final c=controller;
  return Scaffold(body:Stack(fit:StackFit.expand,children:[
    picture(widget.wall.image),
    if(c!=null&&c.value.isInitialized)ClipRect(child:FittedBox(fit:BoxFit.cover,child:SizedBox(width:c.value.size.width,height:c.value.size.height,child:VideoPlayer(c)))),
    SafeArea(child:Column(children:[
      Align(alignment:Alignment.topLeft,child:IconButton.filledTonal(onPressed:()=>Navigator.pop(context),icon:const Icon(Icons.arrow_back))),
      const Spacer(),
      if(busy)const Padding(padding:EdgeInsets.all(16),child:LinearProgressIndicator()),
      if(error!=null)Text(error!),
      Padding(padding:const EdgeInsets.all(18),child:SizedBox(width:double.infinity,child:FilledButton.icon(onPressed:busy||applying||error!=null||file==null?null:apply,icon:const Icon(Icons.wallpaper),label:const Text('Set wallpaper'))))
    ]))
  ]));
 }
}
