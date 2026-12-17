import 'dart:io';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

class const PhotoStudio({super.key, required final String path}) extends StatefulWidget {
  @override
  State<PhotoStudio> createState() => _PhotoStudioState();
}

class _PhotoStudioState extends State<PhotoStudio> {
  static const _channel = MethodChannel('hgallery/ai');
  static const _tools = ['Brightness','Contrast','Saturation','Warmth','Tint','Fade','Crop left','Crop right','Crop top','Crop bottom'];
  static const _looks = <String,List<double>>{
    'Natural':[0,0,0,0,0,0],
    'Vivid':[4,16,30,5,0,0],
    'Portrait':[9,-5,6,18,6,4],
    'Cinema':[-4,24,-18,-16,3,9],
    'Golden':[6,12,15,42,2,6],
    'Frost':[8,6,-16,-36,2,4],
    'Mono':[0,22,-100,0,0,0],
    'Vintage':[3,5,-42,30,7,25],
  };
  final _history = <List<double>>[];
  final _redo = <List<double>>[];
  var _v = List<double>.filled(12,0);
  int _tool = 0;
  bool _before = false, _saving = false;

  bool _paint = false;
  double _brush = .08;
  Color _color = Colors.white;
  Uint8List? _image;
  String? _backdrop;
  final _strokes = <List<double>>[];
  final _undone = <List<double>>[];
  final _surface = GlobalKey();

  Uint8List? _subject;
  bool _cutting=false;

  Future<void> _automatic() async {
    if(_subject!=null){
      setState(()=>_subject=null);
      return;
    }
    setState(()=>_cutting=true);
    try{
      final bytes=await _channel.invokeMethod<Uint8List>('foreground',widget.path);
      if(mounted)setState(()=>_subject=bytes);
    } on PlatformException {
      if(mounted)ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content:Text('Could not isolate the subject. Try brushing the background.')));
    } finally {
      if(mounted)setState(()=>_cutting=false);
    }
  }

  Future<void> _choose() async {
    try {
      final uri = await const MethodChannel('hgallery/background').invokeMethod<String>('pick');
      if(uri==null || !mounted)return;
      final bytes=await _channel.invokeMethod<Uint8List>('preview',uri);
      if(mounted && bytes!=null){
        setState((){
        _image=bytes;
        _backdrop=uri;
        });
      }
    } on PlatformException {
      if(mounted)ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content:Text('Choose a local image that can be opened.')));
    }
  }

  void _mark(Offset local,bool start){
    final size=_surface.currentContext?.size;
    if(size==null||size.isEmpty)return;
    setState((){
      if(start){
        _undone.clear();
        _strokes.add([_brush]);
      }
      if(_strokes.isNotEmpty)_strokes.last.addAll([local.dx/size.width,local.dy/size.height]);
    });
  }

  Widget _layers(Widget photo) {
    final layers=Stack(fit:StackFit.loose,children:[
      Positioned.fill(child:_image==null?ColoredBox(color:_color):Image.memory(_image!,fit:BoxFit.cover,gaplessPlayback:true)),
      ClipRect(clipBehavior:Clip.antiAliasWithSaveLayer,child:CustomPaint(key:_surface,foregroundPainter:_Erase(_strokes),child:photo)),
    ]);
    return Listener(
      onPointerDown:_paint?(e)=>_mark(e.localPosition,true):null,
      onPointerMove:_paint?(e)=>_mark(e.localPosition,false):null,
      child:layers,
    );
  }

  Widget _backgroundTools()=>Column(children:[
    TextButton.icon(onPressed:_cutting?null:_automatic,icon:const Icon(Icons.auto_awesome),label:Text(_cutting?'Finding subject…':_subject==null?'Auto cutout':'Remove cutout')),
    const Text('Pick a photo or colour. Brush to erase more.'),
    Row(children:[
      IconButton(tooltip:'Undo stroke',onPressed:_strokes.isEmpty?null:()=>setState(()=>_undone.add(_strokes.removeLast())),icon:const Icon(Icons.undo)),
      Expanded(child:Slider(min:.005,max:.32,value:_brush,onChanged:(x)=>setState(()=>_brush=x))),
      IconButton(tooltip:'Redo stroke',onPressed:_undone.isEmpty?null:()=>setState(()=>_strokes.add(_undone.removeLast())),icon:const Icon(Icons.redo)),
    ]),
    SingleChildScrollView(scrollDirection:Axis.horizontal,child:Row(children:[
      TextButton.icon(onPressed:_choose,icon:const Icon(Icons.photo_library_outlined),label:const Text('Photo')),
      for(final c in const <Color>[Colors.white,Colors.black,Colors.grey,Colors.blue,Colors.teal,Colors.green,Colors.amber,Colors.pink,Colors.deepPurple])
        IconButton(onPressed:()=>setState((){_image=null;_backdrop=null;_color=c;}),icon:CircleAvatar(radius:16,backgroundColor:c,child:_image==null&&c==_color?Icon(Icons.check,size:18,color:c.computeLuminance()>.5?Colors.black:Colors.white):null)),
    ])),
    Row(mainAxisAlignment:MainAxisAlignment.spaceEvenly,children:[
      TextButton(onPressed:()=>setState((){_strokes.clear();_undone.clear();}),child:const Text('Clear brush')),
      FilledButton(onPressed:_cutting?null:()=>setState(()=>_paint=false),child:const Text('Done')),
    ]),
  ]);

  void _remember() {
    _history.add([..._v]);
    _redo.clear();
  }

  void _change(VoidCallback apply) => setState(() {
    _remember();
    apply();
  });

  List<double> get _matrix {
    final fade = _v[5]/160;
    final c = (1+_v[1]/120)*(1-fade);
    final s = 1+_v[2]/100;
    final offset = 128*(1-c)+_v[0]*1.35+fade*35;
    final tint = [_v[3]*.6+_v[4]*.2,-_v[4]*.55,-_v[3]*.6+_v[4]*.2];
    const weights = [.2126,.7152,.0722];
    return [
      for (var i=0;i<3;i++) ...[
        for(var j=0;j<3;j++) c*((i==j?s:0.0)+(1-s)*weights[j]),
        0,offset+tint[i],
      ],
      0,0,0,1,0,
    ];
  }

  List<double> get _crop => [_v[6]/100,_v[8]/100,1-(_v[6]+_v[7])/100,1-(_v[8]+_v[9])/100];

  Future<void> _save() async {
    setState(() => _saving=true);
    try {
      final result = await _channel.invokeMethod<String>('studio',{
        'auto':_subject!=null,'strokes':_strokes,'color':_color.toARGB32(),'backdrop':_backdrop,'path':widget.path,'matrix':_matrix,'crop':_crop,'turns':_v[10].toInt(),'flip':_v[11]==1,
      });
      if(!mounted)return;
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content:Text('Saved a copy to $result')));
    } on PlatformException catch(e) {
      if(mounted)ScaffoldMessenger.of(context).showSnackBar(SnackBar(content:Text('Could not save • ${e.message}')));
    } finally {
      if(mounted)setState(() => _saving=false);
    }
  }

  Widget _preview() {
    final photo = Image.file(File(widget.path),cacheWidth:1440,filterQuality:FilterQuality.medium,
      errorBuilder:(_,_,_)=>const Icon(Icons.broken_image_outlined));
    if(_before)return FittedBox(child:photo);
    final crop = _crop;
    return FittedBox(
      child: RotatedBox(quarterTurns:_v[10].toInt(),
        child:Transform.flip(flipX:_v[11]==1,
          child:ClipRect(child:Align(
            widthFactor:crop[2],heightFactor:crop[3],
            alignment:Alignment(crop[2]==1?0:2*crop[0]/(1-crop[2])-1,crop[3]==1?0:2*crop[1]/(1-crop[3])-1),
            child:_layers(ColorFiltered(colorFilter:ColorFilter.matrix(_matrix),child:_subject==null?photo:Image.memory(_subject!))),
          )),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final style=Theme.of(context);
    return Scaffold(
      appBar:AppBar(title:const Text('Photo editor'),actions:[
        if(!_paint)TextButton(onPressed:()=>setState(()=>_paint=true),child:const Text('Background')),
        if(!_paint)IconButton(tooltip:'Undo',icon:const Icon(Icons.undo),onPressed:_history.isEmpty?null:()=>setState((){
          _redo.add(_v);
          _v=_history.removeLast();
        })),
        if(!_paint)IconButton(tooltip:'Redo',icon:const Icon(Icons.redo),onPressed:_redo.isEmpty?null:()=>setState((){
          _history.add(_v);
          _v=_redo.removeLast();
        })),
      ]),
      body:SafeArea(child:LayoutBuilder(builder:(context,box){
        final tools=SingleChildScrollView(child:_paint?_backgroundTools():Column(children:[
          SingleChildScrollView(scrollDirection:Axis.horizontal,child:Row(children:[
            for(final look in _looks.entries)
              Padding(padding:const EdgeInsets.symmetric(horizontal:4),child:ActionChip(
                label:Text(look.key),onPressed:()=>_change(()=>_v.setRange(0,6,look.value)),
              )),
          ])),
          Row(children:[
            Expanded(child:Slider(min:_tool>=5?0:-100,max:_tool>=6?45:100,value:_v[_tool],
              onChangeStart:(_)=>_remember(),onChanged:(value)=>setState(()=>_v[_tool]=value.roundToDouble()))),
            SizedBox(width:48,child:Text(_v[_tool].toStringAsFixed(0),style:style.textTheme.titleMedium)),
          ]),
          SingleChildScrollView(scrollDirection:Axis.horizontal,child:Row(children:[
            for(var i=0;i<_tools.length;i++)
              Padding(padding:const EdgeInsets.symmetric(horizontal:4),child:ChoiceChip(
                label:Text(_tools[i]),selected:i==_tool,onSelected:(_)=>setState(()=>_tool=i),
              )),
          ])),
          Wrap(crossAxisAlignment:WrapCrossAlignment.center,children:[
            IconButton(tooltip:'Change background',onPressed:()=>setState(()=>_paint=true),icon:const Icon(Icons.wallpaper)),
            IconButton(tooltip:'Rotate',onPressed:()=>_change(()=>_v[10]=(_v[10]+1)%4.0),icon:const Icon(Icons.rotate_right)),
            IconButton(tooltip:'Mirror',onPressed:()=>_change(()=>_v[11]=1-_v[11]),icon:const Icon(Icons.flip)),
            IconButton(tooltip:'Reset',onPressed:()=>_change((){_v.fillRange(0,12,0);_subject=null;_strokes.clear();_undone.clear();}),icon:const Icon(Icons.restart_alt)),
            FilledButton.icon(onPressed:_saving?null:_save,icon:const Icon(Icons.save_outlined),label:Text(_saving?'Saving…':'Save copy')),
          ]),
        ]));
        final preview=Expanded(child:GestureDetector(
          behavior:HitTestBehavior.opaque,
          onTapDown:_paint?null:(_)=>setState(()=>_before=true),
          onTapCancel:_paint?null:()=>setState(()=>_before=false),
          onTapUp:_paint?null:(_)=>setState(()=>_before=false),
          child:ColoredBox(color:Colors.black,child:Stack(fit:StackFit.expand,children:[
            Padding(padding:const EdgeInsets.all(8),child:_preview()),
            if(!_paint)Positioned(bottom:8,left:12,child:ColoredBox(color:Colors.black54,child:Padding(
              padding:const EdgeInsets.all(5),child:Text(_before?'Original':'Hold for original',style:const TextStyle(color:Colors.white,fontSize:12)),
            ))),
          ])),
        ));
        if(box.maxWidth>box.maxHeight)return Row(children:[preview,SizedBox(width:box.maxWidth*.45,child:tools)]);
        return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[preview,ConstrainedBox(constraints:BoxConstraints(maxHeight:box.maxHeight*.48),child:tools)]);
      })),
    );
  }
}

class _Erase extends CustomPainter {
  final List<List<double>> strokes;
  new(this.strokes);

  @override
  void paint(Canvas canvas,Size size){
    final brush=Paint()
      ..blendMode=BlendMode.clear
      ..strokeCap=StrokeCap.round;
    for(final line in strokes){
      if(line.length<3)continue;
      brush.strokeWidth=line.first*size.shortestSide;
      var last=Offset(line[1]*size.width,line[2]*size.height);
      canvas.drawCircle(last,brush.strokeWidth/2,brush);
      for(var i=3;i+1<line.length;i+=2){
        final point=Offset(line[i]*size.width,line[i+1]*size.height);
        canvas.drawLine(last,point,brush);
        last=point;
      }
    }
  }

  @override
  bool shouldRepaint(_Erase oldDelegate)=>true;
}
