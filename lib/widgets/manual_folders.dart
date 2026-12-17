import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

class const ManualFolders({super.key, final bool compact = false}) extends StatefulWidget {
  static Set<String> _incomplete = {};
  static bool needsCheck(String path) => _incomplete.contains(path);

  static final albums = ValueNotifier<Set<String>>({});
  static const _channel = MethodChannel('hgallery/folders');

  static Future<void> openAlbum(String path) => _channel.invokeMethod<void>('album', path);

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
    _refresh();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _refresh();
  }

  Future<void> _refresh() async {
    try {
      final primary = await ManualFolders._channel.invokeMethod<String>('root');
      if (primary == null) return;
      final folders = await ManualFolders._channel.invokeMapMethod<String, String>('list');
      if (mounted && folders != null) {
        ManualFolders._incomplete = folders.entries
            .where((item) => RegExp(r'^(Mixed|Processing|Check folder) • ').hasMatch(item.value))
            .map((item) => ManualFolders._path(item.key, primary))
            .nonNulls
            .toSet();
        ManualFolders.albums.value = folders.keys.map((uri) => ManualFolders._path(uri, primary)).nonNulls.toSet();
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
        ListTile(
          leading: const Icon(Icons.folder_special_outlined),
          title: const Text('Folder lock'),
          subtitle: const Text('Fast Lock, encrypt or restore a folder'),
          onTap: _open,
        ),
        for (final folder in _folders.entries)
          ListTile(
            leading: Icon(folder.value.startsWith('Unlocked • ') ? Icons.lock_open : Icons.lock_outline),
            title: Text(folder.value),
            onTap: () => _open(folder.key),
          ),
      ],
    );
  }
}
