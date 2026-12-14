import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:firebase_auth/firebase_auth.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import '../models/provisional_bill.dart';

class AssistantBinding {
  const AssistantBinding({required this.storeId, required this.deviceId, required this.uid});
  final String storeId;
  final String deviceId;
  final String uid;
}

final _storeIdPattern = RegExp(
  r'^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$',
  caseSensitive: false,
);

String? normalizeStoreId(String value) {
  final normalized = value.trim().toLowerCase();
  return _storeIdPattern.hasMatch(normalized) ? normalized : null;
}

class AssistantStoreAccessException implements Exception {
  const AssistantStoreAccessException(this.message);
  final String message;

  @override
  String toString() => message;
}

AssistantBinding? assistantBindingFromClaims(
  Map<String, dynamic> claims,
  String uid,
) {
  final storeId = claims['store_id'];
  final deviceId = claims['device_id'];
  if (claims['role'] != 'assistant' && claims['role'] != 'owner'
      || storeId is! String
      || normalizeStoreId(storeId) == null
      || deviceId is! String
      || deviceId.trim().isEmpty) {
    return null;
  }
  return AssistantBinding(storeId: storeId, deviceId: deviceId, uid: uid);
}

AssistantBinding? assistantBindingFromMembership(
  Map<String, dynamic> data,
  String uid,
  String storeId,
) {
  final deviceId = data['deviceId'];
  if ((data['role'] != 'assistant' && data['role'] != 'owner') || data['active'] != true ||
      deviceId is! String || deviceId.trim().isEmpty) {
    return null;
  }
  return AssistantBinding(storeId: storeId, deviceId: deviceId.trim(), uid: uid);
}

class AssistantApi {
  final FirebaseFirestore firestore = FirebaseFirestore.instance;
  final FirebaseAuth auth = FirebaseAuth.instance;
  final FlutterSecureStorage _secureStorage = const FlutterSecureStorage(
    aOptions: AndroidOptions(encryptedSharedPreferences: true),
    iOptions: IOSOptions(accessibility: KeychainAccessibility.first_unlock_this_device),
  );
  static const _storeIdKey = 'credaerp_assistant_store_id';
  String? selectedStoreId;
  Stream<User?> get authState => auth.authStateChanges();
  Future<void> sendPasswordReset(String email) async {
    final value = email.trim();
    if (value.isEmpty || !value.contains('@')) {
      throw const AssistantStoreAccessException('Enter the assistant email address first.');
    }
    await auth.sendPasswordResetEmail(email: value);
  }

  Future<void> signIn(String email, String password, String storeId) async {
    final normalizedStoreId = normalizeStoreId(storeId);
    if (normalizedStoreId == null) {
      throw const AssistantStoreAccessException('Enter the Store ID provided by the owner.');
    }
    selectedStoreId = normalizedStoreId;
    // Do not let a previously cached Firebase account appear under a newly
    // entered store ID. The membership check below is always store-scoped.
    if (auth.currentUser != null) await auth.signOut();
    try {
      await auth.signInWithEmailAndPassword(email: email.trim(), password: password);
      final binding = await verifyAssistantBinding();
      if (binding == null) {
        throw const AssistantStoreAccessException(
          'This Firebase account is not an active mobile user for that store.',
        );
      }
      await _secureStorage.write(key: _storeIdKey, value: normalizedStoreId);
    } catch (_) {
      // Membership reads are intentionally denied by Firestore rules for
      // other stores. Always clear the session after any failed binding
      // check, including that permission-denied response.
      await auth.signOut();
      selectedStoreId = null;
      await _secureStorage.delete(key: _storeIdKey);
      rethrow;
    }
  }
  Future<void> signOut() async {
    selectedStoreId = null;
    await _secureStorage.delete(key: _storeIdKey);
    await auth.signOut();
  }
  Future<AssistantBinding?> verifyAssistantBinding() async {
    final user = auth.currentUser;
    final storeId = selectedStoreId ??= await _secureStorage.read(key: _storeIdKey);
    if (user == null || storeId == null || normalizeStoreId(storeId) == null) return null;
    final snapshot = await firestore.doc('stores/$storeId/members/${user.uid}').get();
    if (!snapshot.exists) return null;
    return assistantBindingFromMembership(snapshot.data()!, user.uid, storeId);
  }
  Future<void> submit(ProvisionalBill bill, AssistantBinding binding) async {
    final ref = firestore.doc('stores/${binding.storeId}/assistantBills/${bill.requestId}');
    final payload = bill.toFirestoreJson(storeId: binding.storeId, deviceId: binding.deviceId, assistantUserId: binding.uid);
    payload['assistantEmail'] = auth.currentUser?.email ?? '';
    final existing = await ref.get();
    if (existing.exists) {
      if (existing.data()?['assistantUserId'] != binding.uid || existing.data()?['deviceId'] != binding.deviceId) {
        throw StateError('This request ID is already used by another assistant device');
      }
    } else {
      try {
        await ref.set(payload);
      } on FirebaseException catch (e) {
        if (e.code != 'already-exists') rethrow;
      }
      return;
    }
  }

  Future<List<ProvisionalBill>> listMyBills(AssistantBinding binding, {int limit = 50}) async {
    final user = auth.currentUser;
    if (user == null || user.uid != binding.uid) {
      throw const AssistantStoreAccessException('Assistant session is no longer active.');
    }
    final snapshot = await firestore
        .collection('stores/${binding.storeId}/assistantBills')
        .where('assistantUserId', isEqualTo: binding.uid)
        .limit(limit.clamp(1, 100))
        .get();
    final bills = snapshot.docs
        .map((doc) => ProvisionalBill.fromFirestore({...doc.data(), 'requestId': doc.id}))
        .toList();
    bills.sort((a, b) => b.createdAt.compareTo(a.createdAt));
    return bills;
  }
}
