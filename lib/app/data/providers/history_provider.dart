import 'dart:async';

import 'package:riverpod_annotation/riverpod_annotation.dart';
import 'package:nottik/app/bridge/pigeon.dart';
import 'package:nottik/app/bridge/local_tools.dart';

part 'history_provider.g.dart';

@riverpod
class NotificationHistory extends _$NotificationHistory {
  final NotificationBridge _bridge = NotificationBridge();
  String? _searchQuery;
  String? _category;
  Timer? _debounce;
  Timer? _liveDebounce;
  StreamSubscription<String>? _changes;
  bool _hasUpdates = false;
  bool get hasUpdates => _hasUpdates;
  int _generation = 0;
  bool _paging = false;
  bool _hasMore = true;
  bool get hasMore => _hasMore;

  @override
  FutureOr<List<NativeNotificationRecord>> build() async {
    ref.onDispose(() {
      _generation++;
      _debounce?.cancel();
      _liveDebounce?.cancel();
      unawaited(_changes?.cancel());
    });
    final result = await _fetchPage(0);
    if (ref.mounted) {
      _changes = LocalTools.changes.listen(_onChanged, onError: (Object _) {});
    }
    _hasMore = result.hasMore ?? false;
    return _items(result);
  }

  void _onChanged(String signal) {
    if (signal != 'history' && signal != 'unlock') return;
    _liveDebounce?.cancel();
    _liveDebounce = Timer(const Duration(milliseconds: 650), () {
      if (_paging || state.isLoading || (_debounce?.isActive ?? false)) return;
      final items = state.value ?? [];
      if (items.length <= 20) {
        unawaited(refresh());
      } else {
        _hasUpdates = true;
        state = AsyncData([...items]);
      }
    });
  }

  List<NativeNotificationRecord> _items(PaginatedResult result) =>
      result.items?.whereType<NativeNotificationRecord>().toList() ?? [];

  void setSearchQuery(String? query) {
    _searchQuery = query == null || query.trim().isEmpty ? null : query.trim();
    _generation++;
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 300), () {
      unawaited(refresh());
    });
  }

  void setCategory(String? category) {
    final next = category?.isEmpty == true ? null : category;
    if (_category == next) return;
    _category = next;
    unawaited(refresh());
  }

  Future<PaginatedResult> _fetchPage(int offset) =>
      _bridge.getLatestHistory(offset, 20, _searchQuery, _category);

  Future<void> loadMore() async {
    if (_paging ||
        !_hasMore ||
        state.isLoading ||
        state.hasError ||
        (_debounce?.isActive ?? false)) {
      return;
    }
    final generation = _generation;
    final current = state.value ?? [];
    _paging = true;
    try {
      final result = await _fetchPage(current.length);
      if (generation != _generation) return;
      final seen = current.map((item) => item.id).toSet();
      final added = _items(result).where((item) => seen.add(item.id)).toList();
      _hasMore = (result.hasMore ?? false) && added.isNotEmpty;
      state = AsyncData([...current, ...added]);
    } catch (e, st) {
      if (generation == _generation) state = AsyncError(e, st);
    } finally {
      _paging = false;
    }
  }

  Future<void> refresh() async {
    _debounce?.cancel();
    final generation = ++_generation;
    state = const AsyncLoading();
    try {
      final result = await _fetchPage(0);
      if (generation != _generation) return;
      _hasMore = result.hasMore ?? false;
      _hasUpdates = false;
      state = AsyncData(_items(result));
    } catch (e, st) {
      if (generation == _generation) state = AsyncError(e, st);
    }
  }
}
