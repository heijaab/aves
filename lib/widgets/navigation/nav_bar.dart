import 'dart:ui';

import 'package:aves/model/settings/settings.dart';
import 'package:aves/model/settings/gallery_theme.dart';
import 'package:aves/widgets/collection/collection_page.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/filter_grids/albums_page.dart';
import 'package:aves/widgets/h_share.dart';
import 'package:aves/widgets/settings/settings_page.dart';
import 'package:aves/model/source/collection_lens.dart';
import 'package:aves/theme/durations.dart';
import 'package:aves/theme/icons.dart';
import 'package:aves/widgets/navigation/duotone.dart';
import 'package:aves/widgets/navigation/nav_item.dart';
import 'package:aves/widgets/navigation/nav_item_state.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

class const NavBarContent({
  super.key,
  // collection loaded in the `CollectionPage`, if any
  final CollectionLens? collection,
}) extends StatefulWidget {
  @override
  State<NavBarContent> createState() => _NavBarContentState();
}

class _NavBarContentState extends State<NavBarContent> with TickerProviderStateMixin {
  final Map<AvesNavItem, Animation<double>> _itemAnimations = {};
  final Set<AnimationController> _animationControllers = {};
  final Set<CurvedAnimation> _curvedAnimations = {};

  @override
  void initState() {
    super.initState();
    _registerWidget(widget);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _initItemAnimations(context);
  }

  @override
  void didUpdateWidget(covariant NavBarContent oldWidget) {
    super.didUpdateWidget(oldWidget);
    _unregisterWidget(oldWidget);
    _registerWidget(widget);
  }

  @override
  void dispose() {
    _unregisterWidget(widget);
    _disposeItemAnimations();
    super.dispose();
  }

  void _registerWidget(NavBarContent widget) {
    widget.collection?.filterChangeNotifier.addListener(_onCollectionFilterChanged);
  }

  void _unregisterWidget(NavBarContent widget) {
    widget.collection?.filterChangeNotifier.removeListener(_onCollectionFilterChanged);
  }

  @override
  Widget build(BuildContext context) {
    final preset = context.select<Settings, GalleryThemePreset?>((s) => s.galleryTheme);
    if (preset != null) return _buildGalleryBar(context);
    final items = context.select<Settings, List<AvesNavItem>>((v) => v.bottomNavigationActions);
    final routingInfo = context.watch<PageRoutingInfo>();

    return Row(
      children: items.map((navItem) {
        final animation = _itemAnimations[navItem]!;
        final stateTransition = routingInfo.getItemStateTransition(navItem);
        final previousState = stateTransition?.previousState ?? .none;
        final currentState = stateTransition?.currentState ?? .none;
        return Expanded(
          child: Tooltip(
            message: navItem.getText(context),
            preferBelow: false,
            child: InkResponse(
              onTap: () {
                routingInfo.userTargetItem = navItem;
                navItem.goTo(context);
              },
              child: Container(
                height: kMinInteractiveDimension,
                alignment: .center,
                child: AnimatedBuilder(
                  animation: animation,
                  builder: (context, child) {
                    final t = animation.value;
                    return IconTheme.merge(
                      data: IconThemeData.lerp(_toIconTheme(previousState), _toIconTheme(currentState), t),
                      child: Column(
                        mainAxisSize: .min,
                        children: [
                          Padding(
                            padding: EdgeInsets.only(bottom: lerpDouble(_toPadding(previousState), _toPadding(currentState), t)!),
                            child: navItem.getIcon(context),
                          ),
                          Icon(
                            AIcons.unselected,
                            size: lerpDouble(_toDotSize(previousState), _toDotSize(currentState), t),
                          ),
                        ],
                      ),
                    );
                  },
                ),
              ),
            ),
          ),
        );
      }).toList(),
    );
  }

  Widget _buildGalleryBar(BuildContext context) {
    final route = context.currentRouteName;
    final colors = Theme.of(context).colorScheme;
    final animate = context.select<Settings, bool>((s) => s.animate);

    Widget destination(String label, Widget icon, bool selected, VoidCallback onTap) {
      return Expanded(
        child: InkWell(
          borderRadius: BorderRadius.circular(18),
          onTap: onTap,
          child: Semantics(
            selected: selected,
            button: true,
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                AnimatedContainer(
                  duration: animate ? const Duration(milliseconds: 180) : Duration.zero,
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 2),
                  decoration: BoxDecoration(
                    color: selected ? colors.primaryContainer : Colors.transparent,
                    borderRadius: BorderRadius.circular(18),
                  ),
                  child: SizedBox.square(dimension: 24, child: Center(child: icon)),
                ),
                const SizedBox(height: 2),
                Flexible(
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Text(
                      label,
                      maxLines: 1,
                      style: TextStyle(fontSize: 12, height: 1.15, fontWeight: selected ? FontWeight.w700 : FontWeight.w600, color: selected ? colors.primary : colors.onSurfaceVariant),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      );
    }

    Widget page(String label, GalleryGlyph icon, AvesNavItem item) {
      final selected = route == item.routeName;
      return destination(
        label,
        DuotoneIcon(icon, size: 24),
        selected,
        () => item.goTo(context),
      );
    }

    return Row(
      children: [
        page('Photos', GalleryGlyph.photos, const AvesNavItem(routeName: CollectionPage.routeName)),
        page('Albums', GalleryGlyph.albums, const AvesNavItem(routeName: AlbumListPage.routeName)),
        destination('H Share', Icon(Icons.wifi_tethering, size: 21, color: colors.onSurfaceVariant), false, HShare.open),
        page('Settings', GalleryGlyph.settings, const AvesNavItem(routeName: SettingsPage.routeName)),
      ],
    );
  }

  void _initItemAnimations(BuildContext context) {
    final items = context.read<Settings>().bottomNavigationActions;
    final duration = context.read<DurationsData>().barContentAnimation;
    final durationMillis = duration.inMilliseconds;
    final routingInfo = context.read<PageRoutingInfo>();
    final now = DateTime.now();

    _disposeItemAnimations();
    _itemAnimations.addEntries(
      items.map((navItem) {
        Animation<double> animation;
        if (durationMillis > 0) {
          final state = routingInfo.getItemStateTransition(navItem);
          final double t = ((now.millisecondsSinceEpoch - (state?.time.millisecondsSinceEpoch ?? 0)) / durationMillis).clamp(0, 1);

          final animationController = AnimationController(
            duration: duration,
            vsync: this,
          )..forward(from: t);
          _animationControllers.add(animationController);

          final curvedAnimation = CurvedAnimation(
            parent: animationController,
            curve: Curves.easeInOutCubic,
          );
          _curvedAnimations.add(curvedAnimation);
          animation = curvedAnimation;
        } else {
          animation = kAlwaysCompleteAnimation;
        }
        return MapEntry(navItem, animation);
      }),
    );
  }

  void _disposeItemAnimations() {
    _curvedAnimations.forEach((v) => v.dispose());
    _curvedAnimations.clear();
    _animationControllers.forEach((v) => v.dispose());
    _animationControllers.clear();
  }

  IconThemeData _toIconTheme(NavItemState itemState) {
    final bottomTheme = BottomNavigationBarTheme.of(context);
    final selectedIconTheme = bottomTheme.selectedIconTheme!;
    final unselectedIconTheme = bottomTheme.unselectedIconTheme!;

    switch (itemState) {
      case NavItemState.none:
        return unselectedIconTheme;
      case NavItemState.partial:
        return unselectedIconTheme.copyWith(
          color: selectedIconTheme.color,
        );
      case NavItemState.full:
        return selectedIconTheme;
    }
  }

  double _toPadding(NavItemState itemState) {
    switch (itemState) {
      case NavItemState.none:
        return 0;
      case NavItemState.partial:
      case NavItemState.full:
        return 2;
    }
  }

  double _toDotSize(NavItemState itemState) {
    switch (itemState) {
      case NavItemState.none:
        return 0;
      case NavItemState.partial:
      case NavItemState.full:
        return 8;
    }
  }

  void _onCollectionFilterChanged() => setState(() {});
}
