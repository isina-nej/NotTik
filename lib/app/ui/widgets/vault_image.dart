import 'dart:async';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:nottik/app/bridge/local_tools.dart';

/// Decodes encrypted images into memory only; never creates a plaintext image file.
class VaultImage extends StatefulWidget {
  const VaultImage(
    this.path, {
    super.key,
    this.width,
    this.fit,
    this.cacheWidth,
    this.cacheHeight,
    required this.errorBuilder,
  });

  final String path;
  final double? width;
  final BoxFit? fit;
  final int? cacheWidth;
  final int? cacheHeight;
  final ImageErrorWidgetBuilder errorBuilder;

  @override
  State<VaultImage> createState() => _VaultImageState();
}

class _VaultImageState extends State<VaultImage> {
  static const _channel = MethodChannel('nottik/local_tools');
  late Future<Uint8List?> _image = _load();
  StreamSubscription<String>? _changes;

  @override
  void initState() {
    super.initState();
    _changes = LocalTools.changes.where((signal) => signal == 'unlock').listen((
      _,
    ) {
      if (mounted) setState(() => _image = _load());
    }, onError: (Object _) {});
  }

  @override
  void dispose() {
    unawaited(_changes?.cancel());
    super.dispose();
  }

  Future<Uint8List?> _load() =>
      _channel.invokeMethod<Uint8List>('readImage', {'path': widget.path});

  @override
  void didUpdateWidget(covariant VaultImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.path != oldWidget.path) _image = _load();
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<Uint8List?>(
    future: _image,
    builder: (context, snapshot) {
      final bytes = snapshot.data;
      if (snapshot.connectionState != ConnectionState.done ||
          bytes == null ||
          bytes.isEmpty) {
        return widget.errorBuilder(
          context,
          snapshot.error ?? StateError('Image unavailable'),
          snapshot.stackTrace,
        );
      }
      return Image.memory(
        bytes,
        width: widget.width,
        fit: widget.fit,
        cacheWidth: widget.cacheWidth,
        cacheHeight: widget.cacheHeight,
        errorBuilder: widget.errorBuilder,
      );
    },
  );
}
