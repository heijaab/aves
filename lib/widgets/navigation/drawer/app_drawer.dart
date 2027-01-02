import 'package:aves/model/filters/container/album_group.dart';
import 'package:aves/model/filters/covered/stored_album.dart';
import 'package:aves/model/filters/trash.dart';
import 'package:aves/model/settings/settings.dart';
import 'package:aves/model/source/album.dart';
import 'package:aves/model/source/collection_lens.dart';
import 'package:aves/model/source/collection_source.dart';
import 'package:aves/model/source/location/country.dart';
import 'package:aves/model/source/location/place.dart';
import 'package:aves/model/source/tag.dart';
import 'package:aves/services/common/services.dart';
import 'package:aves/theme/durations.dart';
import 'package:aves/utils/android_file_utils.dart';
import 'package:aves/utils/file_utils.dart';
import 'package:aves/widgets/about/about_mobile_page.dart';
import 'package:aves/widgets/about/about_page.dart';
import 'package:aves/widgets/h_share.dart';
import 'package:aves/widgets/manual_folders.dart';
import 'package:aves/widgets/collection/collection_page.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/common/extensions/media_query.dart';
import 'package:aves/widgets/debug/app_debug_page.dart';
import 'package:aves/widgets/explorer/page.dart';
import 'package:aves/widgets/filter_grids/albums_page.dart';
import 'package:aves/widgets/filter_grids/countries_page.dart';
import 'package:aves/widgets/filter_grids/places_page.dart';
import 'package:aves/widgets/filter_grids/tags_page.dart';
import 'package:aves/widgets/home/home_page.dart';
import 'package:aves/widgets/navigation/drawer/collection_nav_tile.dart';
import 'package:aves/widgets/navigation/drawer/drawer_icons.dart';
import 'package:aves/widgets/navigation/drawer/page_nav_tile.dart';
import 'package:aves/widgets/navigation/drawer/tile.dart';
import 'package:aves/widgets/navigation/duotone.dart';
import 'package:aves/widgets/navigation/nav_item.dart';
import 'package:aves/widgets/settings/settings_page.dart';
import 'package:aves_model/aves_model.dart';
import 'package:aves_utils/aves_utils.dart';
import 'package:collection/collection.dart';
import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class const AppDrawer({
  super.key,
  final CollectionLens? currentCollection,
  final String? currentExplorerPath,
}) extends StatefulWidget {
  // collection loaded in the `CollectionPage`, if any
  // current path loaded in the `ExplorerPage`, if any
  @override
  State<AppDrawer> createState() => _AppDrawerState();

  static List<AlbumBaseFilter> _getDefaultAlbums(BuildContext context) {
    final source = context.read<CollectionSource>();
    final specialAlbums = source.rawAlbums.where((album) {
      final type = androidFileUtils.getAlbumType(album);
      return [AlbumType.camera, AlbumType.download, AlbumType.screenshots].contains(type);
    }).toList()..sort(source.compareAlbumsByName);
    return specialAlbums.map((v) => StoredAlbumFilter(v, source.getStoredAlbumDisplayName(context, v))).toList();
  }

  static List<AlbumBaseFilter>? _getCustomAlbums(BuildContext context) {
    final source = context.read<CollectionSource>();
    return settings.drawerAlbumBookmarks?.map((v) {
      if (v is StoredAlbumFilter) {
        final album = v.album;
        return StoredAlbumFilter(album, source.getStoredAlbumDisplayName(context, album));
      }
      return v;
    }).toList();
  }

  static List<AlbumBaseFilter> effectiveAlbumBookmarks(BuildContext context) {
    return _getCustomAlbums(context) ?? _getDefaultAlbums(context);
  }
}

class _AppDrawerState extends State<AppDrawer> with WidgetsBindingObserver {
  // using the default controller conflicts
  // with bottom nav bar primary scroll monitoring
  final ScrollController _scrollController = ScrollController();
  late Future<List<Object>> _profileSwitchFuture;
  bool _profileSwitchPermissionRequested = false;

  CollectionLens? get currentCollection => widget.currentCollection;

  @override
  void initState() {
    super.initState();
    _initProfileSwitchFuture();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _scrollController.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == .resumed && _profileSwitchPermissionRequested) {
      _profileSwitchPermissionRequested = false;
      _initProfileSwitchFuture();
      setState(() {});
    }
  }

  void _initProfileSwitchFuture() {
    _profileSwitchFuture = Future.wait([
      appProfileService.canRequestInteractAcrossProfiles(),
      appProfileService.canInteractAcrossProfiles(),
      appProfileService.getProfileSwitchingLabel(),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    final drawerItems = <Widget>[
      _buildHeader(context),
      _buildHomeLink(),
      const ManualFolders(),
      ..._buildTypeLinks(),
      _buildAlbumLinks(context),
      ..._buildPageLinks(context),
      if (settings.enableBin) ...[
        const Divider(indent: 8, endIndent: 8, height: 20),
        binTile(context),
      ],
      ListTile(
        leading: DrawerArtwork.info,
        title: const Text('Legal notices'),
        onTap: () {
          final navigator = Navigator.of(context);
          navigator.pop();
          navigator.push(MaterialPageRoute<void>(builder: (_) => const NoticesPage()));
        },
      ),
      if (!kReleaseMode) ...[
        const Divider(indent: 8, endIndent: 8, height: 20),
        debugTile,
      ],
    ];

    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Drawer(
      backgroundColor: colors.surface,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadiusDirectional.horizontal(end: Radius.circular(24)),
      ),
      child: ListTileTheme(
        data: ListTileTheme.of(context).copyWith(
          shape: const StadiumBorder(),
          selectedColor: colors.onPrimaryContainer,
          selectedTileColor: colors.primaryContainer,
          contentPadding: const EdgeInsetsDirectional.only(start: 12, end: 16),
          minLeadingWidth: 28,
          horizontalTitleGap: 16,
          titleTextStyle: theme.textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w600),
          visualDensity: VisualDensity.comfortable,
        ),
        child: Selector<MediaQueryData, double>(
          selector: (context, mq) => mq.safeBottomPadding,
          builder: (context, safeBottomPadding, child) {
            final textScaler = MediaQuery.textScalerOf(context);
            final iconTheme = IconTheme.of(context);
            return SingleChildScrollView(
              controller: _scrollController,
              // key is expected by test driver
              key: const Key('drawer-scrollview'),
              padding: EdgeInsets.fromLTRB(8, 0, 8, safeBottomPadding + 8),
              child: IconTheme(
                data: iconTheme.copyWith(
                  size: textScaler.scale(iconTheme.size!),
                ),
                child: Column(
                  children: drawerItems,
                ),
              ),
            );
          },
        ),
      ),
    );
  }

  Widget _buildHeader(BuildContext context) {
    final l10n = context.l10n;
    const appName = 'H Gallery';

    Future<void> goTo(String routeName, WidgetBuilder pageBuilder) async {
      Navigator.maybeOf(context)?.pop();
      await Future.pause(ADurations.drawerTransitionLoose);
      await Navigator.maybeOf(context)?.push(
        MaterialPageRoute(
          settings: RouteSettings(name: routeName),
          builder: pageBuilder,
        ),
      );
    }

    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final shortcutStyle = FilledButton.styleFrom(
      foregroundColor: colors.onSurface,
      backgroundColor: colors.surfaceContainerHighest,
      minimumSize: const Size(0, 36),
      padding: const EdgeInsets.symmetric(horizontal: 10),
      textStyle: theme.textTheme.labelLarge?.copyWith(fontSize: 13, fontWeight: FontWeight.w600),
    );

    Widget shortcut(Key key, Widget icon, String label, VoidCallback action) => FilledButton(
      key: key,
      style: shortcutStyle,
      onPressed: action,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          icon,
          const SizedBox(width: 5),
          Flexible(child: Text(label, textAlign: TextAlign.center)),
        ],
      ),
    );

    return SafeArea(
      bottom: false,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(4, 16, 4, 4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Image.asset('assets/h_gallery.webp', width: 44, height: 44, excludeFromSemantics: true),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    appName,
                    style: theme.textTheme.headlineMedium?.copyWith(color: colors.onSurface, fontWeight: FontWeight.w700),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 4,
              children: [
                shortcut(
                  const Key('drawer-h-share-button'),
                  Icon(Icons.wifi_tethering, color: colors.onSurfaceVariant, size: 21),
                  'H Share',
                  () {
                    Navigator.of(context).pop();
                    HShare.open();
                  },
                ),
                shortcut(
                  const Key('drawer-about-button'),
                  const Icon(Icons.info_outline_rounded, color: Color(0xff1879ff), size: 20),
                  l10n.drawerAboutButton,
                  () => goTo(AboutPage.routeName, (_) => const AboutPage()),
                ),
                shortcut(
                  const Key('drawer-settings-button'),
                  const DuotoneIcon(GalleryGlyph.settings, size: 20),
                  l10n.drawerSettingsButton,
                  () => goTo(SettingsPage.routeName, (_) => const SettingsPage()),
                ),
              ],
            ),
            FutureBuilder<List<Object>>(
              future: _profileSwitchFuture,
              builder: (context, snapshot) {
                final flags = snapshot.data;
                if (flags == null) return const SizedBox();

                final canRequestInteractAcrossProfiles = flags[0] as bool;
                final canSwitchProfile = flags[1] as bool;
                final profileSwitchingLabel = flags[2] as String;
                if ((!canRequestInteractAcrossProfiles && !canSwitchProfile) || profileSwitchingLabel.isEmpty) return const SizedBox();

                return OutlinedButton(
                  onPressed: () async {
                    if (canSwitchProfile) {
                      await appProfileService.switchProfile();
                    } else {
                      _profileSwitchPermissionRequested = await appProfileService.requestInteractAcrossProfiles();
                    }
                  },
                  child: Text(profileSwitchingLabel),
                );
              },
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildHomeLink() {
    // route name used for display purposes, no actual routing
    const displayRoute = HomePage.routeName;
    const leading = DrawerPageIcon(route: displayRoute);
    const title = DrawerPageTitle(route: displayRoute);

    switch (settings.homeNavItem.routeName) {
      case CollectionPage.routeName:
        final filters = settings.homeCustomCollection;
        if (filters.isNotEmpty) {
          return CollectionNavTile(
            leading: leading,
            title: title,
            filters: filters,
            isSelected: () => setEquals(currentCollection?.filters, filters),
          );
        }
      case ExplorerPage.routeName:
        final path = settings.homeCustomExplorerPath;
        if (path != null) {
          return PageNavTile(
            leading: leading,
            title: title,
            navItem: AvesNavItem(routeName: ExplorerPage.routeName, path: path),
            isSelected: () => widget.currentExplorerPath == path,
          );
        }
    }
    return const SizedBox();
  }

  List<Widget> _buildTypeLinks() {
    final hiddenFilters = settings.hiddenFilters;
    final typeBookmarks = settings.drawerTypeBookmarks;
    final currentFilters = currentCollection?.filters;
    final tiles = typeBookmarks
        .where((filter) => !hiddenFilters.contains(filter))
        .map(
          (filter) => CollectionNavTile(
            // key is expected by test driver
            key: Key('drawer-type-${filter?.key}'),
            leading: DrawerArtwork.filter(filter),
            title: DrawerFilterTitle(filter: filter),
            filters: {filter},
            isSelected: () {
              if (currentFilters == null || currentFilters.length > 1) return false;
              return currentFilters.firstOrNull == filter;
            },
          ),
        )
        .toList();
    return [
      if (tiles.isNotEmpty) const SizedBox(height: 8),
      ...tiles,
    ];
  }

  Widget _buildAlbumLinks(BuildContext context) {
    final source = context.read<CollectionSource>();
    final currentFilters = currentCollection?.filters;
    return StreamBuilder<AlbumsChangedEvent>(
      stream: source.eventBus.on<AlbumsChangedEvent>(),
      builder: (context, _) {
        final albums = AppDrawer.effectiveAlbumBookmarks(context);
        if (albums.isEmpty) return const SizedBox();
        return Column(
          children: [
            const Divider(indent: 8, endIndent: 8, height: 20),
            ...albums.map(
              (filter) => AlbumNavTile(
                filter: filter,
                isSelected: () {
                  if (currentFilters == null || currentFilters.length != 1) return false;
                  return currentFilters.firstOrNull == filter;
                },
              ),
            ),
          ],
        );
      },
    );
  }

  List<Widget> _buildPageLinks(BuildContext context) {
    final pageBookmarks = settings.drawerPageBookmarks;
    if (pageBookmarks.isEmpty) return [];

    final source = context.read<CollectionSource>();
    final itemCountFormatter = settings.avesLocale.decimalNumberFormat();
    return [
      const Divider(indent: 8, endIndent: 8, height: 20),
      ...pageBookmarks.map((route) {
        Widget? trailing;
        switch (route) {
          case AlbumListPage.routeName:
            trailing = StreamBuilder<AlbumsChangedEvent>(
              stream: source.eventBus.on<AlbumsChangedEvent>(),
              builder: (context, _) => Text(itemCountFormatter.format(source.rawAlbums.length)),
            );
          case CountryListPage.routeName:
            trailing = StreamBuilder<CountriesChangedEvent>(
              stream: source.eventBus.on<CountriesChangedEvent>(),
              builder: (context, _) => Text(itemCountFormatter.format(source.sortedCountries.length)),
            );
          case PlaceListPage.routeName:
            trailing = StreamBuilder<PlacesChangedEvent>(
              stream: source.eventBus.on<PlacesChangedEvent>(),
              builder: (context, _) => Text(itemCountFormatter.format(source.sortedPlaces.length)),
            );
          case TagListPage.routeName:
            trailing = StreamBuilder<TagsChangedEvent>(
              stream: source.eventBus.on<TagsChangedEvent>(),
              builder: (context, _) => Text(itemCountFormatter.format(source.sortedTags.length)),
            );
        }

        return PageNavTile(
          // key is expected by test driver
          key: Key('drawer-page-$route'),
          leading: DrawerArtwork.page(route),
          trailing: trailing,
          navItem: AvesNavItem(routeName: route),
        );
      }),
    ];
  }

  Widget binTile(BuildContext context) {
    final source = context.read<CollectionSource>();
    final trashSize = source.trashedEntries.map((entry) => entry.sizeBytes).sum;

    const filter = TrashFilter.instance;
    return CollectionNavTile(
      leading: DrawerArtwork.filter(filter),
      title: const DrawerFilterTitle(filter: filter),
      trailing: Text(formatFileSize(settings.avesLocale, trashSize, round: 0)),
      filters: {filter},
      isSelected: () => currentCollection?.filters.contains(filter) ?? false,
    );
  }

  Widget get debugTile => const PageNavTile(
    // key is expected by test driver
    key: Key('drawer-debug'),
    navItem: AvesNavItem(routeName: AppDebugPage.routeName),
  );
}
