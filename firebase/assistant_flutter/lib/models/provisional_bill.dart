import 'dart:convert';

class ProvisionalLine {
  const ProvisionalLine({required this.barcode, required this.itemName, required this.quantity, required this.mrp, required this.salePrice, required this.discountPercent});
  final String barcode, itemName;
  final int quantity;
  final double mrp, salePrice, discountPercent;
  double get amount => quantity * salePrice * (1 - discountPercent / 100);
  Map<String, dynamic> toJson() => {'barcode': barcode, 'itemName': itemName, 'quantity': quantity, 'mrp': mrp, 'enteredSalePrice': salePrice, 'discountPercent': discountPercent};
  factory ProvisionalLine.fromJson(Map<String, dynamic> j) => ProvisionalLine(barcode: j['barcode'] as String, itemName: j['itemName'] as String? ?? '', quantity: (j['quantity'] as num).toInt(), mrp: (j['mrp'] as num).toDouble(), salePrice: (j['enteredSalePrice'] as num? ?? j['salePrice'] as num).toDouble(), discountPercent: (j['discountPercent'] as num? ?? 0).toDouble());
}

class ProvisionalBill {
  const ProvisionalBill({required this.requestId, required this.customerName, required this.customerPhone, required this.lines, required this.createdAt, this.globalDiscountAmount = 0, this.blocked = false, this.error, this.status = 'PENDING', this.ownerMessage, this.invoiceNo, this.invoiceId, this.updatedAt});
  final String requestId, customerName, customerPhone;
  final List<ProvisionalLine> lines;
  final DateTime createdAt;
  final double globalDiscountAmount;
  final bool blocked;
  final String? error;
  final String status;
  final String? ownerMessage;
  final String? invoiceNo;
  final int? invoiceId;
  final DateTime? updatedAt;
  double get subtotal => lines.fold(0, (v, l) => v + l.quantity * l.salePrice);
  double get lineDiscount => lines.fold(0, (v, l) => v + l.quantity * l.salePrice * l.discountPercent / 100);
  double get discount => lineDiscount + globalDiscountAmount;
  double get netAmount => (subtotal - discount).clamp(0, double.infinity).toDouble();
  Map<String, dynamic> toStorageJson() => {'requestId': requestId, 'customerName': customerName, 'customerPhone': customerPhone, 'lines': lines.map((e) => e.toJson()).toList(), 'basketDiscountAmount': globalDiscountAmount, 'createdAt': createdAt.toUtc().toIso8601String(), 'blocked': blocked, 'error': error};
  Map<String, dynamic> toFirestoreJson({required String storeId, required String deviceId, required String assistantUserId}) => {
    'requestId': requestId,
    'storeId': storeId,
    'assistantUserId': assistantUserId,
    'deviceId': deviceId,
    'customerName': customerName,
    'customerPhone': customerPhone,
    'lines': lines.map((e) => e.toJson()).toList(),
    'subtotal': subtotal,
    'discountAmount': discount,
    'netAmount': netAmount,
    'basketDiscountAmount': globalDiscountAmount,
    'discountMode': globalDiscountAmount > 0 ? 'LINE_PERCENT_PLUS_BASKET_AMOUNT' : 'LINE_PERCENT',
    'status': 'PENDING',
    'capturedAt': createdAt.toUtc(),
    'createdAt': createdAt.toUtc(),
  };

  Map<String, dynamic> toFunctionJson(String tenantKey, String deviceId) => toFirestoreJson(
    storeId: tenantKey,
    deviceId: deviceId,
    assistantUserId: '',
  );
  String encode() => jsonEncode(toStorageJson());
  factory ProvisionalBill.decode(String value) => ProvisionalBill.fromJson(jsonDecode(value) as Map<String, dynamic>);
  factory ProvisionalBill.fromJson(Map<String, dynamic> j) => ProvisionalBill(requestId: j['requestId'] as String, customerName: j['customerName'] as String? ?? '', customerPhone: j['customerPhone'] as String? ?? '', lines: (j['lines'] as List).map((e) => ProvisionalLine.fromJson(Map<String, dynamic>.from(e as Map))).toList(), createdAt: DateTime.parse(j['createdAt'] as String), globalDiscountAmount: (j['basketDiscountAmount'] as num?)?.toDouble() ?? 0, blocked: j['blocked'] as bool? ?? false, error: j['error'] as String?);
  factory ProvisionalBill.fromFirestore(Map<String, dynamic> j) {
    DateTime dateValue(dynamic value) {
      if (value is DateTime) return value.toUtc();
      if (value is String) return DateTime.tryParse(value)?.toUtc() ?? DateTime.now().toUtc();
      try {
        final date = value.toDate();
        if (date is DateTime) return date.toUtc();
      } catch (_) {}
      return DateTime.now().toUtc();
    }
    final rawLines = j['lines'] is List ? j['lines'] as List : const [];
    return ProvisionalBill(
      requestId: '${j['requestId'] ?? ''}',
      customerName: '${j['customerName'] ?? ''}',
      customerPhone: '${j['customerPhone'] ?? ''}',
      lines: rawLines.map((e) => ProvisionalLine.fromJson(Map<String, dynamic>.from(e as Map))).toList(),
      createdAt: dateValue(j['capturedAt'] ?? j['createdAt']),
      globalDiscountAmount: (j['basketDiscountAmount'] as num?)?.toDouble() ?? 0,
      status: '${j['status'] ?? 'PENDING'}'.toUpperCase(),
      ownerMessage: (j['rejectionReason'] ?? j['lastError'] ?? j['ownerMessage'])?.toString(),
      invoiceNo: j['localInvoiceNo']?.toString(),
      invoiceId: (j['localInvoiceId'] as num?)?.toInt(),
      updatedAt: j['updatedAt'] == null ? null : dateValue(j['updatedAt']),
    );
  }
  ProvisionalBill copyWith({bool? blocked, String? error}) => ProvisionalBill(requestId: requestId, customerName: customerName, customerPhone: customerPhone, lines: lines, createdAt: createdAt, globalDiscountAmount: globalDiscountAmount, blocked: blocked ?? this.blocked, error: error ?? this.error, status: status, ownerMessage: ownerMessage, invoiceNo: invoiceNo, invoiceId: invoiceId, updatedAt: updatedAt);
}
