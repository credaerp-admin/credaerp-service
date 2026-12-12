import 'dart:io';
import 'package:credaerp_assistant/models/provisional_bill.dart';

void main() {
  final bill = ProvisionalBill(
    requestId: 'request-1',
    customerName: 'Asha',
    customerPhone: '9999999999',
    createdAt: DateTime.utc(2026, 1, 1),
    lines: const [
      ProvisionalLine(
        barcode: '8901',
        itemName: 'Shirt',
        quantity: 2,
        mrp: 1000,
        salePrice: 900,
        discountPercent: 10,
      ),
    ],
  );
  if (ProvisionalBill.decode(bill.encode()).netAmount != 1620) {
    throw StateError('Provisional bill total contract failed');
  }
  final payload = bill.toFirestoreJson(storeId: 'tenant-1', deviceId: 'device-1', assistantUserId: 'assistant-1');
  if (payload['storeId'] != 'tenant-1' || payload['deviceId'] != 'device-1') {
    throw StateError('Tenant/device binding contract failed');
  }
  final line = (payload['lines'] as List).single as Map<String, dynamic>;
  if (line['enteredSalePrice'] != 900.0 || line.containsKey('salePrice')) {
    throw StateError('Sale price field contract failed');
  }
  stdout.writeln('Flutter retail assistant model contract checks passed');
}
