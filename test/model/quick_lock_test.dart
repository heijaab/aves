import 'package:aves/widgets/manual_folders.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('Quick Lock hides only the selected directory and descendants until unlocked', () {
    final original = ManualFolders.hidden.value;
    addTearDown(() => ManualFolders.hidden.value = original);
    const album = '/storage/emulated/0/Pictures/Trip';
    ManualFolders.hidden.value = {album};
    expect(ManualFolders.hides(album), isTrue);
    expect(ManualFolders.hides('$album/Day 1'), isTrue);
    expect(ManualFolders.hides('${album}s'), isFalse);
    expect(ManualFolders.hides(null), isFalse);
    ManualFolders.hidden.value = {};
    expect(ManualFolders.hides(album), isFalse);
    expect(ManualFolders.hides('$album/Day 1'), isFalse);
  });
}
