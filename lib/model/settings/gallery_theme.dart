import 'package:aves_model/aves_model.dart';

enum GalleryCardStyle { tonal, flat, glass, raised, overlay }

class GalleryThemePreset {
  final int accent, surface;
  final AvesThemeBrightness brightness;
  final TileLayout layout;
  final int columns;
  final double radius;
  final GalleryCardStyle cardStyle;

  const GalleryThemePreset(this.accent, this.surface, {
    this.brightness = AvesThemeBrightness.light,
    this.layout = TileLayout.grid,
    this.columns = 2,
    this.radius = 18,
    this.cardStyle = GalleryCardStyle.tonal,
  });

  static const modern = <String, GalleryThemePreset>{
    'Lavender': GalleryThemePreset(0xff7850c9, 0xfff0e9ff, radius: 24),
    'Sage': GalleryThemePreset(0xff527442, 0xfff1f4e6, layout: TileLayout.mosaic, radius: 24),
    'Material Ocean': GalleryThemePreset(0xff0068ba, 0xffdcefff, layout: TileLayout.mosaic, radius: 22, cardStyle: GalleryCardStyle.raised),
    'Peach': GalleryThemePreset(0xffb94f36, 0xffffede5, columns: 3, radius: 16),
    'Graphite': GalleryThemePreset(0xff75ded2, 0xff202428, brightness: AvesThemeBrightness.dark, layout: TileLayout.list, radius: 14),
    'AMOLED': GalleryThemePreset(0xffc692ff, 0xff000000, brightness: AvesThemeBrightness.black, radius: 14, cardStyle: GalleryCardStyle.overlay),
    'Glass': GalleryThemePreset(0xff176baf, 0xffd9efff, radius: 24, cardStyle: GalleryCardStyle.glass),
    'Soft 3D': GalleryThemePreset(0xff246aa9, 0xffd8eafd, radius: 22, cardStyle: GalleryCardStyle.raised),
    'Mono': GalleryThemePreset(0xff343434, 0xfff7f6f3, layout: TileLayout.mosaic, radius: 12, cardStyle: GalleryCardStyle.flat),
    'Material Sunset': GalleryThemePreset(0xff92395a, 0xffffe9dc, radius: 24),
  };

  static const palettes = <String, GalleryThemePreset>{
    'Citrus': GalleryThemePreset(0xffb34e0c, 0xfffff4e2, cardStyle: GalleryCardStyle.flat),
    'Mint': GalleryThemePreset(0xff007d79, 0xffe6f8f0, cardStyle: GalleryCardStyle.flat),
    'Lilac': GalleryThemePreset(0xff6941ae, 0xfff2e9ff, cardStyle: GalleryCardStyle.flat),
    'Midnight': GalleryThemePreset(0xff8bdcff, 0xff141e30, brightness: AvesThemeBrightness.dark, cardStyle: GalleryCardStyle.flat),
    'Classic': GalleryThemePreset(0xff445bcc, 0xfffaf9f8, cardStyle: GalleryCardStyle.flat),
    'Ocean': GalleryThemePreset(0xff0277bd, 0xffe2f3ff, cardStyle: GalleryCardStyle.flat),
    'Emerald': GalleryThemePreset(0xff007c48, 0xffe7f8eb, cardStyle: GalleryCardStyle.flat),
    'Sunset': GalleryThemePreset(0xffbf4328, 0xffffede5, cardStyle: GalleryCardStyle.flat),
    'Violet': GalleryThemePreset(0xff7430ac, 0xfff1e7ff, cardStyle: GalleryCardStyle.flat),
    'Rose': GalleryThemePreset(0xffc51e64, 0xffffe8ef, cardStyle: GalleryCardStyle.flat),
  };

  static GalleryThemePreset? fromName(String name) => modern[name] ?? palettes[name];
}
