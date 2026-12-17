import 'dart:io' show Platform;

import 'package:aves/model/source/collection_source.dart';
import 'package:flutter/foundation.dart' as foundation;
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

class const ManualFolders({super.key, final bool compact = false, final bool quickLock = false}) extends StatefulWidget {
  static Set<String> _incomplete = {};
  static bool needsCheck(String path) => _incomplete.contains(path);

  static Future<void> loadLocks() async {
    if (!Platform.isAndroid) return;
    try {
      final primary = await _channel.invokeMethod<String>('root');
      if (primary == null) return;
      final folders = await _channel.invokeMapMethod<String,String>('list');
      if (folders == null) return;
      final paths = folders.entries.where((item) => item.value.startsWith('Gallery only • '))
          .map((item) => _path(item.key, primary)).nonNulls.toSet();
      if (!foundation.setEquals(hidden.value, paths)) hidden.value = paths;
    } on MissingPluginException {
      return;
    }
  }

  static final hidden = ValueNotifier<Set<String>>({});
  static bool hides(String? dir) => dir != null && hidden.value.any((root) => dir == root || dir.startsWith('$root/'));

  static final recent = ValueNotifier<Set<String>>({});
  static Future<void> preview(String path) => _channel.invokeMethod<void>('previewAlbum', path);
  static final albums = ValueNotifier<Set<String>>({});
  static const _channel = MethodChannel('hgallery/folders');

  static Map<String, String> _encryption = {};

  static bool encrypted(String path) => _encryption.containsKey(path);

  static bool _checking = false;
  static Future<void> refresh(BuildContext context, CollectionSource source) async {
    if (_checking) return;
    _checking = true;
    try {
      _changes.value++;
      final found = await _channel.invokeMethod<int>('refresh', {
        'ids': source.allEntries.map((entry) => entry.contentId).nonNulls.toList(),
        'visible': source.visibleEntries.map((entry) => entry.directory).nonNulls.toSet().toList(),
      });
      await Future<void>.delayed(const Duration(milliseconds: 450));
      _changes.value++;
      if (context.mounted && (found ?? 0) > 0) {
        ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text('Updating $found media items')));
      }
    } on PlatformException catch (e) {
      if (context.mounted) ScaffoldMessenger.maybeOf(context)?.showSnackBar(SnackBar(content: Text(e.message ?? 'Check media access')));
    } finally {
      _checking = false;
    }
  }

  static Future<void> findAlbum() async {
    await _channel.invokeMethod<void>('findAlbum');
    _changes.value++;
  }

  static final _changes = ValueNotifier<int>(0);
  static Future<void> openAlbum(String path) async {
    final uri = _encryption[path];
    if (uri != null) {
      await _channel.invokeMethod<void>('open', uri);
      return;
    }
    await _channel.invokeMethod<void>('album', path);
    await loadLocks();
    _changes.value++;
  }

  static String? _path(String value, String primary) {
    final segments = Uri.tryParse(value)?.pathSegments;
    if (segments == null || segments.length != 2 || segments.first != 'tree') return null;
    final id = segments.last;
    final split = id.indexOf(':');
    if (split <= 0 || split == id.length - 1) return null;
    final volume = id.substring(0, split);
    final root = volume == 'primary' ? primary : '/storage/$volume';
    return '$root/${id.substring(split + 1)}';
  }

  @override
  State<ManualFolders> createState() => _ManualFoldersState();
}

class _ManualFoldersState extends State<ManualFolders> with WidgetsBindingObserver {
  Map<String, String> _folders = {};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    ManualFolders._changes.addListener(_refresh);
    _refresh();
  }

  @override
  void dispose() {
    ManualFolders._changes.removeListener(_refresh);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _refresh();
  }

  int _revision = 0;

  Future<void> _refresh() async {
    final revision = ++_revision;
    try {
      final primary = await ManualFolders._channel.invokeMethod<String>('root');
      if (primary == null) return;
      final folders = await ManualFolders._channel.invokeMapMethod<String, String>('list');
      final recent = await ManualFolders._channel.invokeListMethod<String>('recent') ?? <String>[];
      if (mounted && revision == _revision && folders != null) {
        ManualFolders._incomplete = folders.entries
            .where((item) => RegExp(r'^(Mixed|Processing|Check folder) • ').hasMatch(item.value))
            .map((item) => ManualFolders._path(item.key, primary))
            .nonNulls
            .toSet();
        ManualFolders._encryption = {
          for (final item in folders.entries)
            if (!item.value.startsWith('Gallery only • ') && ManualFolders._path(item.key, primary) != null)
              ManualFolders._path(item.key, primary)!: item.key,
        };
        final marked = folders.entries
            .where((item) => item.value.startsWith('Gallery only • '))
            .map((item) => ManualFolders._path(item.key, primary))
            .nonNulls
            .toSet();
        final restored = recent.toSet();
        if (!foundation.setEquals(restored, ManualFolders.recent.value)) ManualFolders.recent.value = restored;
        if (!foundation.setEquals(marked, ManualFolders.hidden.value)) ManualFolders.hidden.value = marked;
        final paths = folders.keys.map((uri) => ManualFolders._path(uri, primary)).nonNulls.toSet();
        if (!foundation.setEquals(paths, ManualFolders.albums.value)) ManualFolders.albums.value = paths;
        setState(() => _folders = folders);
      }
    } on MissingPluginException {
      return;
    }
  }

  Future<void> _open([String? uri]) async {
    await ManualFolders._channel.invokeMethod<void>('open', uri);
  }

  @override
  Widget build(BuildContext context) {
    if (widget.compact) return const SizedBox.shrink();
    return Column(
      mainAxisSize: .min,
      children: [
        if (!widget.quickLock) ...[
          ListTile(
            leading: const Icon(Icons.security),
            title: const Text('Folder encryption'),
            subtitle: const Text('Encrypt or decrypt files with AES'),
            onTap: _open,
          ),
          for (final folder in _folders.entries.where((item) => !item.value.startsWith('Gallery only • ')))
            ListTile(
              leading: const Icon(Icons.enhanced_encryption_outlined),
              title: Text(folder.value),
              onTap: () => _open(folder.key),
            ),
        ] else ...[
          ListTile(
            leading: const Icon(Icons.lock_outline),
            title: const Text('Quick lock'),
            subtitle: const Text('Long-press an album to lock it in H Gallery only. Other apps can still view the files.'),
            onTap: () async {
              await ManualFolders._channel.invokeMethod<void>('security');
            },
          ),
          for (final folder in _folders.entries.where((item) => item.value.startsWith('Gallery only • ')))
            ListTile(
              leading: const Icon(Icons.lock_open),
              title: Text(folder.value.substring('Gallery only • '.length)),
              onTap: () async {
                final primary = await ManualFolders._channel.invokeMethod<String>('root');
                final path = primary == null ? null : ManualFolders._path(folder.key, primary);
                if (path != null) await ManualFolders.openAlbum(path);
              },
            ),
        ],
      ],
    );
  }
}
