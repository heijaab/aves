import 'dart:async';

import 'package:aves/model/settings/settings.dart';
import 'package:aves/model/source/collection_source.dart';
import 'package:aves/model/vaults/vaults.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves/theme/colors.dart';
import 'package:aves/theme/icons.dart';
import 'package:aves/widgets/collection/entry_set_action_delegate.dart';
import 'package:aves/widgets/manual_folders.dart';
import 'package:aves/widgets/common/action_mixins/permission_aware.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/dialogs/aves_confirmation_dialog.dart';
import 'package:aves/widgets/dialogs/aves_dialog.dart';
import 'package:aves/widgets/settings/common/tile_leading.dart';
import 'package:aves/widgets/settings/common/tiles/sub_page.dart';
import 'package:aves/widgets/settings/common/tiles/switch_list.dart';
import 'package:aves/widgets/settings/privacy/access_grants_page.dart';
import 'package:aves/widgets/settings/privacy/hidden_items_page.dart';
import 'package:aves/widgets/settings/privacy/permissions/permissions_tile.dart';
import 'package:aves/widgets/settings/settings_definition.dart';
import 'package:aves_model/aves_model.dart';
import 'package:flutter/services.dart' show MethodChannel;
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class PrivacySection extends SettingsSection {
  @override
  String get key => 'privacy';

  @override
  Widget icon(BuildContext context) => SettingsTileLeading(
    icon: AIcons.privacy,
    color: context.select<AvesColorsData, Color>((v) => v.privacy),
  );

  @override
  String title(BuildContext context) => context.l10n.settingsPrivacySectionTitle;

  @override
  Future<List<SettingsTile>> tiles(BuildContext context) async {
    return [
      SettingsTilePermissions(),
      SettingsTileFolderSecurity(),
      SettingsTileFolderEncryption(),
      SettingsTileFindAlbum(),
      SettingsTileQuickLock(),
      SettingsTileVisibleFolders(),
      SettingsTilePrivacyHiddenItems(),
      if (!settings.useTvLayout) SettingsTilePrivacyStorageAccess(),
      if (!settings.useTvLayout) SettingsTilePrivacyEnableBin(),
      SettingsTilePrivacySaveSearchHistory(),
      if (!settings.useTvLayout) SettingsTilePrivacyAutoExportSettings(),
    ];
  }
}

class SettingsTilePrivacyAutoExportSettings extends SettingsTile with PermissionAwareMixin {
  @override
  List<String> get settingKeys => [SettingKeys.autoExportPathKey];

  @override
  String title(BuildContext context) => context.l10n.settingsAutoExportSettings;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.autoExportPath != null,
    onChanged: (v) async {
      if (v) {
        if (!await checkSystemFilePickerEnabled(context)) return;

        final dirPath = await storagePermissionService.requestSafAnyDirectoryAccess();
        if (dirPath == null) return;

        settings.autoExportPath = dirPath;
      } else {
        settings.autoExportPath = null;
      }
    },
    title: title,
    subtitle: (_) => settings.autoExportPath,
  );
}

class SettingsTilePrivacySaveSearchHistory extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.saveSearchHistoryKey];

  @override
  String title(BuildContext context) => context.l10n.settingsSaveSearchHistory;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.saveSearchHistory,
    onChanged: (v) {
      settings.saveSearchHistory = v;
      if (!v) {
        settings.searchHistory = [];
      }
    },
    title: title,
  );
}

class SettingsTilePrivacyEnableBin extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.enableBinKey];

  @override
  String title(BuildContext context) => context.l10n.settingsEnableBin;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.enableBin,
    onChanged: (v) => setBinUsage(context, v),
    title: title,
    subtitle: (context) => context.l10n.settingsEnableBinSubtitle,
  );

  static Future<bool> setBinUsage(BuildContext context, bool enabled) async {
    final l10n = context.l10n;
    if (!enabled) {
      if (vaults.all.any((v) => v.useBin)) {
        await showWarningDialog(
          context: context,
          message: l10n.vaultBinUsageDialogMessage,
        );
        return false;
      }

      final source = context.read<CollectionSource>();
      final trashedEntries = source.trashedEntries;
      if (trashedEntries.isNotEmpty) {
        if (!await showConfirmationDialog(
          context: context,
          message: l10n.settingsDisablingBinWarningDialogMessage,
          ok: l10n.applyButtonLabel,
        )) {
          return false;
        }

        // delete forever trashed items
        await EntrySetActionDelegate().doDelete(
          context: context,
          entries: trashedEntries,
          enableBin: false,
        );

        // in case of failure or cancellation
        if (source.trashedEntries.isNotEmpty) return false;
      }

      settings.searchHistory = [];
    }

    settings.enableBin = enabled;
    return true;
  }
}

class SettingsTilePrivacyHiddenItems extends SettingsTile {
  @override
  List<String> get settingKeys => HiddenItemsPage.settingKeys;

  @override
  String title(BuildContext context) => context.l10n.settingsHiddenItemsTile;

  @override
  Widget build(BuildContext context) => SettingsSubPageTile(
    title: title,
    routeName: HiddenItemsPage.routeName,
    builder: (context) => const HiddenItemsPage(),
  );
}

class SettingsTilePrivacyStorageAccess extends SettingsTile {
  @override
  List<String> get settingKeys => []; // no editable settings

  @override
  String title(BuildContext context) => context.l10n.settingsStorageAccessTile;

  @override
  Widget build(BuildContext context) => SettingsSubPageTile(
    title: title,
    routeName: StorageAccessPage.routeName,
    builder: (context) => const StorageAccessPage(),
  );
}

class SettingsTileVisibleFolders extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.visibleFoldersKey];

  @override
  String title(BuildContext context) => 'Folder visibility';

  @override
  Widget build(BuildContext context) => SettingsSubPageTile(
    title: title,
    routeName: '/settings/visible-folders',
    builder: (context) => const _FolderPage(),
  );
}

class _FolderPage extends StatefulWidget {
  const new();

  @override
  State<_FolderPage> createState() => _FolderPageState();
}

class _FolderPageState extends State<_FolderPage> with PermissionAwareMixin {
  Set<String>? _available;
  bool _picking = false;

  @override
  void initState() {
    super.initState();
    vaults.lockStateChangeNotifier.addListener(_refreshFolders);
  }

  @override
  void dispose() {
    vaults.lockStateChangeNotifier.removeListener(_refreshFolders);
    super.dispose();
  }

  void _refreshFolders() => setState(() => _available = null);

  Future<void> _addFolder() async {
    if (_picking) return;
    setState(() => _picking = true);
    try {
      if (!await checkSystemFilePickerEnabled(context) || !mounted) return;
      final dir = await storagePermissionService.requestSafAnyDirectoryAccess();
      if (!mounted || dir == null || dir.isEmpty) return;
      final path = dir.endsWith('/') ? dir.substring(0, dir.length - 1) : dir;
      if (path.isEmpty || vaults.isLocked(path)) return;
      final added = _selected.add(path);
      setState(() => _enabled = true);
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(
        content: Text(added ? 'Folder selected. Tap Save to apply.' : 'Folder already selected.'),
      ));
    } finally {
      if (mounted) setState(() => _picking = false);
    }
  }

  final _selected = settings.visibleFolders ?? <String>{};
  bool _enabled = settings.visibleFolders != null;

  @override
  Widget build(BuildContext context) {
    final source = context.read<CollectionSource>();
    final paths = <String>{
      ..._selected.where((path) => !vaults.isLocked(path)),
      if (_enabled) ...(_available ??= source.selectableFolders),
    }.toList()..sort();
    return Scaffold(
      appBar: AppBar(
        title: const Text('Folder visibility'),
        actions: [
          TextButton(
            onPressed: () {
              settings.visibleFolders = _enabled ? _selected : null;
              Navigator.of(context).pop();
            },
            child: const Text('Save'),
          ),
        ],
      ),
      body: Column(
        children: [
          SwitchListTile(
            title: const Text('Show selected folders only'),
            subtitle: Text(_enabled ? '${_selected.length} selected. Choose subfolders separately.' : 'Show all visible folders'),
            value: _enabled,
            onChanged: (value) => setState(() => _enabled = value),
          ),
          ListTile(
            leading: const Icon(Icons.create_new_folder_outlined),
            title: const Text('Add folder'),
            subtitle: const Text('Choose a local folder. Only media indexed by Android will appear.'),
            onTap: _picking ? null : _addFolder,
          ),
          if (_enabled)
            Expanded(
              child: ListView.builder(
                itemCount: paths.length,
                itemBuilder: (context, index) {
                  final path = paths[index];
                  return CheckboxListTile(
                    title: Text(path.split('/').last),
                    subtitle: Text(path),
                    value: _selected.contains(path),
                    onChanged: (checked) => setState(() {
                      if (checked == true) {
                        _selected.add(path);
                      } else {
                        _selected.remove(path);
                      }
                    }),
                  );
                },
              ),
            ),
        ],
      ),
    );
  }
}

class SettingsTileFolderSecurity extends SettingsTile {
  @override
  List<String> get settingKeys => ['hGalleryFolderSecurity'];

  @override
  String title(BuildContext context) => 'Folder PIN & fingerprint';

  @override
  Widget build(BuildContext context) => ListTile(
    leading: const Icon(Icons.fingerprint),
    title: Text(title(context)),
    subtitle: const Text('Set your gallery PIN and enable fingerprint for locking and unlocking'),
    onTap: () async {
      await const MethodChannel('hgallery/folders').invokeMethod<void>('security');
    },
  );
}

class SettingsTileFolderEncryption extends SettingsTile {
  @override
  List<String> get settingKeys => ['hGalleryFolderEncryption'];

  @override
  String title(BuildContext context) => 'Folder encryption';

  @override
  Widget build(BuildContext context) => ListTile(
    leading: const Icon(Icons.security),
    title: Text(title(context)),
    subtitle: const Text('Encrypt or decrypt files with AES'),
    onTap: () async {
      await const MethodChannel('hgallery/folders').invokeMethod<void>('open');
    },
  );
}

class SettingsTileFindAlbum extends SettingsTile {
  @override
  List<String> get settingKeys => ['hGalleryFindAlbum'];

  @override
  String title(BuildContext context) => 'Find missing album';

  @override
  Widget build(BuildContext context) => ListTile(
    leading: const Icon(Icons.folder_open),
    title: Text(title(context)),
    subtitle: const Text('Choose an unlocked folder to view and rescan its photos and videos'),
    onTap: ManualFolders.findAlbum,
  );
}

class SettingsTileQuickLock extends SettingsTile {
  @override
  List<String> get settingKeys => ['hGalleryQuickLock'];

  @override
  String title(BuildContext context) => 'Quick lock';

  @override
  Widget build(BuildContext context) => ListTile(
    leading: const Icon(Icons.lock_outline),
    title: Text(title(context)),
    subtitle: const Text('H Gallery only. Other apps can still view files. Tap a locked album to unlock.'),
    onTap: () async {
      await const MethodChannel('hgallery/folders').invokeMethod<void>('security');
    },
  );
}
