import 'package:flutter/services.dart';

class LocalTools {
  static const _channel = MethodChannel('nottik/local_tools');
  static final changes = const EventChannel(
    'nottik/changes',
  ).receiveBroadcastStream().where((event) => event is String).cast<String>();

  static Future<bool> lockStatus() async =>
      await _channel.invokeMethod<bool>('lockStatus') ?? false;

  static Future<bool> setLock(bool enabled) async =>
      await _channel.invokeMethod<bool>('setLock', {'enabled': enabled}) ??
      false;

  static Future<Map<String, dynamic>> insights() async =>
      await _channel.invokeMapMethod<String, dynamic>('insights') ?? {};

  static Future<List<dynamic>> digest() async =>
      await _channel.invokeListMethod<dynamic>('digest') ?? [];

  static Future<int> deleteApp(String package) async =>
      await _channel.invokeMethod<int>('deleteApp', {'package': package}) ?? 0;

  static Future<int> deleteRecord(int id) async =>
      await _channel.invokeMethod<int>('deleteRecord', {'id': id}) ?? 0;

  static Future<int> deleteAll() async =>
      await _channel.invokeMethod<int>('deleteAll') ?? 0;

  static Future<void> encryptedArchive(bool restore, String password) =>
      _channel.invokeMethod<void>(
        restore ? 'encryptedRestore' : 'encryptedBackup',
        {'password': password},
      );

  static Future<int> prune() async =>
      await _channel.invokeMethod<int>('prune') ?? 0;
}
