import 'dart:async';
import 'dart:io';

import 'package:aves/model/entry/extensions/props.dart';
import 'package:aves/model/source/collection_source.dart';
import 'package:aves/model/vaults/vaults.dart';
import 'package:aves/widgets/manual_folders.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';

class OfflineStudio extends StatefulWidget {
  final CollectionSource source;

  const new({super.key, required this.source});

  @override
  State<OfflineStudio> createState() => _OfflineStudioState();
}

class _OfflineStudioState extends State<OfflineStudio> {
  static const _ai = MethodChannel('hgallery/ai');
  final _query = TextEditingController();
  final _groups = <String, Set<String>>{};
  final _info = <String, Map<Object?, Object?>>{};
  final _exact = <String, String>{};
  final _bands = <int, List<String>>{};
  List<String> _paths = [];
  String _album = 'All';
  int _cursor = 0, _failed = 0;
  bool _running = false, _stop = false, _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _paths = widget.source.sortedEntriesByDate
        .where((e) => e.isImage && e.directory != null && !vaults.isVault(e.directory!))
        .map((e) => e.path)
        .nonNulls
        .where((p) => p.startsWith('/storage/') && !ManualFolders.albums.value.any((d) => p.startsWith('$d/')))
        .toSet()
        .toList();
    unawaited(_ai.invokeMethod<void>('clear'));
  }

  @override
  void dispose() {
    _stop = true;
    _query.dispose();
    unawaited(_ai.invokeMethod<void>('clear'));
    super.dispose();
  }

  void _put(String group, String path) => (_groups[group] ??= {}).add(path);

  void _index(String path, Map<Object?, Object?> row) {
    final warnings = (row['warnings'] as List?)?.cast<String>();
    if (warnings != null && warnings.isNotEmpty) _error = 'Partial results • ${warnings.join(' / ')}';
    _info[path] = row;
    _put('All', path);
    final tags = (row['tags'] as List).cast<String>();
    final words = row['text'] as String;
    final people = (row['people'] as List).cast<int>();
    if (row['blur'] == true) _put('Possible blur', path);
    if (words.isNotEmpty) _put('Text', path);
    if (words.length > 120 || tags.contains('Document')) _put('Documents', path);
    if (path.toLowerCase().contains('screenshot')) _put('Screenshots', path);
    if (people.isNotEmpty) _put('People', path);
    for (final id in people) {
      _put('Person $id', path);
    }
    for (final tag in tags) {
      _put(tag, path);
    }
    final digest = row['digest'] as String;
    final original = _exact[digest];
    if (original != null) {
      _put('Duplicates', original);
      _put('Duplicates', path);
      return;
    }
    _exact[digest] = path;
    final hash = row['hash'] as int;
    for (var band = 0; band < 8; band++) {
      final key = band * 256 + ((hash >> (8 * band)) & 255);
      final bucket = _bands[key] ??= [];
      for (final other in bucket.reversed.take(80)) {
        final candidate = _info[other]!;
        if (((row['ratio'] as double) - (candidate['ratio'] as double)).abs() > .1) continue;
        var bits = hash ^ (candidate['hash'] as int);
        var distance = 0;
        while (bits != 0 && distance < 8) {
          bits &= bits - 1;
          distance++;
        }
        if (distance <= 7) {
          _put('Similar', other);
          _put('Similar', path);
          break;
        }
      }
      bucket.add(path);
    }
  }

  Future<void> _scan() async {
    if (_running) {
      _stop = true;
      return;
    }
    setState(() {
      _running = true;
      _stop = false;
      _error = null;
      _album = 'All';
    });
    var consecutive = 0;
    while (mounted && !_stop && _cursor < _paths.length) {
      final path = _paths[_cursor++];
      try {
        final row = await _ai.invokeMapMethod<Object?, Object?>('scan', path);
        if (!mounted) return;
        if (row != null) _index(path, row);
        consecutive = 0;
      } on PlatformException catch (e) {
        _failed++;
        _error = 'Skipped photo • ${e.message}';
        if (++consecutive >= 5) {
          _error = 'Scan paused • ${e.message}';
          break;
        }
      }
      if (mounted && (_cursor < 6 || _cursor % 5 == 0)) setState(() {});
    }
    if (mounted) setState(() => _running = false);
  }

  Future<void> _search(String input) async {
    final q = input.trim().toLowerCase();
    if (q.isEmpty || _busy) return;
    setState(() => _busy = true);
    try {
      final clean = q.replaceFirst(RegExp(r'^(?:please )?(?:show|find|search for|get) (?:me )?(?:all )?(?:my )?'), '')
          .replaceFirst(RegExp(r'^(?:photos?|pictures?|images?) (?:of|with|showing) '), '').trim();
      final prompt = clean.isEmpty ? q : clean;
      final terms = RegExp(r'[a-z0-9]+').allMatches(prompt).map((m) => m[0]!)
          .where((s) => !const {'a','an','the','and','with','in','on','at','of','my'}.contains(s)).toSet();
      var scores = <String,double>{};
      try {
        scores = await _ai.invokeMapMethod<String,double>('search', prompt) ?? {};
      } on PlatformException catch (e) {
        _error = 'Using text and tags • ${e.message}';
      }
      if (!mounted) return;
      for (final item in _info.entries) {
        final row = item.value;
        final name = item.key.split('/').last;
        final lines = [name, row['text'] as String, ...(row['tags'] as List).cast<String>()].join(' ').toLowerCase();
        final words = RegExp(r'[a-z0-9]+').allMatches(lines).map((m) => m[0]!).toSet();
        final hits = terms.where((t) => words.contains(t) || words.contains('${t}s') || (t.endsWith('s') && words.contains(t.substring(0,t.length-1)))).length;
        final exact = lines.contains(prompt) && (prompt.contains(' ') || terms.isEmpty || words.contains(prompt));
        final full = terms.isNotEmpty && hits == terms.length;
        if (exact || full || scores.containsKey(item.key)) {
          scores[item.key] = (scores[item.key] ?? .22) + (exact ? .11 : full ? .085 : 0.0) + (terms.isEmpty ? 0.0 : .04*hits/terms.length);
        }
      }
      final ranked = scores.keys.toList()..sort((a,b) => scores[b]!.compareTo(scores[a]!));
      setState(() {
        _groups['Best matches'] = ranked.toSet();
        _album = 'Best matches';
      });
    } on PlatformException catch (e) {
      _error = 'Search failed • ${e.message}';
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _edit(String path, String op) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final saved = await _ai.invokeMethod<String>(op, path);
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Saved a copy to $saved')));
    } on PlatformException catch (e) {
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not save copy • ${e.message}')));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _details(String path) async {
    final row = _info[path]!;
    final words = row['text'] as String;
    final action = await showModalBottomSheet<String>(
      context: context,
      isScrollControlled: true,
      showDragHandle: true,
      useSafeArea: true,
      builder: (context) => SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 40),
        child: Column(
          crossAxisAlignment: .stretch,
          children: [
            Image.file(File(path), height: 280, cacheWidth: 800, errorBuilder: (_, _, _) => const Icon(Icons.broken_image)),
            const SizedBox(height: 12),
            Text(path.split('/').last, style: Theme.of(context).textTheme.titleMedium),
            Text((row['tags'] as List).join('  •  ')),
            if (row['blur'] == true) const Text('Possible blur'),
            const SizedBox(height: 16),
            FilledButton.icon(onPressed: () => Navigator.pop(context, 'enhance'), icon: const Icon(Icons.auto_fix_high), label: const Text('Enhance • Save copy')),
            OutlinedButton.icon(onPressed: () => Navigator.pop(context, 'cut'), icon: const Icon(Icons.content_cut), label: const Text('Remove background • Save PNG')),
            if (words.isNotEmpty) ...[
              TextButton.icon(
                onPressed: () => Clipboard.setData(ClipboardData(text: words)),
                icon: const Icon(Icons.copy),
                label: const Text('Copy recognised text'),
              ),
              SelectableText(words),
            ],
          ],
        ),
      ),
    );
    if (mounted && action != null) await _edit(path, action);
  }

  @override
  Widget build(BuildContext context) {
    final results = _groups[_album]?.toList() ?? <String>[];
    final filters = <String>{
      'All', 'Best matches', 'Duplicates', 'Similar', 'Possible blur', 'People', 'Text', 'Documents', 'Screenshots',
      ..._groups.keys.where((s) => s.startsWith('Person ')),
      ..._groups.keys,
    }.where(_groups.containsKey).toList();
    return Scaffold(
      appBar: AppBar(title: const Text('Offline AI')),
      body: SafeArea(
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Column(
                crossAxisAlignment: .stretch,
                children: [
                  Text('$_cursor of ${_paths.length} photos checked  •  $_failed skipped'),
                  const SizedBox(height: 8),
                  LinearProgressIndicator(value: _busy ? null : _paths.isEmpty ? 0 : _cursor / _paths.length),
                  if (_error != null) Text(_error!, maxLines: 3, overflow: TextOverflow.ellipsis),
                  if (_cursor < _paths.length || _running)
                    FilledButton.icon(
                      onPressed: _busy ? null : _scan,
                      icon: Icon(_running ? Icons.pause : Icons.auto_awesome),
                      label: Text(_running ? 'Pause scan' : _cursor == 0 ? 'Scan visible photos' : 'Resume scan'),
                    ),
                  if (_info.isNotEmpty)
                    TextField(
                      controller: _query,
                      maxLength: 160,
                      onSubmitted: _search,
                      textInputAction: TextInputAction.search,
                      decoration: InputDecoration(
                        hintText: 'Try “snowy mountains”',
                        counterText: '',
                        suffixIcon: IconButton(onPressed: _busy ? null : () => _search(_query.text), icon: const Icon(Icons.search)),
                      ),
                    ),
                ],
              ),
            ),
            if (filters.isNotEmpty)
              SizedBox(
                height: 60,
                child: ListView.separated(
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  scrollDirection: Axis.horizontal,
                  itemCount: filters.length,
                  separatorBuilder: (_, _) => const SizedBox(width: 8),
                  itemBuilder: (context, i) {
                    final name = filters[i];
                    return ChoiceChip(
                      label: Text('$name  ${_groups[name]!.length}'),
                      selected: _album == name,
                      onSelected: (_) => setState(() => _album = name),
                    );
                  },
                ),
              ),
            Expanded(
              child: results.isEmpty
                  ? _album == 'Best matches'
                      ? const Center(child: Text('No close matches in scanned photos. Try a shorter description.'))
                      : const Center(child: Padding(
                      padding: EdgeInsets.all(28),
                      child: Text('Photos stay on this device. Search, group faces and find similar shots. Scan results clear when you leave this page. Tap a scanned photo to copy text or save an edit.', textAlign: TextAlign.center),
                    ))
                  : GridView.builder(
                      gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(crossAxisCount: 3, crossAxisSpacing: 3, mainAxisSpacing: 3),
                      itemCount: results.length,
                      itemBuilder: (context, i) {
                        final path = results[i];
                        return InkWell(
                          onTap: _busy ? null : () => _details(path),
                          child: Image.file(File(path), fit: BoxFit.cover, cacheWidth: 320, errorBuilder: (_, _, _) => const Icon(Icons.broken_image)),
                        );
                      },
                    ),
            ),
          ],
        ),
      ),
    );
  }
}
