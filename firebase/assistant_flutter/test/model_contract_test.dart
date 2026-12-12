import 'package:flutter_test/flutter_test.dart';
import 'package:credaerp_assistant/models/provisional_bill.dart';
import 'package:credaerp_assistant/services/assistant_api.dart';

void main() {
  test('serializes assistant sale price under the server contract', () {
    final bill = ProvisionalBill(
      requestId: '11111111-1111-4111-8111-111111111111',
      customerName: 'Customer',
      customerPhone: '9876543210',
      createdAt: DateTime.utc(2026, 1, 1),
      lines: const [
        ProvisionalLine(
          barcode: '890123',
          itemName: 'Shirt',
          quantity: 2,
          mrp: 1000,
          salePrice: 900,
          discountPercent: 10,
        ),
      ],
    );

    final payload = bill.toFirestoreJson(
      storeId: '22222222-2222-4222-8222-222222222222',
      deviceId: 'assistant-device-01',
      assistantUserId: 'assistant-a',
    );
    final line = (payload['lines'] as List).single as Map<String, dynamic>;

    expect(bill.subtotal, 1800);
    expect(bill.discount, 180);
    expect(bill.netAmount, 1620);
    expect(line['enteredSalePrice'], 900);
    expect(line.containsKey('salePrice'), isFalse);
    expect(payload['storeId'], '22222222-2222-4222-8222-222222222222');
    expect(payload['assistantUserId'], 'assistant-a');
    expect(payload['deviceId'], 'assistant-device-01');
  });

  test('binds only valid assistant claims to one store and device', () {
    final first = assistantBindingFromClaims({
      'role': 'assistant',
      'store_id': '22222222-2222-4222-8222-222222222222',
      'device_id': 'device-a',
    }, 'assistant-a');
    final second = assistantBindingFromClaims({
      'role': 'assistant',
      'store_id': '33333333-3333-4333-8333-333333333333',
      'device_id': 'device-b',
    }, 'assistant-b');

    expect(first?.storeId, isNot(second?.storeId));
    expect(first?.deviceId, 'device-a');
    expect(assistantBindingFromClaims({'role': 'owner', 'store_id': first!.storeId}, 'owner'), isNull);
    expect(assistantBindingFromClaims({'role': 'assistant', 'store_id': 'not-a-uuid', 'device_id': 'device'}, 'bad'), isNull);
  });

  test('preserves whole-bill discount in the offline queue and cloud payload', () {
    final bill = ProvisionalBill(
      requestId: '11111111-1111-4111-8111-111111111111',
      customerName: 'Customer',
      customerPhone: '',
      createdAt: DateTime.utc(2026, 1, 1),
      globalDiscountAmount: 50,
      lines: const [ProvisionalLine(barcode: '890123', itemName: 'Shirt', quantity: 1, mrp: 1000, salePrice: 900, discountPercent: 10)],
    );
    final restored = ProvisionalBill.decode(bill.encode());
    final payload = bill.toFirestoreJson(storeId: '22222222-2222-4222-8222-222222222222', deviceId: 'device', assistantUserId: 'assistant');
    expect(restored.globalDiscountAmount, 50);
    expect(payload['basketDiscountAmount'], 50);
    expect(bill.netAmount, 760);
  });
}
