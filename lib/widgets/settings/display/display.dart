import 'package:aves/model/settings/modules/display.dart';
import 'package:aves/model/settings/gallery_theme.dart';
import 'package:aves/widgets/filter_grids/albums_page.dart';
import 'dart:async';

import 'package:aves/model/device.dart';
import 'package:aves/model/settings/settings.dart';
import 'package:aves/theme/colors.dart';
import 'package:aves/theme/icons.dart';
import 'package:aves/view/view.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/dialogs/aves_confirmation_dialog.dart';
import 'package:aves/widgets/settings/common/tile_leading.dart';
import 'package:aves/widgets/settings/common/tiles/single_selection.dart';
import 'package:aves/widgets/settings/common/tiles/switch_list.dart';
import 'package:aves/widgets/settings/privacy/privacy.dart';
import 'package:aves/widgets/settings/settings_definition.dart';
import 'package:aves_model/aves_model.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class DisplaySection extends SettingsSection {
  @override
  String get key => 'display';

  @override
  Widget icon(BuildContext context) => SettingsTileLeading(
    icon: AIcons.display,
    color: context.select<AvesColorsData, Color>((v) => v.display),
  );

  @override
  String title(BuildContext context) => context.l10n.settingsDisplaySectionTitle;

  @override
  Future<List<SettingsTile>> tiles(BuildContext context) => Future.value([
    if (!settings.useTvLayout) SettingsTileDisplayThemeBrightness(),
    GalleryPaletteTile(),
    SettingsTileDisplayThemeColorMode(),
    if (device.isDynamicColorAvailable) SettingsTileDisplayEnableDynamicColor(),
    SettingsTileDisplayEnableBlurEffect(),
    if (!settings.useTvLayout) SettingsTileDisplayMaxBrightness(),
    if (!settings.useTvLayout) SettingsTileDisplayRefreshRateMode(),
    if (!device.isTelevision) SettingsTileDisplayForceTvLayout(),
  ]);
}

class SettingsTileDisplayThemeBrightness extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.themeBrightnessKey];

  @override
  String title(BuildContext context) => context.l10n.settingsThemeBrightnessTile;

  @override
  Widget build(BuildContext context) => SettingsSelectionListTile<AvesThemeBrightness>(
    values: AvesThemeBrightness.values,
    getName: (context, v) => v.getName(context),
    selector: (context, s) => s.themeBrightness,
    onSelection: (v) => settings.themeBrightness = v,
    tileTitle: title,
    dialogTitle: context.l10n.settingsThemeBrightnessDialogTitle,
  );
}

class SettingsTileDisplayThemeColorMode extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.themeColorModeKey];

  @override
  String title(BuildContext context) => context.l10n.settingsThemeColorHighlights;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.themeColorMode == AvesThemeColorMode.polychrome,
    onChanged: (v) => settings.themeColorMode = v ? AvesThemeColorMode.polychrome : AvesThemeColorMode.monochrome,
    title: title,
  );
}

class SettingsTileDisplayEnableDynamicColor extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.enableDynamicColorKey];

  @override
  String title(BuildContext context) => context.l10n.settingsThemeEnableDynamicColor;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.enableDynamicColor,
    onChanged: (v) => settings.enableDynamicColor = v,
    title: title,
  );
}

class SettingsTileDisplayEnableBlurEffect extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.enableBlurEffectKey];

  @override
  String title(BuildContext context) => context.l10n.settingsViewerEnableOverlayBlurEffect;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.enableBlurEffect,
    onChanged: (v) => settings.enableBlurEffect = v,
    title: title,
  );
}

class SettingsTileDisplayMaxBrightness extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.maxBrightnessKey];

  @override
  String title(BuildContext context) => context.l10n.settingsViewerMaximumBrightness;

  @override
  Widget build(BuildContext context) => SettingsSelectionListTile<MaxBrightness>(
    values: MaxBrightness.values,
    getName: (context, v) => v.getName(context),
    selector: (context, s) => s.maxBrightness,
    onSelection: (v) => settings.maxBrightness = v,
    tileTitle: title,
  );
}

class SettingsTileDisplayRefreshRateMode extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.displayRefreshRateModeKey];

  @override
  String title(BuildContext context) => context.l10n.settingsDisplayRefreshRateModeTile;

  @override
  Widget build(BuildContext context) => SettingsSelectionListTile<DisplayRefreshRateMode>(
    values: DisplayRefreshRateMode.values,
    getName: (context, v) => v.getName(context),
    selector: (context, s) => s.displayRefreshRateMode,
    onSelection: (v) => settings.displayRefreshRateMode = v,
    tileTitle: title,
    dialogTitle: context.l10n.settingsDisplayRefreshRateModeDialogTitle,
  );
}

class SettingsTileDisplayForceTvLayout extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.forceTvLayoutKey];

  @override
  String title(BuildContext context) => context.l10n.settingsDisplayUseTvInterface;

  @override
  Widget build(BuildContext context) => SettingsSwitchListTile(
    selector: (context, s) => s.forceTvLayout,
    onChanged: (v) async {
      if (v) {
        final l10n = context.l10n;
        if (!await showConfirmationDialog(
          context: context,
          message: [
            l10n.settingsModificationWarningDialogMessage,
            l10n.genericDangerWarningDialogMessage,
          ].join('\n\n'),
          ok: l10n.applyButtonLabel,
        )) {
          return;
        }
      }

      if (v && !(await SettingsTilePrivacyEnableBin.setBinUsage(context, false))) return;

      settings.forceTvLayout = v;
    },
    title: title,
  );
}

class GalleryPaletteTile extends SettingsTile {
  @override
  List<String> get settingKeys => [SettingKeys.galleryAccentKey, SettingKeys.enableDynamicColorKey];

  @override
  String title(BuildContext context) => 'Gallery theme';

  @override
  Widget build(BuildContext context) {
    final selected = context.select<Settings, String>((s) => s.enableDynamicColor && device.isDynamicColorAvailable ? '' : s.galleryAccent);
    Widget option(String name, GalleryThemePreset? preset) {
      final accent = Color(preset?.accent ?? DisplaySettings.accents[name] ?? 0xff536dfe);
      final surface = Color(preset?.surface ?? 0xfff5f5f5);
      return ListTile(
        leading: Container(
          width: 46,
          height: 40,
          decoration: BoxDecoration(
            color: surface,
            borderRadius: BorderRadius.circular(10),
            border: Border.all(color: accent),
          ),
          child: Icon(Icons.photo_library_outlined, color: accent, size: 24),
        ),
        title: Text(name),
        trailing: Icon(name == selected ? Icons.check_circle : Icons.radio_button_unchecked, color: name == selected ? Theme.of(context).colorScheme.primary : null),
        onTap: () => Navigator.of(context, rootNavigator: true).pop(name),
      );
    }

    return ListTile(
      title: Text(title(context)),
      subtitle: Text(selected.isEmpty ? 'System colours' : selected),
      leading: const Icon(Icons.palette_outlined),
      onTap: () async {
        final name = await showDialog<String>(
          context: context,
          builder: (dialogContext) => SimpleDialog(
            title: const Text('Gallery theme'),
            children: [
              const Padding(padding: EdgeInsets.fromLTRB(24, 12, 24, 4), child: Text('Modern designs', style: TextStyle(fontWeight: FontWeight.bold))),
              for (final entry in GalleryThemePreset.modern.entries) option(entry.key, entry.value),
              const Divider(),
              const Padding(padding: EdgeInsets.fromLTRB(24, 12, 24, 4), child: Text('Colour themes', style: TextStyle(fontWeight: FontWeight.bold))),
              for (final entry in GalleryThemePreset.palettes.entries) option(entry.key, entry.value),
              const Divider(),
              const Padding(padding: EdgeInsets.fromLTRB(24, 12, 24, 4), child: Text('Original colours', style: TextStyle(fontWeight: FontWeight.bold))),
              for (final name in DisplaySettings.accents.keys.where((name) => GalleryThemePreset.fromName(name) == null)) option(name, null),
              if (device.isDynamicColorAvailable)
                ListTile(title: const Text('System colours'), onTap: () => Navigator.of(dialogContext).pop('')),
            ],
          ),
        );
        if (name == null || !context.mounted) return;
        if (name.isEmpty) {
          settings.enableDynamicColor = true;
          return;
        }
        final preset = GalleryThemePreset.fromName(name);
        if (preset != null) {
          settings.themeBrightness = preset.brightness;
          settings.themeColorMode = name == 'Mono' ? AvesThemeColorMode.monochrome : AvesThemeColorMode.polychrome;
          settings.enableBlurEffect = preset.cardStyle == GalleryCardStyle.glass;
          settings.setTileLayout(AlbumListPage.routeName, preset.layout);
          final width = MediaQuery.sizeOf(context).width - MediaQuery.paddingOf(context).horizontal;
          final extent = preset.layout == TileLayout.list ? 96.0 : ((width - 4 - (preset.columns - 1) * 8) / preset.columns).clamp(60.0, 300.0).toDouble();
          settings.setTileExtent(AlbumListPage.routeName, extent);
        }
        settings.enableDynamicColor = false;
        settings.galleryAccent = name;
      },
    );
  }
}
