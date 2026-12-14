import 'dart:convert';
import 'dart:io' as io;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';

class AssistantReleaseInfo {
  const AssistantReleaseInfo({
    required this.tag,
    required this.versionName,
    required this.versionCode,
    required this.title,
    required this.notes,
    required this.downloadUrl,
    required this.apkSizeBytes,
  });

  final String tag;
  final String versionName;
  final int versionCode;
  final String title;
  final String notes;
  final String downloadUrl;
  final int apkSizeBytes;

  String get formattedSize => apkSizeBytes > 0
      ? '${(apkSizeBytes / (1024 * 1024)).toStringAsFixed(1)} MB'
      : 'APK update';
}

class AssistantUpdateService {
  static const _channel = MethodChannel('credaerp/assistant_updater');
  static const _apiUrl =
      'https://api.github.com/repos/credaerp-admin/credaerp-assistant-releases/releases/latest';
  static const _fallbackUrl =
      'https://github.com/credaerp-admin/credaerp-assistant-releases/releases/latest/download/credaerp-assistant.apk';

  Future<Map<String, dynamic>> installedVersion() async {
    try {
      final result = await _channel.invokeMapMethod<String, dynamic>('getAppVersion');
      return {
        'versionName': result?['versionName']?.toString() ?? '1.0.0',
        'versionCode': int.tryParse(result?['versionCode']?.toString() ?? '') ?? 1,
      };
    } catch (error) {
      debugPrint('Assistant updater version check failed: $error');
      return {'versionName': '1.0.0', 'versionCode': 1};
    }
  }

  Future<AssistantReleaseInfo?> latestRelease() async {
    final client = io.HttpClient()..connectionTimeout = const Duration(seconds: 8);
    try {
      final request = await client.getUrl(Uri.parse(_apiUrl));
      request.headers
        ..set(io.HttpHeaders.userAgentHeader, 'CredaERP-Assistant')
        ..set(io.HttpHeaders.acceptHeader, 'application/vnd.github+json');
      final response = await request.close();
      if (response.statusCode != 200) return null;
      final json = jsonDecode(await response.transform(utf8.decoder).join()) as Map<String, dynamic>;
      final tag = json['tag_name']?.toString() ?? '';
      var version = tag.replaceFirst(RegExp(r'^assistant-v', caseSensitive: false), '');
      version = version.replaceFirst(RegExp(r'^v', caseSensitive: false), '');
      var versionCode = 1;
      if (version.contains('+')) {
        final parts = version.split('+');
        version = parts.first;
        versionCode = int.tryParse(parts.last) ?? 1;
      }
      var url = _fallbackUrl;
      var size = 0;
      final assets = json['assets'] as List<dynamic>? ?? const [];
      for (final asset in assets.whereType<Map<String, dynamic>>()) {
        final name = asset['name']?.toString().toLowerCase() ?? '';
        if (name.endsWith('.apk')) {
          url = asset['browser_download_url']?.toString() ?? url;
          size = (asset['size'] as num?)?.toInt() ?? 0;
          break;
        }
      }
      return AssistantReleaseInfo(
        tag: tag,
        versionName: version,
        versionCode: versionCode,
        title: json['name']?.toString() ?? tag,
        notes: json['body']?.toString() ?? '',
        downloadUrl: url,
        apkSizeBytes: size,
      );
    } catch (error) {
      debugPrint('Assistant updater release check failed: $error');
      return null;
    } finally {
      client.close();
    }
  }

  bool isNewer(String current, String latest, {int? currentCode, int? latestCode}) {
    final a = _semver(current);
    final b = _semver(latest);
    for (var i = 0; i < 3; i++) {
      if (b[i] != a[i]) return b[i] > a[i];
    }
    return latestCode != null && currentCode != null && latestCode > currentCode;
  }

  List<int> _semver(String value) {
    final parts = value.replaceAll(RegExp(r'[^0-9.]'), '').split('.');
    return [for (var i = 0; i < 3; i++) i < parts.length ? int.tryParse(parts[i]) ?? 0 : 0];
  }

  Future<io.File> download(String url, {required void Function(double progress) onProgress}) async {
    final client = io.HttpClient()
      ..autoUncompress = false
      ..connectionTimeout = const Duration(seconds: 15);
    try {
      final directory = await getTemporaryDirectory();
      final file = io.File('${directory.path}/credaerp-assistant-update.apk');
      if (await file.exists()) await file.delete();
      var request = await client.getUrl(Uri.parse(url));
      request.headers.set(io.HttpHeaders.userAgentHeader, 'CredaERP-Assistant');
      var response = await request.close();
      while (response.isRedirect) {
        final location = response.headers.value(io.HttpHeaders.locationHeader);
        if (location == null) break;
        request = await client.getUrl(Uri.parse(location));
        request.headers.set(io.HttpHeaders.userAgentHeader, 'CredaERP-Assistant');
        response = await request.close();
      }
      if (response.statusCode != 200) throw io.HttpException('Download failed: ${response.statusCode}');
      final sink = file.openWrite();
      var received = 0;
      await for (final chunk in response) {
        sink.add(chunk);
        received += chunk.length;
        onProgress(response.contentLength > 0 ? received / response.contentLength : 0);
      }
      await sink.flush();
      await sink.close();
      return file;
    } finally {
      client.close();
    }
  }

  Future<bool> canInstall() async => io.Platform.isAndroid &&
      (await _channel.invokeMethod<bool>('canRequestPackageInstalls') ?? false);

  Future<void> openInstallSettings() async {
    if (io.Platform.isAndroid) await _channel.invokeMethod('openInstallPermissionSetting');
  }

  Future<bool> install(String path) async => io.Platform.isAndroid &&
      (await _channel.invokeMethod<bool>('installApk', {'filePath': path}) ?? false);
}
