import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:nottik/app/ui/theme/app_theme.dart';
import 'package:nottik/app/bridge/pigeon.dart';
import 'package:nottik/app/bridge/local_tools.dart';
import 'package:nottik/app/ui/screens/local_tools_screen.dart';
import 'package:nottik/app/utils/logger.dart';
import 'package:share_plus/share_plus.dart';
import 'package:nottik/l10n/generated/app_localizations.dart';
import 'package:nottik/app/data/providers/theme_provider.dart';
import 'package:nottik/app/data/providers/locale_provider.dart';
import 'package:nottik/app/data/providers/retention_provider.dart';

class SettingsScreen extends ConsumerWidget {
  const SettingsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context)!;
    final themeMode = ref.watch(appThemeModeProvider);
    final locale = ref.watch(appLocaleProvider);
    final retention = ref.watch(retentionSettingsProvider);

    return Scaffold(
      backgroundColor: Colors.transparent,
      appBar: AppBar(
        title: Text(
          l10n.settingsTitle,
          style: const TextStyle(fontWeight: FontWeight.bold),
        ),
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 100),
        children: [
          Padding(
            padding: const EdgeInsetsDirectional.only(
              start: 16.0,
              bottom: 8.0,
              end: 16.0,
            ),
            child: Text(
              l10n.generalSettings.toUpperCase(),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                fontWeight: FontWeight.bold,
                color: Theme.of(context).colorScheme.onSurfaceVariant,
              ),
            ),
          ),
          GlassmorphismCard(
            depth: 1.1,
            padding: EdgeInsets.zero,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _buildSettingsTile(
                  context: context,
                  icon: Icons.language_rounded,
                  iconColor: const Color(0xFF3B82F6),
                  title: l10n.language,
                  subtitle: locale.languageCode == 'fa'
                      ? l10n.persian
                      : l10n.english,
                  onTap: () => _showLanguageDialog(context, ref, locale, l10n),
                ),
                Divider(
                  height: 1,
                  color: Theme.of(
                    context,
                  ).colorScheme.outlineVariant.withValues(alpha: 0.4),
                ),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.dark_mode_rounded,
                  iconColor: const Color(0xFF8B5CF6),
                  title: l10n.theme,
                  subtitle: _getThemeText(themeMode, l10n),
                  onTap: () => _showThemeDialog(context, ref, themeMode, l10n),
                ),
                Divider(
                  height: 1,
                  color: Theme.of(
                    context,
                  ).colorScheme.outlineVariant.withValues(alpha: 0.4),
                ),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.shield_outlined,
                  iconColor: const Color(0xFF14B8A6),
                  title: locale.languageCode == 'fa'
                      ? 'حریم خصوصی و آمار'
                      : 'Privacy & insights',
                  onTap: () => Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => const LocalToolsScreen(),
                    ),
                  ),
                ),
                const Divider(height: 1),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.info_rounded,
                  iconColor: const Color(0xFF14B8A6),
                  title: l10n.aboutTitle,
                  subtitle: l10n.aboutSubtitle,
                  onTap: () => context.push('/about'),
                ),
              ],
            ),
          ),
          const SizedBox(height: 24),
          Padding(
            padding: const EdgeInsetsDirectional.only(
              start: 16.0,
              bottom: 8.0,
              end: 16.0,
            ),
            child: Text(
              l10n.dataAndStorage.toUpperCase(),
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                fontWeight: FontWeight.bold,
                color: Theme.of(context).colorScheme.onSurfaceVariant,
              ),
            ),
          ),
          GlassmorphismCard(
            depth: 1.1,
            padding: EdgeInsets.zero,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _buildSettingsTile(
                  context: context,
                  icon: Icons.auto_delete_rounded,
                  iconColor: const Color(0xFFF59E0B),
                  title: l10n.autoCleanup,
                  subtitle: _getRetentionText(retention, l10n),
                  onTap: () =>
                      _showRetentionDialog(context, ref, retention, l10n),
                ),
                Divider(
                  height: 1,
                  color: Theme.of(
                    context,
                  ).colorScheme.outlineVariant.withValues(alpha: 0.4),
                ),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.download_rounded,
                  iconColor: const Color(0xFF10B981),
                  title: l10n.exportTitle,
                  subtitle: l10n.exportDesc,
                  onTap: () => _export(context, 'json'),
                ),
                Divider(
                  height: 1,
                  color: Theme.of(
                    context,
                  ).colorScheme.outlineVariant.withValues(alpha: 0.4),
                ),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.table_chart_outlined,
                  iconColor: const Color(0xFF10B981),
                  title: locale.languageCode == 'fa'
                      ? 'خروجی CSV'
                      : 'Export CSV',
                  onTap: () => _export(context, 'csv'),
                ),
                const Divider(height: 1),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.lock_outline,
                  iconColor: const Color(0xFF10B981),
                  title: locale.languageCode == 'fa'
                      ? 'پشتیبان رمزنگاری‌شده'
                      : 'Encrypted backup',
                  onTap: () => _encryptedArchive(context, false),
                ),
                const Divider(height: 1),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.lock_open_rounded,
                  iconColor: const Color(0xFF6366F1),
                  title: locale.languageCode == 'fa'
                      ? 'بازیابی پشتیبان رمزنگاری‌شده'
                      : 'Restore encrypted backup',
                  onTap: () => _encryptedArchive(context, true),
                ),
                const Divider(height: 1),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.restore_rounded,
                  iconColor: const Color(0xFF6366F1),
                  title: locale.languageCode == 'fa'
                      ? 'بازیابی آرشیو ZIP'
                      : 'Restore ZIP archive',
                  onTap: () => _export(context, 'restore'),
                ),
                const Divider(height: 1),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.inventory_2_rounded,
                  iconColor: const Color(0xFFEF4444),
                  title: l10n.backupTitle,
                  subtitle: l10n.backupDesc,
                  onTap: () => _export(context, 'zip'),
                ),
                Divider(
                  height: 1,
                  color: Theme.of(
                    context,
                  ).colorScheme.outlineVariant.withValues(alpha: 0.4),
                ),
                _buildSettingsTile(
                  context: context,
                  icon: Icons.bug_report_rounded,
                  iconColor: const Color(0xFF14B8A6),
                  title: l10n.logsTitle,
                  subtitle: l10n.logsDesc,
                  onTap: () async {
                    try {
                      final files = await AppLogger.getLogFiles();
                      if (files.isNotEmpty && context.mounted) {
                        final xFiles = files.map((f) => XFile(f.path)).toList();
                        await SharePlus.instance.share(
                          ShareParams(files: xFiles, text: 'NotTik Debug Logs'),
                        );
                      } else if (context.mounted) {
                        ScaffoldMessenger.of(context).showSnackBar(
                          SnackBar(content: Text(l10n.noLogsAvailable)),
                        );
                      }
                    } catch (e) {
                      AppLogger.error('Share logs error', error: e);
                    }
                  },
                ),
              ],
            ),
          ),
          const SizedBox(height: 32),
          Center(
            child: Text(
              '${l10n.appVersion('1.1.0')}\n${l10n.privacyTagline}',
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                color: Theme.of(context).colorScheme.onSurfaceVariant,
                height: 1.5,
              ),
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _encryptedArchive(BuildContext context, bool restore) async {
    final fa = Localizations.localeOf(context).languageCode == 'fa';
    final password = await showDialog<String>(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => _ArchivePasswordDialog(restore: restore, fa: fa),
    );
    if (password == null || !context.mounted) return;
    try {
      await LocalTools.encryptedArchive(restore, password);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(fa ? 'عملیات موفق بود.' : 'Operation completed.'),
          ),
        );
      }
    } catch (_) {
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              fa
                  ? 'عملیات ناموفق بود؛ رمز و اندازه فایل را بررسی کنید.'
                  : 'Operation failed; check password and archive size.',
            ),
          ),
        );
      }
    }
  }

  Future<void> _export(BuildContext context, String type) async {
    final fa = Localizations.localeOf(context).languageCode == 'fa';
    final approved = await showDialog<bool>(
      context: context,
      builder: (dialog) => AlertDialog(
        title: Text(
          type == 'restore'
              ? (fa ? 'بازیابی آرشیو' : 'Restore archive')
              : (fa ? 'خروجی اطلاعات حساس' : 'Export sensitive data'),
        ),
        content: Text(
          type == 'restore'
              ? (fa
                    ? 'فقط آرشیو معتبر خودتان را انتخاب کنید. اطلاعات فعلی حذف نمی‌شود.'
                    : 'Choose your own trusted NotTik archive. Existing data will not be deleted.')
              : (fa
                    ? 'این فایل رمزنگاری نشده و ممکن است شامل پیام‌های خصوصی باشد. مقصد امن و محلی انتخاب کنید.'
                    : 'This unencrypted file may contain private messages. Choose a safe local destination.'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialog, false),
            child: Text(fa ? 'لغو' : 'Cancel'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(dialog, true),
            child: Text(fa ? 'ادامه' : 'Continue'),
          ),
        ],
      ),
    );
    if (approved != true || !context.mounted) return;
    try {
      await NotificationBridge().exportData(type);
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              type == 'restore'
                  ? (fa ? 'آرشیو بازیابی شد.' : 'Archive restored.')
                  : (fa ? 'خروجی ذخیره شد.' : 'Export saved.'),
            ),
          ),
        );
      }
    } catch (_) {
      if (context.mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              fa
                  ? 'عملیات لغو شد یا خطا داشت.'
                  : 'Operation cancelled or failed.',
            ),
          ),
        );
      }
    }
  }

  Widget _buildSettingsTile({
    required BuildContext context,
    required IconData icon,
    required Color iconColor,
    required String title,
    String? subtitle,
    required VoidCallback onTap,
  }) {
    return ListTile(
      contentPadding: const EdgeInsetsDirectional.symmetric(
        horizontal: 16.0,
        vertical: 4.0,
      ),
      leading: DepthIcon(
        icon: icon,
        color: iconColor,
        size: 42,
        iconSize: 20,
        selected: true,
      ),
      title: Text(title, style: const TextStyle(fontWeight: FontWeight.w500)),
      subtitle: subtitle != null ? Text(subtitle) : null,
      trailing: Icon(
        Directionality.of(context) == TextDirection.rtl
            ? Icons.chevron_left
            : Icons.chevron_right,
        color: Theme.of(context).colorScheme.onSurfaceVariant,
        shadows: [
          Shadow(
            color: Colors.black.withValues(alpha: 0.18),
            blurRadius: 2,
            offset: const Offset(0, 1),
          ),
        ],
      ),
      onTap: onTap,
    );
  }

  String _getThemeText(ThemeMode mode, AppLocalizations l10n) {
    switch (mode) {
      case ThemeMode.system:
        return l10n.themeSystem;
      case ThemeMode.light:
        return l10n.light;
      case ThemeMode.dark:
        return l10n.dark;
    }
  }

  void _showLanguageDialog(
    BuildContext context,
    WidgetRef ref,
    Locale currentLocale,
    AppLocalizations l10n,
  ) {
    showDialog(
      context: context,
      builder: (dialogContext) {
        return AlertDialog(
          title: Text(l10n.selectLanguageTitle),
          content: RadioGroup<String>(
            groupValue: currentLocale.languageCode,
            onChanged: (value) {
              if (value == null) return;
              ref.read(appLocaleProvider.notifier).setLocale(Locale(value));
              Navigator.pop(dialogContext);
            },
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                RadioListTile<String>(title: Text(l10n.persian), value: 'fa'),
                RadioListTile<String>(title: Text(l10n.english), value: 'en'),
              ],
            ),
          ),
        );
      },
    );
  }

  void _showThemeDialog(
    BuildContext context,
    WidgetRef ref,
    ThemeMode currentMode,
    AppLocalizations l10n,
  ) {
    showDialog(
      context: context,
      builder: (dialogContext) {
        return AlertDialog(
          title: Text(l10n.theme),
          content: RadioGroup<ThemeMode>(
            groupValue: currentMode,
            onChanged: (value) {
              if (value == null) return;
              ref.read(appThemeModeProvider.notifier).setTheme(value);
              Navigator.pop(dialogContext);
            },
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                RadioListTile<ThemeMode>(
                  title: Text(l10n.themeSystem),
                  value: ThemeMode.system,
                ),
                RadioListTile<ThemeMode>(
                  title: Text(l10n.light),
                  value: ThemeMode.light,
                ),
                RadioListTile<ThemeMode>(
                  title: Text(l10n.dark),
                  value: ThemeMode.dark,
                ),
              ],
            ),
          ),
        );
      },
    );
  }

  String _getRetentionText(RetentionPeriod period, AppLocalizations l10n) {
    switch (period) {
      case RetentionPeriod.days7:
        return l10n.retentionDays7;
      case RetentionPeriod.days30:
        return l10n.retentionDays30;
      case RetentionPeriod.days90:
        return l10n.retentionDays90;
      case RetentionPeriod.forever:
        return l10n.retentionForever;
    }
  }

  void _showRetentionDialog(
    BuildContext context,
    WidgetRef ref,
    RetentionPeriod currentPeriod,
    AppLocalizations l10n,
  ) {
    showDialog(
      context: context,
      builder: (dialogContext) {
        return AlertDialog(
          title: Text(l10n.autoCleanup),
          content: RadioGroup<RetentionPeriod>(
            groupValue: currentPeriod,
            onChanged: (value) {
              if (value == null) return;
              ref.read(retentionSettingsProvider.notifier).set(value);
              Navigator.pop(dialogContext);
            },
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: RetentionPeriod.values.map((period) {
                return RadioListTile<RetentionPeriod>(
                  title: Text(_getRetentionText(period, l10n)),
                  value: period,
                );
              }).toList(),
            ),
          ),
        );
      },
    );
  }
}

class _ArchivePasswordDialog extends StatefulWidget {
  const _ArchivePasswordDialog({required this.restore, required this.fa});

  final bool restore;
  final bool fa;

  @override
  State<_ArchivePasswordDialog> createState() => _ArchivePasswordDialogState();
}

class _ArchivePasswordDialogState extends State<_ArchivePasswordDialog> {
  final _password = TextEditingController();
  final _confirm = TextEditingController();
  final _form = GlobalKey<FormState>();

  String t(String fa, String en) => widget.fa ? fa : en;

  @override
  void dispose() {
    _password.clear();
    _confirm.clear();
    _password.dispose();
    _confirm.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: Text(t('رمز فایل پشتیبان', 'Backup password')),
    content: Form(
      key: _form,
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              t(
                'حداکثر ۳۲ مگابایت؛ رمز قابل بازیابی نیست.',
                'Limit: 32 MiB compressed; password cannot be recovered.',
              ),
            ),
            TextFormField(
              controller: _password,
              obscureText: true,
              enableSuggestions: false,
              autocorrect: false,
              decoration: InputDecoration(labelText: t('رمز عبور', 'Password')),
              validator: (value) =>
                  value == null || value.length < 12 || value.length > 128
                  ? t('۱۲ تا ۱۲۸ نویسه وارد کنید', 'Use 12–128 characters')
                  : null,
            ),
            if (!widget.restore)
              TextFormField(
                controller: _confirm,
                obscureText: true,
                enableSuggestions: false,
                autocorrect: false,
                decoration: InputDecoration(
                  labelText: t('تکرار رمز', 'Confirm password'),
                ),
                validator: (value) => value != _password.text
                    ? t('رمزها یکسان نیستند', 'Passwords differ')
                    : null,
              ),
          ],
        ),
      ),
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.pop(context),
        child: Text(t('لغو', 'Cancel')),
      ),
      FilledButton(
        onPressed: () {
          if (_form.currentState!.validate())
            Navigator.pop(context, _password.text);
        },
        child: Text(t('ادامه', 'Continue')),
      ),
    ],
  );
}
