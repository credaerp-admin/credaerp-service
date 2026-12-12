import 'dart:io';
import 'package:flutter/services.dart';
import 'package:pdf/pdf.dart';
import 'package:pdf/widgets.dart' as pw;
import 'package:printing/printing.dart';
import '../config/app_config.dart';
import '../models/provisional_bill.dart';

class ProvisionalDocument {
  static const _whatsapp = MethodChannel('credaerp/whatsapp');

  static Future<void> share(ProvisionalBill bill) async {
    final bytes = await _buildPdf(bill);
    final filename = _filename(bill);
    final phone = _phone(bill.customerPhone);
    if (Platform.isAndroid && phone.isNotEmpty) {
      try {
        await _whatsapp.invokeMethod('shareProvisionalPdf', {
          'bytes': bytes,
          'filename': filename,
          'phone': phone,
          'message':
              'Please find your provisional bill from ${AppConfig.businessName}.',
        });
        return;
      } on PlatformException {
        // Fall back to the platform share sheet if WhatsApp is unavailable.
      }
    }
    await Printing.sharePdf(bytes: bytes, filename: filename);
  }

  static Future<Uint8List> _buildPdf(ProvisionalBill bill) async {
    final document = pw.Document();
    final page = PdfPageFormat(
      80 * PdfPageFormat.mm,
      190 * PdfPageFormat.mm,
      marginAll: 5 * PdfPageFormat.mm,
    );
    final body = pw.TextStyle(fontSize: 8);
    final bold = pw.TextStyle(fontSize: 8, fontWeight: pw.FontWeight.bold);
    // The built-in PDF font does not contain the Indian rupee glyph. "Rs."
    // keeps the customer PDF readable on every Android/WhatsApp viewer.
    String money(double value) => 'Rs. ${value.toStringAsFixed(2)}';
    String dateText(DateTime value) {
      final local = value.toLocal();
      String two(int number) => number.toString().padLeft(2, '0');
      return '${local.day.toString().padLeft(2, '0')}-${two(local.month)}-${local.year} ${two(local.hour)}:${two(local.minute)}';
    }

    document.addPage(
      pw.MultiPage(
        pageFormat: page,
        margin: const pw.EdgeInsets.symmetric(horizontal: 3, vertical: 5),
        build: (_) => [
          pw.Center(
            child: pw.Text(
              AppConfig.businessName,
              style: pw.TextStyle(fontSize: 15, fontWeight: pw.FontWeight.bold),
            ),
          ),
          pw.SizedBox(height: 3),
          pw.Center(child: pw.Text('PROVISIONAL SALE ESTIMATE', style: bold)),
          pw.SizedBox(height: 6),
          pw.Divider(),
          pw.Text('PROVISIONAL BILL - NOT A TAX INVOICE', style: bold),
          pw.Text(
            'Customer: ${bill.customerName.isEmpty ? 'Walk-in Customer' : bill.customerName}',
            style: body,
          ),
          if (bill.customerPhone.isNotEmpty)
            pw.Text('Mobile: ${bill.customerPhone}', style: body),
          pw.Text('Date: ${dateText(bill.createdAt)}', style: body),
          pw.SizedBox(height: 5),
          pw.Divider(),
          pw.Row(
            children: [
              pw.Expanded(flex: 5, child: pw.Text('Item / No.', style: bold)),
              pw.Expanded(
                flex: 2,
                child: pw.Text(
                  'Rate',
                  style: bold,
                  textAlign: pw.TextAlign.right,
                ),
              ),
              pw.Expanded(
                flex: 2,
                child: pw.Text(
                  'Amount',
                  style: bold,
                  textAlign: pw.TextAlign.right,
                ),
              ),
            ],
          ),
          pw.Divider(),
          ...bill.lines.map(
            (line) => pw.Padding(
              padding: const pw.EdgeInsets.symmetric(vertical: 3),
              child: pw.Row(
                crossAxisAlignment: pw.CrossAxisAlignment.start,
                children: [
                  pw.Expanded(
                    flex: 5,
                    child: pw.Text(
                      '${line.itemName.isEmpty ? 'Item' : line.itemName}\n${line.barcode}  (x${line.quantity})',
                      style: body,
                    ),
                  ),
                  pw.Expanded(
                    flex: 2,
                    child: pw.Text(
                      money(line.salePrice),
                      style: body,
                      textAlign: pw.TextAlign.right,
                    ),
                  ),
                  pw.Expanded(
                    flex: 2,
                    child: pw.Text(
                      money(line.amount),
                      style: body,
                      textAlign: pw.TextAlign.right,
                    ),
                  ),
                ],
              ),
            ),
          ),
          pw.Divider(),
          pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text('Subtotal', style: bold),
              pw.Text(money(bill.subtotal), style: bold),
            ],
          ),
          pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text('Product discounts', style: body),
              pw.Text(money(bill.lineDiscount), style: body),
            ],
          ),
          if (bill.globalDiscountAmount > 0)
            pw.Row(
              mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
              children: [
                pw.Text('Basket discount (cash)', style: body),
                pw.Text(money(bill.globalDiscountAmount), style: body),
              ],
            ),
          pw.SizedBox(height: 4),
          pw.Row(
            mainAxisAlignment: pw.MainAxisAlignment.spaceBetween,
            children: [
              pw.Text(
                'PROVISIONAL TOTAL',
                style: pw.TextStyle(
                  fontSize: 11,
                  fontWeight: pw.FontWeight.bold,
                ),
              ),
              pw.Text(
                money(bill.netAmount),
                style: pw.TextStyle(
                  fontSize: 11,
                  fontWeight: pw.FontWeight.bold,
                ),
              ),
            ],
          ),
          pw.SizedBox(height: 10),
          pw.Center(
            child: pw.Text(
              'Thank you for shopping with us. This estimate will be updated after confirmation.',
              style: body,
              textAlign: pw.TextAlign.center,
            ),
          ),
        ],
      ),
    );
    return document.save();
  }

  static String _filename(ProvisionalBill bill) {
    final local = bill.createdAt.toLocal();
    String two(int value) => value.toString().padLeft(2, '0');
    final stamp =
        '${local.year}${two(local.month)}${two(local.day)}-${two(local.hour)}${two(local.minute)}${two(local.second)}';
    return 'CredaERP-Assistant-Provisional-$stamp-${bill.requestId.split('-').first.toUpperCase()}.pdf';
  }

  static String _phone(String value) {
    var digits = value.replaceAll(RegExp(r'[^0-9]'), '');
    if (digits.startsWith('00')) digits = digits.substring(2);
    // CredaERP's retail customers commonly enter Indian 10-digit numbers.
    // WhatsApp requires the country code for a direct chat target.
    if (digits.length == 10) digits = '91$digits';
    return digits;
  }
}
