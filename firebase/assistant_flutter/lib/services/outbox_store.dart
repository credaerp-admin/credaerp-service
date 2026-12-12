import 'dart:convert';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import '../models/provisional_bill.dart';

class OutboxStore {
  OutboxStore({required this.tenantKey, required this.deviceId});
  final String tenantKey;
  final String deviceId;
  String get _key => 'credaerp_assistant_outbox_v2_${tenantKey}_$deviceId';
  String get _legacyKey =>
      'credaerp_retail_assistant_outbox_v2_${tenantKey}_$deviceId';
  final FlutterSecureStorage _storage = const FlutterSecureStorage(
    aOptions: AndroidOptions(encryptedSharedPreferences: true),
    iOptions: IOSOptions(
      accessibility: KeychainAccessibility.first_unlock_this_device,
    ),
  );
  Future<List<ProvisionalBill>> all() async {
    var raw = await _storage.read(key: _key);
    // Preserve bills created by the earlier retail-labelled build when the
    // same installation is upgraded to the business-neutral Assistant app.
    if (raw == null || raw.trim().isEmpty) {
      raw = await _storage.read(key: _legacyKey);
      if (raw != null && raw.trim().isNotEmpty) {
        await _storage.write(key: _key, value: raw);
        await _storage.delete(key: _legacyKey);
      }
    }
    if (raw == null || raw.trim().isEmpty) return [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) {
        throw const FormatException('Outbox must be a list');
      }
      final bills = <ProvisionalBill>[];
      for (final entry in decoded) {
        if (entry is! Map) {
          throw const FormatException('Outbox entry must be an object');
        }
        bills.add(ProvisionalBill.fromJson(Map<String, dynamic>.from(entry)));
      }
      return bills;
    } on FormatException {
      // A corrupted local queue must not prevent the assistant from opening.
      // Keep the payload isolated to this store/device namespace and require
      // the operator to recreate the affected provisional bills.
      await _storage.delete(key: _key);
      return [];
    } on TypeError {
      await _storage.delete(key: _key);
      return [];
    } on RangeError {
      await _storage.delete(key: _key);
      return [];
    }
  }

  Future<void> _save(List<ProvisionalBill> bills) => _storage.write(
    key: _key,
    value: jsonEncode(bills.map((e) => e.toStorageJson()).toList()),
  );
  Future<void> put(ProvisionalBill bill) async {
    final bills = await all();
    bills.removeWhere((e) => e.requestId == bill.requestId);
    bills.add(bill);
    await _save(bills);
  }

  Future<void> remove(String id) async {
    final bills = await all();
    bills.removeWhere((e) => e.requestId == id);
    await _save(bills);
  }

  Future<void> markBlocked(ProvisionalBill bill, String error) async =>
      put(bill.copyWith(blocked: true, error: error));
}
