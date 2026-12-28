import 'package:aves/model/entry/entry.dart';
import 'package:aves/widgets/manual_folders.dart';
import 'package:flutter/services.dart';

class HShare {
  static Future<void> open([Iterable<AvesEntry> entries = const <AvesEntry>[]]) async {
    final uris = entries.where((e) => !e.trashed && !ManualFolders.hides(e.directory)).map((e) => e.uri).toSet().toList();
    if (entries.isNotEmpty && uris.isEmpty) return;
    await const MethodChannel('hgallery/share').invokeMethod<void>('open', uris);
  }
}
