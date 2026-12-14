import 'dart:io' as io;

import 'package:flutter/foundation.dart';

import '../services/update_service.dart';

enum AssistantUpdateStatus { idle, checking, available, downloading, ready, installing, upToDate, error }

class AssistantUpdateProvider extends ChangeNotifier {
  final service = AssistantUpdateService();
  AssistantUpdateStatus status = AssistantUpdateStatus.idle;
  AssistantReleaseInfo? release;
  io.File? apk;
  double progress = 0;
  String? error;
  String currentVersion = '1.0.0';
  int currentCode = 1;

  Future<void> check() async {
    if (status == AssistantUpdateStatus.downloading || status == AssistantUpdateStatus.ready) return;
    if (!io.Platform.isAndroid) return;
    status = AssistantUpdateStatus.checking;
    error = null;
    notifyListeners();
    final installed = await service.installedVersion();
    currentVersion = installed['versionName'] as String? ?? '1.0.0';
    currentCode = installed['versionCode'] as int? ?? 1;
    release = await service.latestRelease();
    if (release != null && service.isNewer(currentVersion, release!.versionName, currentCode: currentCode, latestCode: release!.versionCode)) {
      status = AssistantUpdateStatus.available;
    } else {
      status = AssistantUpdateStatus.upToDate;
    }
    notifyListeners();
  }

  Future<void> downloadInBackground() async {
    final selected = release;
    if (selected == null) return;
    status = AssistantUpdateStatus.downloading;
    progress = 0;
    notifyListeners();
    try {
      apk = await service.download(selected.downloadUrl, onProgress: (value) {
        progress = value;
        notifyListeners();
      });
      status = AssistantUpdateStatus.ready;
    } catch (e) {
      error = 'Update download failed: $e';
      status = AssistantUpdateStatus.error;
    }
    notifyListeners();
  }

  Future<void> installNow() async {
    final file = apk;
    if (file == null || !await file.exists()) return;
    status = AssistantUpdateStatus.installing;
    notifyListeners();
    if (!await service.canInstall()) {
      await service.openInstallSettings();
      status = AssistantUpdateStatus.ready;
      notifyListeners();
      return;
    }
    if (!await service.install(file.path)) {
      error = 'Could not open the Android installer.';
      status = AssistantUpdateStatus.ready;
      notifyListeners();
    }
  }

  void dismiss() {
    if (status == AssistantUpdateStatus.available) {
      status = AssistantUpdateStatus.upToDate;
      notifyListeners();
    }
  }
}
