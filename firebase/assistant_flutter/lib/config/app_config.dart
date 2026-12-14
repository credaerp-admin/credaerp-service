import 'package:flutter/foundation.dart';

/// Public Firebase client configuration.
/// These values are not security credentials; authorization comes from Auth
/// Firestore membership rules provide authorization; these values are public
/// Firebase client configuration, not credentials.
class AppConfig {
  // Customer-facing receipt heading. This is the store's business name, not
  // the CredaERP product name. It can be provisioned per deployment with
  // --dart-define=ASSISTANT_BUSINESS_NAME="Business Name".
  static const businessName = String.fromEnvironment(
    'ASSISTANT_BUSINESS_NAME',
    defaultValue: 'CredaERP',
  );

  static String get assistantName => '$businessName Assistant';

  // These are public Firebase client values. They identify the CredaERP
  // project; Auth membership and Firestore rules provide authorization.
  // dart-defines can still override them for another environment.
  static const firebaseApiKey = String.fromEnvironment(
    'FIREBASE_API_KEY',
    defaultValue: 'AIzaSyB0pKVFeLN8uO1tvOHI23XN_VK-L65T85o',
  );
  static const firebaseAuthDomain = String.fromEnvironment(
    'FIREBASE_AUTH_DOMAIN',
    defaultValue: 'credaerp-ed384.firebaseapp.com',
  );
  static const firebaseProjectId = String.fromEnvironment(
    'FIREBASE_PROJECT_ID',
    defaultValue: 'credaerp-ed384',
  );
  static const firebaseStorageBucket = String.fromEnvironment(
    'FIREBASE_STORAGE_BUCKET',
    defaultValue: 'credaerp-ed384.firebasestorage.app',
  );
  static const firebaseMessagingSenderId = String.fromEnvironment(
    'FIREBASE_MESSAGING_SENDER_ID',
    defaultValue: '1046939787766',
  );
  static const firebaseAppId = String.fromEnvironment(
    'FIREBASE_APP_ID',
    defaultValue: '1:1046939787766:web:e652fa34d7449c28c027d7',
  );
  static const enableAppCheckDebug = bool.fromEnvironment(
    'APP_CHECK_DEBUG',
    defaultValue: false,
  );

  static bool get isConfigured => [
    firebaseApiKey,
    firebaseAuthDomain,
    firebaseProjectId,
    firebaseStorageBucket,
    firebaseMessagingSenderId,
    firebaseAppId,
  ].every((value) => value.trim().isNotEmpty);

  static void assertSafeConfiguration() {
    if (!isConfigured) {
      throw StateError(
        'CredaERP Assistant is not provisioned for this Firebase project',
      );
    }
    if (kReleaseMode && enableAppCheckDebug) {
      throw StateError('APP_CHECK_DEBUG cannot be enabled in a release build');
    }
  }
}
