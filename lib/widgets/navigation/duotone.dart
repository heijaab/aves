import 'dart:math' show pi;

import 'package:material_ui/material_ui.dart';

class const DuotoneIcon(final GalleryGlyph glyph, {super.key, final double size = 26}) extends StatelessWidget {
  @override
  Widget build(BuildContext context) => CustomPaint(
    size: Size.square(size),
    painter: _GalleryIconPainter(glyph),
  );
}

enum GalleryGlyph { photos, albums, settings }

// Keep the artwork colourful in both modes. The surrounding pill and label
// continue to indicate selection using the current theme.
class const _GalleryIconPainter(final GalleryGlyph icon) extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    canvas.save();
    canvas.scale(size.width / 24, size.height / 24);
    switch (icon) {
      case GalleryGlyph.photos:
        _paintPhotos(canvas);
      case GalleryGlyph.albums:
        _paintAlbums(canvas);
      case GalleryGlyph.settings:
        _paintSettings(canvas);
    }
    canvas.restore();
  }

  static void _paintPhotos(Canvas canvas) {
    const teal = Color(0xff00747c);
    final back = Paint()
      ..color = const Color(0xff00cdd5)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.8;
    canvas.save();
    canvas.translate(9.7, 10.9);
    canvas.rotate(-.24);
    canvas.drawRRect(RRect.fromLTRBR(-7, -6.9, 7, 6.9, const Radius.circular(1.9)), back);
    canvas.restore();

    final paint = Paint()..color = teal;
    canvas.drawRRect(RRect.fromLTRBR(5.3, 6.2, 23.5, 21.9, const Radius.circular(2.8)), paint);
    canvas.drawRRect(RRect.fromLTRBR(6.9, 7.8, 21.9, 20.3, const Radius.circular(1.4)), paint..color = const Color(0xffdbfff4));
    canvas.drawCircle(const Offset(18.2, 11), 1.8, paint..color = const Color(0xffff8900));
    final peaks = Path()
      ..moveTo(6, 17.9)
      ..lineTo(11.4, 12.5)
      ..quadraticBezierTo(11.9, 12, 12.4, 12.5)
      ..lineTo(15.3, 15.5)
      ..lineTo(17.2, 13.8)
      ..quadraticBezierTo(17.7, 13.3, 18.2, 13.8)
      ..lineTo(22.6, 18)
      ..lineTo(22.6, 19)
      ..lineTo(21.6, 20.9)
      ..lineTo(7.2, 20.9)
      ..lineTo(6, 19)
      ..close();
    canvas.drawPath(peaks, paint..color = teal);
  }

  static void _paintAlbums(Canvas canvas) {
    const purple = Color(0xff8518d3);
    final paint = Paint()..color = purple;
    canvas.drawRRect(RRect.fromLTRBR(.6, 6.6, 21.6, 21.4, const Radius.circular(2.3)), paint);
    canvas.save();
    canvas.translate(13.3, 8.5);
    canvas.rotate(-.15);
    canvas.drawRRect(RRect.fromLTRBR(-7.4, -6, 7.4, 6, const Radius.circular(2.4)), paint);
    canvas.drawRRect(RRect.fromLTRBR(-6.1, -4.7, 6.1, 5, const Radius.circular(1.2)), paint..color = const Color(0xffffffff));
    canvas.drawCircle(const Offset(2.8, -2.2), 1.35, paint..color = const Color(0xffffbb00));
    final landscape = Path()
      ..moveTo(-6, 1.9)
      ..lineTo(-2.5, -1.8)
      ..lineTo(.4, 1.1)
      ..lineTo(2.1, -.2)
      ..lineTo(6, 3.5)
      ..lineTo(6, 4.8)
      ..lineTo(-6, 4.8)
      ..close();
    canvas.drawPath(landscape, paint..color = const Color(0xffff168c));
    canvas.restore();

    final flap = Path()
      ..moveTo(1.9, 19.8)
      ..lineTo(1.9, 11.4)
      ..quadraticBezierTo(1.9, 10, 3.4, 10)
      ..lineTo(7, 10)
      ..lineTo(8.3, 11.3)
      ..lineTo(21.7, 11.3)
      ..quadraticBezierTo(23.7, 11.3, 23.2, 13.3)
      ..lineTo(21.7, 19.7)
      ..quadraticBezierTo(21.3, 21.5, 19.4, 21.5)
      ..lineTo(3.4, 21.5)
      ..quadraticBezierTo(1.9, 21.5, 1.9, 19.8)
      ..close();
    canvas.drawPath(flap, paint..color = const Color(0xffdfacff));
    canvas.drawPath(
      Path()
        ..moveTo(2, 19.7)
        ..lineTo(3.9, 15)
        ..quadraticBezierTo(4.4, 13.9, 5.7, 13.9)
        ..lineTo(23.1, 13.9)
        ..lineTo(21.7, 19.7)
        ..quadraticBezierTo(21.3, 21.5, 19.4, 21.5)
        ..lineTo(3.4, 21.5)
        ..quadraticBezierTo(1.6, 21.5, 2, 19.7)
        ..close(),
      paint..color = const Color(0xffb96aff),
    );
  }

  static void _paintSettings(Canvas canvas) {
    canvas.save();
    canvas.translate(12, 12);
    final paint = Paint()..color = const Color(0xff109dff);
    canvas.drawCircle(Offset.zero, 8.65, paint);
    final tooth = Path()
      ..moveTo(-3.55, -7.5)
      ..lineTo(-2.78, -10.25)
      ..quadraticBezierTo(-2.5, -11.3, -1.4, -11.3)
      ..lineTo(1.4, -11.3)
      ..quadraticBezierTo(2.5, -11.3, 2.78, -10.25)
      ..lineTo(3.55, -7.5)
      ..close();
    for (var i = 0; i < 6; i++) {
      canvas.drawPath(tooth, paint);
      canvas.rotate(pi / 3);
    }
    canvas.drawCircle(Offset.zero, 5.4, paint..color = const Color(0xff073cbf));
    canvas.drawCircle(Offset.zero, 3.35, paint..color = const Color(0xffffcc00));
    canvas.restore();
  }

  @override
  bool shouldRepaint(_GalleryIconPainter oldDelegate) => icon != oldDelegate.icon;
}
