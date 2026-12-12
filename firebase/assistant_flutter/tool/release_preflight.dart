import 'dart:io';

const _requiredDefines = <String, String>{
  'FIREBASE_API_KEY': String.fromEnvironment('FIREBASE_API_KEY'),
  'FIREBASE_AUTH_DOMAIN': String.fromEnvironment('FIREBASE_AUTH_DOMAIN'),
  'FIREBASE_PROJECT_ID': String.fromEnvironment('FIREBASE_PROJECT_ID'),
  'FIREBASE_STORAGE_BUCKET': String.fromEnvironment('FIREBASE_STORAGE_BUCKET'),
  'FIREBASE_MESSAGING_SENDER_ID': String.fromEnvironment('FIREBASE_MESSAGING_SENDER_ID'),
  'FIREBASE_APP_ID': String.fromEnvironment('FIREBASE_APP_ID'),
};

void main() {
  final missing = _requiredDefines.entries
      .where((entry) => entry.value.trim().isEmpty)
      .map((entry) => entry.key)
      .toList();
  final appCheckDebug = const bool.fromEnvironment('APP_CHECK_DEBUG', defaultValue: false);
  final releaseBuild = const bool.fromEnvironment('dart.vm.product', defaultValue: false);

  if (missing.isNotEmpty) {
    stderr.writeln('Missing required Firebase release defines: ${missing.join(', ')}');
    exitCode = 2;
    return;
  }
  if (releaseBuild && appCheckDebug) {
    stderr.writeln('APP_CHECK_DEBUG must be false for a release build.');
    exitCode = 2;
    return;
  }
  stdout.writeln('Release configuration preflight passed for Firebase project ${_requiredDefines['FIREBASE_PROJECT_ID']}.');
}
