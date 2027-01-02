import 'dart:math' show pi;

import 'package:aves/model/covers.dart';
import 'package:aves/model/filters/covered/stored_album.dart';
import 'package:aves/model/filters/filters.dart';
import 'package:aves/model/filters/recent.dart';
import 'package:aves/model/filters/trash.dart';
import 'package:aves/widgets/explorer/page.dart';
import 'package:aves/widgets/filter_grids/albums_page.dart';
import 'package:aves/widgets/filter_grids/countries_page.dart';
import 'package:aves/widgets/filter_grids/places_page.dart';
import 'package:aves/widgets/filter_grids/tags_page.dart';
import 'package:aves/widgets/navigation/drawer/tile.dart';
import 'package:aves/widgets/navigation/duotone.dart';
import 'package:material_ui/material_ui.dart';

// Keep the drawer styles local: the rail and bookmark editor use their own icons.
class DrawerArtwork {
  static const info = Icon(Icons.info_rounded, color: Color(0xff1879ff), size: 24);

  static Widget page(String route) => switch (route) {
    AlbumListPage.routeName => const DuotoneIcon(GalleryGlyph.albums),
    CountryListPage.routeName => const _LayeredIcon(Icons.public_rounded, Color(0xff087cec), Icons.circle, Color(0xff46e8b8), underlay: true),
    PlaceListPage.routeName => const Icon(Icons.place_rounded, color: Color(0xffed5277), size: 26),
    TagListPage.routeName => const Icon(Icons.local_offer_rounded, color: Color(0xffff8b0a), size: 26),
    ExplorerPage.routeName => const _DrawerSymbol(_Symbol.tree),
    _ => DrawerPageIcon(route: route),
  };

  static Widget filter(CollectionFilter? filter) {
    if (filter == null) return const DuotoneIcon(GalleryGlyph.photos);
    if (filter == RecentlyAddedFilter.instance) {
      return const SizedBox.square(
        dimension: 26,
        child: Stack(
          children: [
            Icon(Icons.calendar_month_rounded, color: Color(0xffff4b62), size: 24),
            Positioned(
              bottom: 0,
              right: 0,
              child: DecoratedBox(
                decoration: BoxDecoration(color: Colors.white, shape: BoxShape.circle),
                child: Icon(Icons.access_time_filled_rounded, color: Color(0xffff5369), size: 14),
              ),
            ),
          ],
        ),
      );
    }
    if (filter == TrashFilter.instance) {
      return const Icon(Icons.delete_rounded, color: Color(0xffff455c), size: 27);
    }
    if (filter is StoredAlbumFilter && !filter.reversed) {
      switch (covers.effectiveAlbumType(filter.album)) {
        case .camera:
          return const _LayeredIcon(Icons.camera_alt_rounded, Color(0xff1068ff), Icons.circle, Color(0xff00e0f4));
        case .screenshots:
          return const _DrawerSymbol(_Symbol.screenshot);
        case .download:
          return const _DrawerSymbol(_Symbol.download);
        default:
          // Retain custom app, lock and other special album icons.
          break;
      }
    }
    return DrawerFilterIcon(filter: filter);
  }
}

class const _LayeredIcon(final IconData base, final Color color, final IconData accent, final Color tint, {final bool underlay = false}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: 26,
    child: Stack(
      alignment: Alignment.center,
      children: [
        if (underlay) Icon(accent, color: tint, size: 24),
        Icon(base, color: color, size: 26),
        if (!underlay) Icon(accent, color: tint, size: 12),
      ],
    ),
  );
}

enum _Symbol { tree, screenshot, download }

class const _DrawerSymbol(final _Symbol symbol) extends StatelessWidget {
  @override
  Widget build(BuildContext context) => CustomPaint(size: const Size.square(26), painter: _DrawerSymbolPainter(symbol));
}

class const _DrawerSymbolPainter(final _Symbol symbol) extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint();
    switch (symbol) {
      case _Symbol.tree:
        paint.color = const Color(0xff20c6ef);
        canvas.drawRect(const Rect.fromLTWH(5, 7, 2, 15), paint);
        canvas.drawRect(const Rect.fromLTWH(6, 12, 11, 2), paint);
        canvas.drawRect(const Rect.fromLTWH(6, 20, 11, 2), paint);
        paint.color = const Color(0xff186efe);
        for (final topLeft in const [Offset(1, 1), Offset(14, 9), Offset(14, 17)]) {
          canvas.drawRRect(RRect.fromRectAndRadius(topLeft & const Size(11, 7), const Radius.circular(2)), paint);
        }
      case _Symbol.screenshot:
        canvas.drawRRect(RRect.fromLTRBR(4, 1, 22, 25, const Radius.circular(3)), paint..color = const Color(0xff7935ee));
        canvas.drawRect(const Rect.fromLTWH(5, 4, 16, 18), paint..color = const Color(0xffa970ff));
        paint
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.6
          ..color = Colors.white;
        canvas.save();
        canvas.translate(13, 13);
        final corner = Path()
          ..moveTo(-2, -5)
          ..lineTo(-5, -5)
          ..lineTo(-5, -2);
        for (var i = 0; i < 4; i++) {
          canvas.drawPath(corner, paint);
          canvas.rotate(pi / 2);
        }
        canvas.restore();
      case _Symbol.download:
        paint
          ..style = PaintingStyle.stroke
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round
          ..strokeWidth = 3.3
          ..color = const Color(0xff27d2ac);
        canvas.drawPath(
          Path()
            ..moveTo(3, 17)
            ..lineTo(3, 22)
            ..lineTo(23, 22)
            ..lineTo(23, 17),
          paint,
        );
        paint.color = const Color(0xff08ab48);
        canvas.drawLine(const Offset(13, 3), const Offset(13, 16), paint);
        canvas.drawPath(
          Path()
            ..moveTo(7, 10)
            ..lineTo(13, 16)
            ..lineTo(19, 10),
          paint,
        );
    }
  }

  @override
  bool shouldRepaint(_DrawerSymbolPainter oldDelegate) => symbol != oldDelegate.symbol;
}
