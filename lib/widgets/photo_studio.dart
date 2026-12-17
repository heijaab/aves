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
        'path':widget.path,'matrix':_matrix,'crop':_crop,'turns':_v[10].toInt(),'flip':_v[11]==1,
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
            child:ColorFiltered(colorFilter:ColorFilter.matrix(_matrix),child:photo),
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
        IconButton(tooltip:'Undo',icon:const Icon(Icons.undo),onPressed:_history.isEmpty?null:()=>setState((){
          _redo.add(_v);
          _v=_history.removeLast();
        })),
        IconButton(tooltip:'Redo',icon:const Icon(Icons.redo),onPressed:_redo.isEmpty?null:()=>setState((){
          _history.add(_v);
          _v=_redo.removeLast();
        })),
      ]),
      body:SafeArea(child:LayoutBuilder(builder:(context,box){
        final tools=SingleChildScrollView(child:Column(children:[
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
            IconButton(tooltip:'Rotate',onPressed:()=>_change(()=>_v[10]=(_v[10]+1)%4.0),icon:const Icon(Icons.rotate_right)),
            IconButton(tooltip:'Mirror',onPressed:()=>_change(()=>_v[11]=1-_v[11]),icon:const Icon(Icons.flip)),
            IconButton(tooltip:'Reset',onPressed:()=>_change(()=>_v.fillRange(0,12,0)),icon:const Icon(Icons.restart_alt)),
            FilledButton.icon(onPressed:_saving?null:_save,icon:const Icon(Icons.save_outlined),label:Text(_saving?'Saving…':'Save copy')),
          ]),
        ]));
        final preview=Expanded(child:GestureDetector(
          behavior:HitTestBehavior.opaque,
          onTapDown:(_)=>setState(()=>_before=true),
          onTapCancel:()=>setState(()=>_before=false),
          onTapUp:(_)=>setState(()=>_before=false),
          child:ColoredBox(color:Colors.black,child:Stack(fit:StackFit.expand,children:[
            Padding(padding:const EdgeInsets.all(8),child:_preview()),
            Positioned(bottom:8,left:12,child:ColoredBox(color:Colors.black54,child:Padding(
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
