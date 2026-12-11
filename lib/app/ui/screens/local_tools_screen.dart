import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:nottik/app/bridge/local_tools.dart';
import 'package:nottik/app/data/providers/history_provider.dart';

class LocalToolsScreen extends ConsumerStatefulWidget {
  const LocalToolsScreen({super.key});

  @override
  ConsumerState<LocalToolsScreen> createState() => _LocalToolsScreenState();
}

class _LocalToolsScreenState extends ConsumerState<LocalToolsScreen> {
  late Future<Map<String, dynamic>> _data = LocalTools.insights();
  late Future<bool> _lock = LocalTools.lockStatus();
  List<dynamic>? _digest;
  bool _busy = false;

  String t(String fa, String en) =>
      Localizations.localeOf(context).languageCode == 'fa' ? fa : en;

  void _reload() => setState(() {
    _data = LocalTools.insights();
    _lock = LocalTools.lockStatus();
    _digest = null;
  });

  List<Map<dynamic, dynamic>> rows(dynamic value) =>
      (value as List? ?? []).whereType<Map<dynamic, dynamic>>().toList();

  String size(dynamic value) =>
      '${((value as num? ?? 0) / 1048576).toStringAsFixed(2)} MiB';

  Future<void> _perform(Future<void> Function() action) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await action();
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(t('عملیات ناموفق بود', 'Operation failed'))),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _delete(String? package) async {
    final confirm = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(t('حذف دائمی تاریخچه', 'Delete history permanently')),
        content: Text(
          t(
            'این عملیات قابل بازگشت نیست. ابتدا نسخه پشتیبان تهیه کنید.',
            'This cannot be undone. Export a backup first.',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: Text(t('لغو', 'Cancel')),
          ),
          TextButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: Text(t('حذف', 'Delete')),
          ),
        ],
      ),
    );
    if (confirm != true || !mounted) return;
    await _perform(() async {
      if (package == null) {
        await LocalTools.deleteAll();
      } else {
        await LocalTools.deleteApp(package);
      }
      if (!mounted) return;
      ref.invalidate(notificationHistoryProvider);
      _reload();
    });
  }

  Widget heading(String text) => Padding(
    padding: const EdgeInsets.only(top: 20, bottom: 8),
    child: Text(text, style: Theme.of(context).textTheme.titleLarge),
  );

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(
      title: Text(t('حریم خصوصی و آمار', 'Privacy & insights')),
      actions: [
        IconButton(
          onPressed: _busy ? null : _reload,
          icon: const Icon(Icons.refresh),
        ),
      ],
    ),
    body: ListView(
      padding: const EdgeInsets.all(16),
      children: [
        FutureBuilder<bool>(
          future: _lock,
          builder: (context, snap) => SwitchListTile(
            title: Text(t('قفل برنامه', 'App lock')),
            subtitle: Text(
              t(
                'اثر انگشت یا رمز قفل دستگاه',
                'Biometric or device PIN/password',
              ),
            ),
            value: snap.data ?? false,
            onChanged: _busy || !snap.hasData
                ? null
                : (value) => _perform(() async {
                    final enabled = await LocalTools.setLock(value);
                    if (mounted) setState(() => _lock = Future.value(enabled));
                  }),
          ),
        ),
        if (_busy) const LinearProgressIndicator(),
        FutureBuilder<Map<String, dynamic>>(
          future: _data,
          builder: (context, snap) {
            if (snap.hasError) {
              return Text(t('خواندن داده ناموفق بود', 'Could not load data'));
            }
            if (!snap.hasData)
              return const Center(child: CircularProgressIndicator());
            final data = snap.data!;
            final days = rows(data['days']);
            final apps = rows(data['apps']);
            final allApps = rows(data['allApps']);
            final categories = rows(data['categories']);
            final maximum = days.fold<num>(
              1,
              (m, r) => (r['count'] as num) > m ? r['count'] as num : m,
            );
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                heading(t('فضای ذخیره‌سازی', 'Storage')),
                Text('${t('اعلان‌ها', 'Records')}: ${data['records']}'),
                Text('${t('نسخه‌ها', 'Revisions')}: ${data['revisions']}'),
                Text(
                  '${t('دیتابیس', 'Database')}: ${size(data['databaseBytes'])}',
                ),
                Text('${t('تصاویر', 'Media')}: ${size(data['mediaBytes'])}'),
                OutlinedButton(
                  onPressed: _busy
                      ? null
                      : () => _perform(() async {
                          await LocalTools.prune();
                          if (mounted) _reload();
                        }),
                  child: Text(
                    t(
                      'پاکسازی فایل‌های بدون ارجاع',
                      'Clean unreferenced files',
                    ),
                  ),
                ),
                heading(t('هفت روز اخیر', 'Last seven days')),
                for (final day in days) ...[
                  Text('${day['day']}  ·  ${day['count']}'),
                  LinearProgressIndicator(
                    value: (day['count'] as num).toDouble() / maximum,
                  ),
                  const SizedBox(height: 8),
                ],
                if (days.isEmpty) Text(t('بدون داده', 'No data')),
                heading(t('برنامه‌های پرتکرار', 'Top apps')),
                for (final app in apps.take(10))
                  ListTile(
                    title: Text('${app['name']}'),
                    trailing: Text('${app['count']}'),
                  ),
                heading(t('دسته‌ها', 'Android categories')),
                for (final cat in categories.take(12))
                  ListTile(
                    title: Text('${cat['category']}'),
                    trailing: Text('${cat['count']}'),
                  ),
                heading(t('مدیریت تاریخچه برنامه‌ها', 'Manage app history')),
                for (final app in allApps)
                  ListTile(
                    title: Text('${app['name']}'),
                    subtitle: Text('${app['count']}'),
                    trailing: IconButton(
                      tooltip: t('حذف تاریخچه', 'Delete history'),
                      onPressed: _busy
                          ? null
                          : () => _delete(app['package'] as String),
                      icon: const Icon(Icons.delete_outline),
                    ),
                  ),
                OutlinedButton(
                  onPressed: _busy ? null : () => _delete(null),
                  child: Text(t('حذف کل تاریخچه', 'Delete all history')),
                ),
              ],
            );
          },
        ),
        heading(t('خلاصه محلی', 'Local digest')),
        Text(
          t(
            'گزینش حداکثر پنج اعلان اخیر و دسته‌بندی آزمایشی با مدل سبک محلی؛ بدون هوش مصنوعی ابری.',
            'Ranks up to five original excerpts from the last 24 hours and suggests categories with a small local model. No cloud AI.',
          ),
        ),
        FilledButton.tonal(
          onPressed: _busy
              ? null
              : () => _perform(() async {
                  final result = await LocalTools.digest();
                  if (mounted) setState(() => _digest = result);
                }),
          child: Text(t('ساخت خلاصه', 'Generate digest')),
        ),
        for (final entry in rows(_digest))
          ListTile(
            title: Text('${entry['app']} · ${entry['category']}'),
            subtitle: Text('${entry['text']}'),
          ),
        if (_digest != null && _digest!.isEmpty)
          Text(t('بدون داده', 'No data')),
      ],
    ),
  );
}
