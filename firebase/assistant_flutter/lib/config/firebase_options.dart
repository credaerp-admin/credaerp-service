import 'package:flutter/foundation.dart';
import 'package:firebase_core/firebase_core.dart';
import 'app_config.dart';

/// Public Firebase application configuration for the CredaERP Assistant.
/// Store identity and authorization are resolved at runtime from Firebase
/// Authentication and Firestore membership documents.
class CredaFirebaseOptions {
  static FirebaseOptions get currentPlatform {
    switch (defaultTargetPlatform) {
      case TargetPlatform.android:
        return android;
      case TargetPlatform.iOS:
        return ios;
      case TargetPlatform.macOS:
        return ios;
      case TargetPlatform.windows:
      case TargetPlatform.linux:
      case TargetPlatform.fuchsia:
        return web;
    }
  }

  static const android = FirebaseOptions(
    apiKey: AppConfig.firebaseApiKey,
    appId: '1:1046939787766:android:7c788cee56773551c027d7',
    messagingSenderId: AppConfig.firebaseMessagingSenderId,
    projectId: AppConfig.firebaseProjectId,
    storageBucket: AppConfig.firebaseStorageBucket,
  );

  static const ios = FirebaseOptions(
    apiKey: AppConfig.firebaseApiKey,
    appId: '1:1046939787766:ios:534d41f03643fb8dc027d7',
    messagingSenderId: AppConfig.firebaseMessagingSenderId,
    projectId: AppConfig.firebaseProjectId,
    storageBucket: AppConfig.firebaseStorageBucket,
    iosBundleId: 'com.saitech.credaerp.credaerpAssistant',
  );

  static const web = FirebaseOptions(
    apiKey: AppConfig.firebaseApiKey,
    appId: AppConfig.firebaseAppId,
    messagingSenderId: AppConfig.firebaseMessagingSenderId,
    projectId: AppConfig.firebaseProjectId,
    authDomain: AppConfig.firebaseAuthDomain,
    storageBucket: AppConfig.firebaseStorageBucket,
    measurementId: '',
  );
}
