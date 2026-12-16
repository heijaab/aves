import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

class const ManualFolders({super.key, final bool compact = false}) extends StatefulWidget {
  @override
  State<ManualFolders> createState() => _ManualFoldersState();
}

class _ManualFoldersState extends State<ManualFolders> with WidgetsBindingObserver {
  static const _channel = MethodChannel('hgallery/folders');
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
      final folders = await _channel.invokeMapMethod<String, String>('list');
      if (mounted && folders != null) setState(() => _folders = folders);
    } on MissingPluginException {
      return;
    }
  }

  Future<void> _open([String? uri]) async {
    await _channel.invokeMethod<void>('open', uri);
  }

  @override
  Widget build(BuildContext context) {
    if (widget.compact) {
      if (_folders.isEmpty) return const SizedBox.shrink();
      return Material(
        child: SafeArea(bottom: false, child: SizedBox(
          height: 52,
          child: ListView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 12),
            children: [
              for (final folder in _folders.entries)
                Padding(
                  padding: const EdgeInsetsDirectional.only(end: 8),
                  child: ActionChip(
                    avatar: const Icon(Icons.lock_outline),
                    label: Text(folder.value),
                    onPressed: () => _open(folder.key),
                  ),
                ),
            ],
          ),
        )),
      );
    }
    return Column(
      mainAxisSize: .min,
      children: [
        ListTile(
          leading: const Icon(Icons.folder_special_outlined),
          title: const Text('Folder lock'),
          subtitle: const Text('Encrypt or recover a folder'),
          onTap: () => _open(),
        ),
        for (final folder in _folders.entries)
          ListTile(
            leading: const Icon(Icons.lock_outline),
            title: Text(folder.value),
            onTap: () => _open(folder.key),
          ),
      ],
    );
  }
}
