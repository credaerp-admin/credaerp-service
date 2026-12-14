import 'dart:async';

import 'package:firebase_app_check/firebase_app_check.dart';
import 'package:firebase_auth/firebase_auth.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:local_auth/local_auth.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import 'package:provider/provider.dart';
import 'package:uuid/uuid.dart';

import 'config/app_config.dart';
import 'config/firebase_options.dart';
import 'models/provisional_bill.dart';
import 'services/assistant_api.dart';
import 'services/outbox_store.dart';
import 'services/provisional_document.dart';
import 'providers/update_provider.dart';

const _brandGreen = Color(0xff0f766e);
const _brandNavy = Color(0xff123047);

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  AppConfig.assertSafeConfiguration();
  await Firebase.initializeApp(options: CredaFirebaseOptions.currentPlatform);
  await FirebaseAppCheck.instance.activate(
    providerAndroid: AppConfig.enableAppCheckDebug
        ? const AndroidDebugProvider()
        : const AndroidPlayIntegrityProvider(),
    providerApple: AppConfig.enableAppCheckDebug
        ? const AppleDebugProvider()
        : const AppleDeviceCheckProvider(),
  );
  runApp(const AssistantApp());
}

class AssistantApp extends StatefulWidget {
  const AssistantApp({super.key});

  @override
  State<AssistantApp> createState() => _AssistantAppState();
}

class _AssistantAppState extends State<AssistantApp> {
  final api = AssistantApi();
  final updates = AssistantUpdateProvider();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => updates.check());
  }

  @override
  void dispose() {
    updates.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final scheme = ColorScheme.fromSeed(
      seedColor: _brandGreen,
      brightness: Brightness.light,
    );
    return ChangeNotifierProvider.value(
      value: updates,
      child: MaterialApp(
      title: AppConfig.assistantName,
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: scheme,
        scaffoldBackgroundColor: const Color(0xfff6f8f9),
        fontFamily: 'sans',
        appBarTheme: const AppBarTheme(
          backgroundColor: Colors.transparent,
          foregroundColor: _brandNavy,
          elevation: 0,
          centerTitle: false,
        ),
        inputDecorationTheme: InputDecorationTheme(
          filled: true,
          fillColor: Colors.white,
          border: OutlineInputBorder(
            borderRadius: BorderRadius.circular(14),
            borderSide: BorderSide(color: scheme.outlineVariant),
          ),
          enabledBorder: OutlineInputBorder(
            borderRadius: BorderRadius.circular(14),
            borderSide: BorderSide(color: scheme.outlineVariant),
          ),
          focusedBorder: OutlineInputBorder(
            borderRadius: BorderRadius.circular(14),
            borderSide: BorderSide(color: scheme.primary, width: 2),
          ),
          contentPadding: const EdgeInsets.symmetric(
            horizontal: 16,
            vertical: 15,
          ),
        ),
        cardTheme: CardThemeData(
          color: Colors.white,
          elevation: 0,
          margin: EdgeInsets.zero,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(20),
          ),
        ),
        filledButtonTheme: FilledButtonThemeData(
          style: FilledButton.styleFrom(
            minimumSize: const Size(0, 52),
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(14),
            ),
            textStyle: const TextStyle(fontWeight: FontWeight.w700),
          ),
        ),
      ),
      builder: (context, child) => Stack(
        children: [child!, const _AssistantUpdateOverlay()],
      ),
      home: StreamBuilder<User?>(
        stream: api.authState,
        builder: (context, snapshot) =>
            snapshot.data == null ? LoginPage(api: api) : AppLockGate(api: api),
      ),
      ),
    );
  }
}

class _AssistantUpdateOverlay extends StatelessWidget {
  const _AssistantUpdateOverlay();

  @override
  Widget build(BuildContext context) {
    final update = context.watch<AssistantUpdateProvider>();
    if (update.status == AssistantUpdateStatus.available && update.release != null) {
      return Positioned(
        left: 16,
        right: 16,
        bottom: 18,
        child: Card(
          elevation: 8,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 10, 14),
            child: Row(
              children: [
                const Icon(Icons.system_update_rounded, color: _brandGreen),
                const SizedBox(width: 12),
                Expanded(child: Text('New ${AppConfig.assistantName} update is available (${update.release!.versionName}).')),
                TextButton(onPressed: update.dismiss, child: const Text('Later')),
                FilledButton(
                  onPressed: update.downloadInBackground,
                  child: const Text('Download'),
                ),
              ],
            ),
          ),
        ),
      );
    }
    if (update.status == AssistantUpdateStatus.downloading) {
      return Positioned(
        left: 16,
        right: 16,
        bottom: 18,
        child: Card(
          child: Padding(
            padding: const EdgeInsets.all(14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('Downloading update… ${(update.progress * 100).round()}%'),
                const SizedBox(height: 8),
                LinearProgressIndicator(value: update.progress == 0 ? null : update.progress),
              ],
            ),
          ),
        ),
      );
    }
    if (update.status == AssistantUpdateStatus.ready) {
      return Positioned(
        left: 16,
        right: 16,
        bottom: 18,
        child: Card(
          child: ListTile(
            leading: const Icon(Icons.download_done_rounded, color: _brandGreen),
            title: const Text('Update downloaded'),
            subtitle: const Text('Install it when convenient.'),
            trailing: FilledButton(onPressed: update.installNow, child: const Text('Install')),
          ),
        ),
      );
    }
    return const SizedBox.shrink();
  }
}

/// Firebase Auth intentionally stays signed in so the assistant does not ask
/// for Store ID, email and password on every launch. The phone's secure lock
/// is the second factor for access to the locally logged-in assistant session.
class AppLockGate extends StatefulWidget {
  const AppLockGate({super.key, required this.api});

  final AssistantApi api;

  @override
  State<AppLockGate> createState() => _AppLockGateState();
}

class _AppLockGateState extends State<AppLockGate> with WidgetsBindingObserver {
  final LocalAuthentication _localAuth = LocalAuthentication();
  bool unlocked = false;
  bool authenticating = false;
  String? error;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    WidgetsBinding.instance.addPostFrameCallback((_) => unlock());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.detached) {
      if (mounted) setState(() => unlocked = false);
    } else if (state == AppLifecycleState.resumed && !unlocked) {
      unlock();
    }
  }

  Future<void> unlock() async {
    if (authenticating ||
        !mounted ||
        FirebaseAuth.instance.currentUser == null) {
      return;
    }
    setState(() {
      authenticating = true;
      error = null;
    });
    try {
      final supported = await _localAuth.isDeviceSupported();
      final canCheck = await _localAuth.canCheckBiometrics;
      if (!supported && !canCheck) {
        throw StateError(
          'Set a screen lock, PIN, pattern or biometric on this phone before using CredaERP Assistant.',
        );
      }
      final success = await _localAuth.authenticate(
        localizedReason: 'Unlock CredaERP Assistant',
        options: const AuthenticationOptions(
          biometricOnly: false,
          stickyAuth: true,
          useErrorDialogs: true,
        ),
      );
      if (mounted && success) setState(() => unlocked = true);
    } catch (e) {
      if (mounted) {
        setState(() => error = e.toString().replaceFirst('Bad state: ', ''));
      }
    } finally {
      if (mounted) setState(() => authenticating = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    if (unlocked) return AssistantGate(api: widget.api);
    return Scaffold(
      body: Center(
        child: Padding(
          padding: const EdgeInsets.all(28),
          child: _StatusCard(
            icon: Icons.fingerprint,
            title: 'Unlock CredaERP Assistant',
            message:
                error ??
                'Use this phone’s biometric, PIN, pattern or screen lock to continue.',
            action: FilledButton.icon(
              onPressed: authenticating ? null : unlock,
              icon: const Icon(Icons.lock_open),
              label: Text(
                authenticating ? 'Waiting for unlock…' : 'Unlock app',
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class AssistantGate extends StatefulWidget {
  const AssistantGate({super.key, required this.api});

  final AssistantApi api;

  @override
  State<AssistantGate> createState() => _AssistantGateState();
}

class _AssistantGateState extends State<AssistantGate> {
  bool checking = true;
  AssistantBinding? binding;

  @override
  void initState() {
    super.initState();
    verify();
  }

  Future<void> verify() async {
    AssistantBinding? verified;
    try {
      verified = await widget.api.verifyAssistantBinding();
    } catch (_) {
      verified = null;
    }
    if (verified == null) await widget.api.signOut();
    if (!mounted) return;
    setState(() {
      binding = verified;
      checking = false;
    });
  }

  @override
  Widget build(BuildContext context) {
    if (checking) {
      return const Scaffold(body: Center(child: CircularProgressIndicator()));
    }
    final activeBinding = binding;
    if (activeBinding == null) {
      return Scaffold(
        body: Center(
          child: Padding(
            padding: const EdgeInsets.all(28),
            child: _StatusCard(
              icon: Icons.lock_outline,
              title: 'Device not provisioned',
              message:
                  'This assistant account is not registered for an active store device.',
              action: FilledButton.tonal(
                onPressed: widget.api.signOut,
                child: const Text('Sign out'),
              ),
            ),
          ),
        ),
      );
    }
    return BillingPage(
      api: widget.api,
      binding: activeBinding,
      outbox: OutboxStore(
        tenantKey: activeBinding.storeId,
        deviceId: activeBinding.deviceId,
      ),
    );
  }
}

class LoginPage extends StatefulWidget {
  const LoginPage({super.key, required this.api});

  final AssistantApi api;

  @override
  State<LoginPage> createState() => _LoginPageState();
}

class _LoginPageState extends State<LoginPage> {
  final formKey = GlobalKey<FormState>();
  final email = TextEditingController();
  final password = TextEditingController();
  final storeId = TextEditingController();
  bool busy = false;
  bool obscurePassword = true;
  String? error;

  @override
  void dispose() {
    email.dispose();
    password.dispose();
    storeId.dispose();
    super.dispose();
  }

  Future<void> login() async {
    if (!(formKey.currentState?.validate() ?? false)) return;
    FocusScope.of(context).unfocus();
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await widget.api.signIn(email.text, password.text, storeId.text);
    } on FirebaseAuthException catch (e) {
      if (mounted) setState(() => error = _friendlyAuthError(e));
    } on AssistantStoreAccessException catch (e) {
      if (mounted) setState(() => error = e.message);
    } catch (_) {
      if (mounted) {
        setState(
          () => error =
              'Could not verify this store. Check your connection and try again.',
        );
      }
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> resetPassword() async {
    final value = email.text.trim();
    if (value.isEmpty || !value.contains('@')) {
      setState(() => error = 'Enter the assistant email address first.');
      return;
    }
    try {
      await widget.api.sendPasswordReset(value);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text(
            'Password reset email sent. Check the inbox and spam folder.',
          ),
        ),
      );
    } on FirebaseAuthException catch (e) {
      if (mounted) setState(() => error = _friendlyAuthError(e));
    } on AssistantStoreAccessException catch (e) {
      if (mounted) setState(() => error = e.message);
    } catch (_) {
      if (mounted) {
        setState(
          () => error =
              'Could not send the reset email. Check your connection and email address.',
        );
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Scaffold(
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 460),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Container(
                    width: 68,
                    height: 68,
                    decoration: BoxDecoration(
                      gradient: const LinearGradient(
                        colors: [_brandGreen, _brandNavy],
                        begin: Alignment.topLeft,
                        end: Alignment.bottomRight,
                      ),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: const Icon(
                      Icons.storefront_rounded,
                      color: Colors.white,
                      size: 34,
                    ),
                  ),
                  const SizedBox(height: 14),
                  Text(
                    AppConfig.assistantName,
                    style: Theme.of(context).textTheme.titleLarge?.copyWith(
                      fontWeight: FontWeight.w800,
                      color: _brandNavy,
                    ),
                  ),
                  const SizedBox(height: 26),
                  Text(
                    'Welcome back',
                    style: Theme.of(context).textTheme.headlineMedium?.copyWith(
                      fontWeight: FontWeight.w800,
                      color: _brandNavy,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    'Sign in to ${AppConfig.businessName}. Store ID is required so this app can safely support multiple stores.',
                    style: Theme.of(context).textTheme.bodyLarge?.copyWith(
                      color: colors.onSurfaceVariant,
                    ),
                  ),
                  const SizedBox(height: 28),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(20),
                      child: Form(
                        key: formKey,
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            Text(
                              '${AppConfig.assistantName} sign in',
                              style: Theme.of(context).textTheme.titleLarge
                                  ?.copyWith(fontWeight: FontWeight.w700),
                            ),
                            const SizedBox(height: 18),
                            TextFormField(
                              controller: storeId,
                              textInputAction: TextInputAction.next,
                              decoration: const InputDecoration(
                                labelText: 'Store ID',
                                prefixIcon: Icon(Icons.store_rounded),
                                helperText:
                                    'Use the store ID provided by the owner',
                              ),
                              validator: (value) =>
                                  value == null ||
                                      normalizeStoreId(value) == null
                                  ? 'Enter a valid store ID'
                                  : null,
                            ),
                            const SizedBox(height: 14),
                            TextFormField(
                              controller: email,
                              keyboardType: TextInputType.emailAddress,
                              textInputAction: TextInputAction.next,
                              autofillHints: const [
                                AutofillHints.username,
                                AutofillHints.email,
                              ],
                              decoration: const InputDecoration(
                                labelText: 'Assistant email',
                                prefixIcon: Icon(Icons.alternate_email_rounded),
                              ),
                              validator: (value) =>
                                  value == null || !value.contains('@')
                                  ? 'Enter a valid email address'
                                  : null,
                            ),
                            const SizedBox(height: 14),
                            TextFormField(
                              controller: password,
                              obscureText: obscurePassword,
                              textInputAction: TextInputAction.done,
                              onFieldSubmitted: (_) => login(),
                              autofillHints: const [AutofillHints.password],
                              decoration: InputDecoration(
                                labelText: 'Password',
                                prefixIcon: const Icon(
                                  Icons.lock_outline_rounded,
                                ),
                                suffixIcon: IconButton(
                                  tooltip: obscurePassword
                                      ? 'Show password'
                                      : 'Hide password',
                                  onPressed: () => setState(
                                    () => obscurePassword = !obscurePassword,
                                  ),
                                  icon: Icon(
                                    obscurePassword
                                        ? Icons.visibility_outlined
                                        : Icons.visibility_off_outlined,
                                  ),
                                ),
                              ),
                              validator: (value) =>
                                  value == null || value.isEmpty
                                  ? 'Enter your password'
                                  : null,
                            ),
                            if (error != null) ...[
                              const SizedBox(height: 14),
                              _InlineMessage(message: error!, error: true),
                            ],
                            const SizedBox(height: 20),
                            FilledButton.icon(
                              onPressed: busy ? null : login,
                              icon: busy
                                  ? const SizedBox.square(
                                      dimension: 18,
                                      child: CircularProgressIndicator(
                                        strokeWidth: 2,
                                        color: Colors.white,
                                      ),
                                    )
                                  : const Icon(Icons.login_rounded),
                              label: Text(
                                busy ? 'Signing in…' : 'Sign in securely',
                              ),
                            ),
                            Align(
                              alignment: Alignment.centerRight,
                              child: TextButton(
                                onPressed: busy ? null : resetPassword,
                                child: const Text('Forgot password?'),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 18),
                  Row(
                    children: [
                      Icon(
                        Icons.verified_user_outlined,
                        size: 18,
                        color: colors.primary,
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          'Your store access is protected by CredaERP security controls.',
                          style: Theme.of(context).textTheme.bodySmall
                              ?.copyWith(color: colors.onSurfaceVariant),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class BillingPage extends StatefulWidget {
  const BillingPage({
    super.key,
    required this.api,
    required this.binding,
    required this.outbox,
  });

  final AssistantApi api;
  final AssistantBinding binding;
  final OutboxStore outbox;

  @override
  State<BillingPage> createState() => _BillingPageState();
}

class _BillingPageState extends State<BillingPage> with WidgetsBindingObserver {
  final formKey = GlobalKey<FormState>();
  final name = TextEditingController();
  final phone = TextEditingController();
  final barcode = TextEditingController();
  final item = TextEditingController();
  final qty = TextEditingController(text: '1');
  final mrp = TextEditingController(text: '0');
  final sale = TextEditingController(text: '0');
  final discount = TextEditingController(text: '0');
  final basketDiscount = TextEditingController(text: '0');
  final barcodeFocus = FocusNode();
  final itemFocus = FocusNode();
  final qtyFocus = FocusNode();
  final mrpFocus = FocusNode();
  final saleFocus = FocusNode();
  final discountFocus = FocusNode();

  final lines = <ProvisionalLine>[];
  Timer? syncTimer;
  bool busy = false;
  int pending = 0;
  List<ProvisionalBill> history = const [];
  bool historyBusy = false;
  String? message;
  bool messageIsError = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    syncTimer = Timer.periodic(const Duration(seconds: 30), (_) => flush());
    refresh();
    loadHistory();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) flush();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    syncTimer?.cancel();
    for (final controller in [
      name,
      phone,
      barcode,
      item,
      qty,
      mrp,
      sale,
      discount,
      basketDiscount,
    ]) {
      controller.dispose();
    }
    for (final focus in [
      barcodeFocus,
      itemFocus,
      qtyFocus,
      mrpFocus,
      saleFocus,
      discountFocus,
    ]) {
      focus.dispose();
    }
    super.dispose();
  }

  Future<int> refresh() async {
    try {
      final count = (await widget.outbox.all()).length;
      if (mounted) setState(() => pending = count);
      return count;
    } catch (_) {
      if (mounted) {
        _showMessage(
          'Secure storage is temporarily unavailable. Your queue was not changed.',
          error: true,
        );
      }
      return pending;
    }
  }

  Future<void> loadHistory() async {
    if (historyBusy || !mounted) return;
    setState(() => historyBusy = true);
    try {
      final result = await widget.api.listMyBills(widget.binding);
      if (mounted) setState(() => history = result);
    } on FirebaseException catch (e) {
      if (mounted) {
        _showMessage(
          'Could not load bill history: ${e.message ?? e.code}',
          error: true,
        );
      }
    } catch (_) {
      if (mounted) {
        _showMessage('Bill history is temporarily unavailable.', error: true);
      }
    } finally {
      if (mounted) setState(() => historyBusy = false);
    }
  }

  double number(TextEditingController controller) =>
      double.tryParse(controller.text.trim()) ?? 0;

  void _showMessage(String value, {bool error = false}) {
    if (!mounted) return;
    setState(() {
      message = value;
      messageIsError = error;
    });
  }

  void addLine() {
    final quantity = int.tryParse(qty.text.trim()) ?? 0;
    final enteredMrp = number(mrp);
    final enteredSale = number(sale);
    final enteredDiscount = number(discount);
    if (barcode.text.trim().isEmpty ||
        quantity < 1 ||
        enteredMrp <= 0 ||
        enteredSale <= 0 ||
        enteredSale > enteredMrp ||
        enteredDiscount < 0 ||
        enteredDiscount > 100) {
      _showMessage(
        'Check barcode, quantity, MRP, selling price, and discount. Selling price cannot exceed MRP.',
        error: true,
      );
      return;
    }
    setState(() {
      lines.add(
        ProvisionalLine(
          barcode: barcode.text.trim(),
          itemName: item.text.trim(),
          quantity: quantity,
          mrp: enteredMrp,
          salePrice: enteredSale,
          discountPercent: enteredDiscount,
        ),
      );
      barcode.clear();
      item.clear();
      qty.text = '1';
      mrp.text = '0';
      sale.text = '0';
      discount.text = '0';
      message = null;
      messageIsError = false;
    });
    barcodeFocus.requestFocus();
  }

  Future<void> scan() async {
    final code = await Navigator.push<String>(
      context,
      MaterialPageRoute(builder: (_) => const ScannerPage()),
    );
    if (code != null && mounted) {
      barcode.text = code;
      itemFocus.requestFocus();
    }
  }

  ProvisionalBill _currentBill() => ProvisionalBill(
    requestId: const Uuid().v4(),
    customerName: name.text.trim(),
    customerPhone: phone.text.trim(),
    lines: List.of(lines),
    globalDiscountAmount: number(basketDiscount),
    createdAt: DateTime.now().toUtc(),
  );

  Future<void> send() async {
    final customerPhone = phone.text.trim();
    if (lines.isEmpty) {
      _showMessage('Add at least one product before sending.', error: true);
      return;
    }
    final basketDiscountValue = number(basketDiscount);
    final lineDiscountValue = lines.fold<double>(
      0,
      (total, line) =>
          total + line.quantity * line.salePrice * line.discountPercent / 100,
    );
    if (basketDiscountValue < 0 ||
        basketDiscountValue >
            (lines.fold<double>(
                  0,
                  (total, line) => total + line.quantity * line.salePrice,
                ) -
                lineDiscountValue)) {
      _showMessage(
        'Basket discount (cash) cannot exceed the bill amount after line discounts.',
        error: true,
      );
      return;
    }
    if (customerPhone.isNotEmpty &&
        !RegExp(r'^[0-9+()\- ]{7,20}$').hasMatch(customerPhone)) {
      _showMessage('Enter a valid customer mobile number.', error: true);
      return;
    }
    final bill = _currentBill();
    try {
      await widget.outbox.put(bill);
      setState(() {
        lines.clear();
        name.clear();
        phone.clear();
        basketDiscount.text = '0';
        message = 'Saved securely. Sending to the owner…';
        messageIsError = false;
      });
      await flush();
    } catch (_) {
      _showMessage(
        'Could not save this bill securely. Please try again.',
        error: true,
      );
    }
  }

  Future<void> flush({bool retryBlocked = false}) async {
    if (!mounted || busy) return;
    setState(() => busy = true);
    try {
      final all = await widget.outbox.all();
      final blockedCount = all.where((bill) => bill.blocked).length;
      for (final bill in all) {
        // Automatic sync leaves validation/permission failures visible for
        // review. The explicit Sync button retries those bills after the
        // owner fixes provisioning or the network/rules become available.
        if (bill.blocked && !retryBlocked) continue;
        try {
          await widget.api.submit(bill, widget.binding);
          await widget.outbox.remove(bill.requestId);
        } on FirebaseException catch (e) {
          if (e.code == 'invalid-argument' ||
              e.code == 'permission-denied' ||
              e.code == 'failed-precondition') {
            await widget.outbox.markBlocked(bill, e.message ?? e.code);
            _showMessage(
              'One bill needs owner attention: ${e.message ?? e.code}',
              error: true,
            );
          }
        } catch (_) {
          break;
        }
      }
      final remaining = await refresh();
      await loadHistory();
      if (mounted && messageIsError == false) {
        _showMessage(
          remaining == 0
              ? 'All bills are with the owner.'
              : blockedCount > 0
              ? '$blockedCount bill${blockedCount == 1 ? '' : 's'} need attention. Tap Sync to retry.'
              : 'Offline mode: $remaining bill${remaining == 1 ? '' : 's'} waiting to sync.',
          error: blockedCount > 0,
        );
      }
    } catch (_) {
      _showMessage(
        'Offline mode: your secure queue is safe and will retry automatically.',
      );
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> shareBill() async {
    if (lines.isEmpty) {
      _showMessage(
        'Add a product before creating a provisional PDF.',
        error: true,
      );
      return;
    }
    try {
      await ProvisionalDocument.share(_currentBill());
    } catch (_) {
      _showMessage('The provisional PDF could not be shared.', error: true);
    }
  }

  @override
  Widget build(BuildContext context) {
    final subtotal = lines.fold<double>(
      0,
      (total, line) => total + line.quantity * line.salePrice,
    );
    final discountTotal = lines.fold<double>(
      0,
      (total, line) =>
          total + line.quantity * line.salePrice * line.discountPercent / 100,
    );
    final total = (subtotal - discountTotal - number(basketDiscount))
        .clamp(0, double.infinity)
        .toDouble();
    return Scaffold(
      appBar: AppBar(
        titleSpacing: 20,
        title: const Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'CredaERP Assistant',
              style: TextStyle(fontWeight: FontWeight.w800),
            ),
            Text(
              'Provisional billing',
              style: TextStyle(fontSize: 12, fontWeight: FontWeight.normal),
            ),
          ],
        ),
        actions: [
          if (pending > 0)
            Padding(
              padding: const EdgeInsets.only(right: 4),
              child: Center(child: _PendingChip(count: pending)),
            ),
          PopupMenuButton<String>(
            tooltip: 'Account options',
            onSelected: (value) {
              if (value == 'logout') widget.api.signOut();
              if (value == 'history') {
                Navigator.of(context).push(
                  MaterialPageRoute(
                    builder: (_) => TransactionHistoryPage(
                      api: widget.api,
                      binding: widget.binding,
                    ),
                  ),
                );
              }
            },
            itemBuilder: (_) => const [
              PopupMenuItem(
                value: 'history',
                child: ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: Icon(Icons.receipt_long_rounded),
                  title: Text('Transaction history'),
                ),
              ),
              PopupMenuItem(
                value: 'logout',
                child: ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: Icon(Icons.logout_rounded),
                  title: Text('Sign out'),
                ),
              ),
            ],
          ),
          const SizedBox(width: 8),
        ],
      ),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 760),
            child: RefreshIndicator(
              onRefresh: flush,
              child: ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.fromLTRB(16, 4, 16, 28),
                children: [
                  _ProvisionalBanner(pending: pending),
                  const SizedBox(height: 16),
                  _SectionCard(
                    icon: Icons.person_outline_rounded,
                    title: 'Customer details',
                    subtitle: 'Optional — add these for the owner’s invoice',
                    child: Column(
                      children: [
                        TextField(
                          controller: name,
                          textCapitalization: TextCapitalization.words,
                          decoration: const InputDecoration(
                            labelText: 'Customer name',
                            prefixIcon: Icon(Icons.badge_outlined),
                          ),
                        ),
                        const SizedBox(height: 12),
                        TextField(
                          controller: phone,
                          keyboardType: TextInputType.phone,
                          inputFormatters: [
                            FilteringTextInputFormatter.allow(
                              RegExp(r'[0-9+()\- ]'),
                            ),
                          ],
                          decoration: const InputDecoration(
                            labelText: 'Mobile number',
                            prefixIcon: Icon(Icons.phone_outlined),
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  _SectionCard(
                    icon: Icons.add_shopping_cart_rounded,
                    title: 'Add a product',
                    subtitle:
                        'Scan first, then confirm the price from the label',
                    child: Column(
                      children: [
                        Row(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Expanded(
                              child: TextField(
                                controller: barcode,
                                focusNode: barcodeFocus,
                                keyboardType: TextInputType.number,
                                textInputAction: TextInputAction.next,
                                onSubmitted: (_) => itemFocus.requestFocus(),
                                decoration: const InputDecoration(
                                  labelText: 'Barcode',
                                  prefixIcon: Icon(Icons.qr_code_2_rounded),
                                ),
                              ),
                            ),
                            const SizedBox(width: 10),
                            SizedBox(
                              height: 56,
                              child: FilledButton.tonalIcon(
                                onPressed: busy ? null : scan,
                                icon: const Icon(Icons.qr_code_scanner_rounded),
                                label: const Text('Scan'),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 12),
                        TextField(
                          controller: item,
                          focusNode: itemFocus,
                          textCapitalization: TextCapitalization.words,
                          textInputAction: TextInputAction.next,
                          onSubmitted: (_) => qtyFocus.requestFocus(),
                          decoration: const InputDecoration(
                            labelText: 'Product name (optional)',
                            prefixIcon: Icon(Icons.inventory_2_outlined),
                          ),
                        ),
                        const SizedBox(height: 12),
                        Row(
                          children: [
                            Expanded(
                              child: TextField(
                                controller: qty,
                                focusNode: qtyFocus,
                                keyboardType: TextInputType.number,
                                textInputAction: TextInputAction.next,
                                onSubmitted: (_) => mrpFocus.requestFocus(),
                                decoration: const InputDecoration(
                                  labelText: 'Qty',
                                ),
                              ),
                            ),
                            const SizedBox(width: 10),
                            Expanded(
                              child: TextField(
                                controller: mrp,
                                focusNode: mrpFocus,
                                keyboardType:
                                    const TextInputType.numberWithOptions(
                                      decimal: true,
                                    ),
                                textInputAction: TextInputAction.next,
                                onSubmitted: (_) => saleFocus.requestFocus(),
                                decoration: const InputDecoration(
                                  labelText: 'MRP (₹)',
                                ),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 12),
                        Row(
                          children: [
                            Expanded(
                              child: TextField(
                                controller: sale,
                                focusNode: saleFocus,
                                keyboardType:
                                    const TextInputType.numberWithOptions(
                                      decimal: true,
                                    ),
                                textInputAction: TextInputAction.next,
                                onSubmitted: (_) =>
                                    discountFocus.requestFocus(),
                                decoration: const InputDecoration(
                                  labelText: 'Selling price (₹)',
                                ),
                              ),
                            ),
                            const SizedBox(width: 10),
                            Expanded(
                              child: TextField(
                                controller: discount,
                                focusNode: discountFocus,
                                keyboardType:
                                    const TextInputType.numberWithOptions(
                                      decimal: true,
                                    ),
                                textInputAction: TextInputAction.done,
                                onSubmitted: (_) => addLine(),
                                decoration: const InputDecoration(
                                  labelText: 'Discount (%)',
                                ),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 14),
                        SizedBox(
                          width: double.infinity,
                          child: FilledButton.tonalIcon(
                            onPressed: busy ? null : addLine,
                            icon: const Icon(Icons.add_rounded),
                            label: const Text('Add product to bill'),
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  _CartCard(
                    lines: lines,
                    onRemove: (index) => setState(() => lines.removeAt(index)),
                  ),
                  const SizedBox(height: 14),
                  _SectionCard(
                    icon: Icons.discount_outlined,
                    title: 'Basket discount (cash)',
                    subtitle:
                        'Optional fixed amount applied in POS as cash/global discount',
                    child: TextField(
                      controller: basketDiscount,
                      onChanged: (_) {
                        // Keep the basket summary responsive. The controller
                        // value is read when the bill/PDF is created, but the
                        // widget still needs an explicit rebuild while typing.
                        setState(() {});
                      },
                      keyboardType: const TextInputType.numberWithOptions(
                        decimal: true,
                      ),
                      decoration: const InputDecoration(
                        labelText: 'Basket discount amount (₹)',
                        prefixIcon: Icon(Icons.currency_rupee_rounded),
                      ),
                    ),
                  ),
                  if (message != null) ...[
                    const SizedBox(height: 14),
                    _InlineMessage(message: message!, error: messageIsError),
                  ],
                  const SizedBox(height: 14),
                  _SummaryCard(
                    subtotal: subtotal,
                    discount: discountTotal,
                    basketDiscount: number(basketDiscount),
                    total: total,
                  ),
                  const SizedBox(height: 16),
                  FilledButton.icon(
                    onPressed: busy ? null : send,
                    icon: const Icon(Icons.send_rounded),
                    label: const Text('Send provisional bill to owner'),
                  ),
                  const SizedBox(height: 10),
                  Row(
                    children: [
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: lines.isEmpty ? null : shareBill,
                          icon: const Icon(Icons.picture_as_pdf_outlined),
                          label: const Text('Share PDF'),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: busy
                              ? null
                              : () => flush(retryBlocked: true),
                          icon: busy
                              ? const SizedBox.square(
                                  dimension: 18,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                  ),
                                )
                              : const Icon(Icons.sync_rounded),
                          label: Text(
                            pending == 0 ? 'Sync' : 'Sync ($pending)',
                          ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class TransactionHistoryPage extends StatefulWidget {
  const TransactionHistoryPage({
    super.key,
    required this.api,
    required this.binding,
  });

  final AssistantApi api;
  final AssistantBinding binding;

  @override
  State<TransactionHistoryPage> createState() => _TransactionHistoryPageState();
}

class _TransactionHistoryPageState extends State<TransactionHistoryPage> {
  List<ProvisionalBill> bills = const [];
  bool busy = true;
  String? error;
  final search = TextEditingController();
  String statusFilter = 'ALL';

  @override
  void dispose() {
    search.dispose();
    super.dispose();
  }

  @override
  void initState() {
    super.initState();
    load();
  }

  Future<void> load() async {
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final result = await widget.api.listMyBills(widget.binding, limit: 100);
      if (mounted) setState(() => bills = result);
    } catch (_) {
      if (mounted) {
        setState(
          () => error =
              'Could not load history. Check your connection and try again.',
        );
      }
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> share(ProvisionalBill bill) async {
    try {
      await ProvisionalDocument.share(bill);
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('WhatsApp/share opened with the provisional PDF.'),
          ),
        );
      }
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Could not open WhatsApp sharing.')),
        );
      }
    }
  }

  List<ProvisionalBill> get visibleBills {
    final term = search.text.trim().toLowerCase();
    return bills.where((bill) {
      final matchesStatus =
          statusFilter == 'ALL' || bill.status == statusFilter;
      final haystack =
          '${bill.customerName} ${bill.customerPhone} ${bill.invoiceNo ?? ''} ${bill.requestId}'
              .toLowerCase();
      return matchesStatus && (term.isEmpty || haystack.contains(term));
    }).toList();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Scaffold(
      appBar: AppBar(
        title: const Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'Transaction history',
              style: TextStyle(fontWeight: FontWeight.w800),
            ),
            Text(
              'Your provisional bills',
              style: TextStyle(fontSize: 12, fontWeight: FontWeight.normal),
            ),
          ],
        ),
        actions: [
          IconButton(
            onPressed: busy ? null : load,
            tooltip: 'Refresh history',
            icon: const Icon(Icons.refresh_rounded),
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: load,
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(),
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 28),
          children: [
            Card(
              child: Padding(
                padding: const EdgeInsets.all(18),
                child: Row(
                  children: [
                    CircleAvatar(
                      backgroundColor: colors.primaryContainer,
                      child: Icon(
                        Icons.verified_user_outlined,
                        color: colors.primary,
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        'Only bills created by this assistant account are shown. Pull down to refresh owner updates.',
                        style: TextStyle(
                          color: colors.onSurfaceVariant,
                          height: 1.35,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 14),
            TextField(
              controller: search,
              onChanged: (_) => setState(() {}),
              decoration: InputDecoration(
                labelText: 'Search transactions',
                hintText: 'Customer, mobile or invoice number',
                prefixIcon: const Icon(Icons.search_rounded),
                suffixIcon: search.text.isEmpty
                    ? null
                    : IconButton(
                        onPressed: () {
                          search.clear();
                          setState(() {});
                        },
                        icon: const Icon(Icons.clear_rounded),
                      ),
              ),
            ),
            const SizedBox(height: 10),
            DropdownButtonFormField<String>(
              initialValue: statusFilter,
              decoration: const InputDecoration(
                labelText: 'Filter by status',
                prefixIcon: Icon(Icons.filter_list_rounded),
              ),
              items: const [
                DropdownMenuItem(value: 'ALL', child: Text('All transactions')),
                DropdownMenuItem(
                  value: 'PENDING',
                  child: Text('Waiting for owner'),
                ),
                DropdownMenuItem(
                  value: 'CLAIMED',
                  child: Text('Owner reviewing'),
                ),
                DropdownMenuItem(
                  value: 'PROCESSING',
                  child: Text('Processing'),
                ),
                DropdownMenuItem(value: 'COMPLETED', child: Text('Completed')),
                DropdownMenuItem(value: 'REJECTED', child: Text('Rejected')),
                DropdownMenuItem(
                  value: 'RETRY',
                  child: Text('Needs attention'),
                ),
              ],
              onChanged: (value) =>
                  setState(() => statusFilter = value ?? 'ALL'),
            ),
            const SizedBox(height: 14),
            if (busy)
              const Padding(
                padding: EdgeInsets.all(36),
                child: Center(child: CircularProgressIndicator()),
              )
            else if (error != null)
              _StatusCard(
                icon: Icons.cloud_off_rounded,
                title: 'History unavailable',
                message: error!,
                action: FilledButton.tonalIcon(
                  onPressed: load,
                  icon: const Icon(Icons.refresh_rounded),
                  label: const Text('Try again'),
                ),
              )
            else if (bills.isEmpty)
              _StatusCard(
                icon: Icons.receipt_long_outlined,
                title: 'No transactions yet',
                message:
                    'Bills sent to the owner will appear here. You can share any provisional bill again from this page.',
                action: const SizedBox.shrink(),
              )
            else if (visibleBills.isEmpty)
              _StatusCard(
                icon: Icons.search_off_rounded,
                title: 'No matching transactions',
                message: 'Try a different search term or status filter.',
                action: const SizedBox.shrink(),
              )
            else
              ...visibleBills.map(
                (bill) => _HistoryTile(bill: bill, onShare: () => share(bill)),
              ),
          ],
        ),
      ),
    );
  }
}

class _HistoryTile extends StatelessWidget {
  const _HistoryTile({required this.bill, required this.onShare});
  final ProvisionalBill bill;
  final VoidCallback onShare;

  String get statusText => switch (bill.status) {
    'COMPLETED' =>
      bill.invoiceNo == null ? 'Completed' : 'Completed • ${bill.invoiceNo}',
    'REJECTED' => 'Rejected by owner',
    'RETRY' => 'Needs owner attention',
    'CLAIMED' || 'PROCESSING' => 'Owner is reviewing',
    _ => 'Waiting for owner',
  };

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final statusColor = switch (bill.status) {
      'COMPLETED' => colors.primary,
      'REJECTED' => colors.error,
      'RETRY' => Colors.orange.shade800,
      _ => colors.secondary,
    };
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: ExpansionTile(
        initiallyExpanded: false,
        tilePadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
        childrenPadding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
        title: Row(
          children: [
            Expanded(
              child: Text(
                bill.customerName.isEmpty
                    ? 'Walk-in customer'
                    : bill.customerName,
                style: Theme.of(
                  context,
                ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w800),
              ),
            ),
            Text(
              'Rs. ${bill.netAmount.toStringAsFixed(2)}',
              style: const TextStyle(fontWeight: FontWeight.w800),
            ),
          ],
        ),
        subtitle: Padding(
          padding: const EdgeInsets.only(top: 6),
          child: Text(
            '${bill.createdAt.toLocal().toString().substring(0, 16)}  •  ${bill.lines.length} item${bill.lines.length == 1 ? '' : 's'}\n$statusText',
            style: TextStyle(
              fontSize: 12,
              color: statusColor,
              fontWeight: FontWeight.w700,
            ),
          ),
        ),
        children: [
          const Divider(),
          ...bill.lines.asMap().entries.map((entry) {
            final line = entry.value;
            return ListTile(
              contentPadding: EdgeInsets.zero,
              leading: CircleAvatar(
                radius: 16,
                child: Text('${entry.key + 1}'),
              ),
              title: Text(
                line.itemName.isEmpty ? 'Item' : line.itemName,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              subtitle: Text(
                'Barcode: ${line.barcode}\nQty ${line.quantity}  •  MRP Rs. ${line.mrp.toStringAsFixed(2)}  •  Sale Rs. ${line.salePrice.toStringAsFixed(2)}\nLine discount: ${line.discountPercent.toStringAsFixed(2)}%',
              ),
              trailing: Text(
                'Rs. ${line.amount.toStringAsFixed(2)}',
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
            );
          }),
          const Divider(),
          _detailRow('Subtotal', 'Rs. ${bill.subtotal.toStringAsFixed(2)}'),
          _detailRow(
            'Product discounts',
            'Rs. ${bill.lineDiscount.toStringAsFixed(2)}',
          ),
          if (bill.globalDiscountAmount > 0)
            _detailRow(
              'Basket discount (cash)',
              'Rs. ${bill.globalDiscountAmount.toStringAsFixed(2)}',
            ),
          _detailRow(
            'Provisional total',
            'Rs. ${bill.netAmount.toStringAsFixed(2)}',
            strong: true,
          ),
          if (bill.ownerMessage != null && bill.ownerMessage!.trim().isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: 8),
              child: Align(
                alignment: Alignment.centerLeft,
                child: Text(
                  bill.ownerMessage!,
                  style: TextStyle(color: colors.error, fontSize: 12),
                ),
              ),
            ),
          Align(
            alignment: Alignment.centerRight,
            child: OutlinedButton.icon(
              onPressed: onShare,
              icon: const Icon(Icons.share_rounded, size: 18),
              label: const Text('Share PDF again'),
            ),
          ),
        ],
      ),
    );
  }

  Widget _detailRow(String label, String value, {bool strong = false}) =>
      Padding(
        padding: const EdgeInsets.symmetric(vertical: 3),
        child: Row(
          children: [
            Text(
              label,
              style: TextStyle(
                fontWeight: strong ? FontWeight.w800 : FontWeight.normal,
              ),
            ),
            const Spacer(),
            Text(
              value,
              style: TextStyle(
                fontWeight: strong ? FontWeight.w800 : FontWeight.normal,
              ),
            ),
          ],
        ),
      );
}

// Kept as a compatibility widget for older in-progress layouts.
// ignore: unused_element
class _HistoryCard extends StatelessWidget {
  const _HistoryCard({
    required this.bills,
    required this.busy,
    required this.onRefresh,
    required this.onShare,
  });

  final List<ProvisionalBill> bills;
  final bool busy;
  final Future<void> Function() onRefresh;
  final Future<void> Function(ProvisionalBill bill) onShare;

  String statusLabel(ProvisionalBill bill) {
    switch (bill.status) {
      case 'COMPLETED':
        return bill.invoiceNo == null
            ? 'Completed'
            : 'Completed • ${bill.invoiceNo}';
      case 'REJECTED':
        return 'Rejected by owner';
      case 'RETRY':
        return 'Needs owner attention';
      case 'CLAIMED':
      case 'PROCESSING':
        return 'Owner is reviewing';
      default:
        return 'Waiting for owner';
    }
  }

  Color statusColor(BuildContext context, String status) {
    final colors = Theme.of(context).colorScheme;
    return switch (status) {
      'COMPLETED' => colors.primary,
      'REJECTED' => colors.error,
      'RETRY' => Colors.orange.shade800,
      _ => colors.secondary,
    };
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(Icons.history_rounded, color: colors.primary),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'My provisional bill history',
                        style: Theme.of(context).textTheme.titleMedium
                            ?.copyWith(fontWeight: FontWeight.w800),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        'Only bills created from this assistant account',
                        style: TextStyle(
                          fontSize: 12,
                          color: colors.onSurfaceVariant,
                        ),
                      ),
                    ],
                  ),
                ),
                IconButton(
                  onPressed: busy ? null : onRefresh,
                  tooltip: 'Refresh history',
                  icon: busy
                      ? const SizedBox.square(
                          dimension: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.refresh_rounded),
                ),
              ],
            ),
            const SizedBox(height: 12),
            if (!busy && bills.isEmpty)
              Text(
                'No submitted bills yet. Your sent bills will appear here with their current owner status.',
                style: TextStyle(color: colors.onSurfaceVariant, height: 1.4),
              )
            else
              ...bills.map(
                (bill) => Padding(
                  padding: const EdgeInsets.only(bottom: 10),
                  child: Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: colors.surfaceContainerHighest.withValues(
                        alpha: .45,
                      ),
                      borderRadius: BorderRadius.circular(14),
                    ),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                bill.customerName.isEmpty
                                    ? 'Walk-in customer'
                                    : bill.customerName,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                              const SizedBox(height: 3),
                              Text(
                                '${bill.createdAt.toLocal().toString().substring(0, 16)}  •  ₹${bill.netAmount.toStringAsFixed(2)}',
                                style: TextStyle(
                                  fontSize: 12,
                                  color: colors.onSurfaceVariant,
                                ),
                              ),
                              const SizedBox(height: 5),
                              Text(
                                statusLabel(bill),
                                style: TextStyle(
                                  color: statusColor(context, bill.status),
                                  fontWeight: FontWeight.w700,
                                  fontSize: 12,
                                ),
                              ),
                              if (bill.ownerMessage != null &&
                                  bill.ownerMessage!.trim().isNotEmpty) ...[
                                const SizedBox(height: 4),
                                Text(
                                  bill.ownerMessage!,
                                  style: TextStyle(
                                    color: colors.error,
                                    fontSize: 12,
                                  ),
                                ),
                              ],
                            ],
                          ),
                        ),
                        IconButton(
                          onPressed: () => onShare(bill),
                          tooltip: 'Share provisional PDF again',
                          icon: const Icon(Icons.share_rounded),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class ScannerPage extends StatefulWidget {
  const ScannerPage({super.key});

  @override
  State<ScannerPage> createState() => _ScannerPageState();
}

class _ScannerPageState extends State<ScannerPage> {
  final controller = MobileScannerController();
  bool handled = false;

  @override
  void dispose() {
    controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Scan product barcode')),
      body: Stack(
        children: [
          MobileScanner(
            controller: controller,
            onDetect: (capture) {
              if (handled) return;
              final value = capture.barcodes.isEmpty
                  ? null
                  : capture.barcodes.first.rawValue;
              if (value != null && value.isNotEmpty) {
                handled = true;
                controller.stop();
                Navigator.pop(context, value);
              }
            },
          ),
          Center(
            child: Container(
              width: 286,
              height: 176,
              decoration: BoxDecoration(
                border: Border.all(color: Colors.white, width: 2),
                borderRadius: BorderRadius.circular(20),
                boxShadow: const [
                  BoxShadow(color: Colors.black45, blurRadius: 12),
                ],
              ),
            ),
          ),
          Align(
            alignment: Alignment.bottomCenter,
            child: SafeArea(
              child: Container(
                margin: const EdgeInsets.all(20),
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 14,
                ),
                decoration: BoxDecoration(
                  color: Colors.black.withValues(alpha: .72),
                  borderRadius: BorderRadius.circular(16),
                ),
                child: const Text(
                  'Align the barcode inside the frame',
                  style: TextStyle(
                    color: Colors.white,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _SectionCard extends StatelessWidget {
  const _SectionCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.child,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final Widget child;

  @override
  Widget build(BuildContext context) => Card(
    child: Padding(
      padding: const EdgeInsets.all(18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                width: 38,
                height: 38,
                decoration: BoxDecoration(
                  color: Theme.of(context).colorScheme.primaryContainer,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(icon, color: Theme.of(context).colorScheme.primary),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: Theme.of(context).textTheme.titleMedium?.copyWith(
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      subtitle,
                      style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        color: Theme.of(context).colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 16),
          child,
        ],
      ),
    ),
  );
}

class _CartCard extends StatelessWidget {
  const _CartCard({required this.lines, required this.onRemove});

  final List<ProvisionalLine> lines;
  final ValueChanged<int> onRemove;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(Icons.shopping_bag_outlined, color: colors.primary),
                const SizedBox(width: 10),
                Text(
                  'Bill items',
                  style: Theme.of(context).textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const Spacer(),
                if (lines.isNotEmpty)
                  Text(
                    '${lines.length} item${lines.length == 1 ? '' : 's'}',
                    style: TextStyle(
                      color: colors.onSurfaceVariant,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
              ],
            ),
            const SizedBox(height: 12),
            if (lines.isEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 18),
                child: Center(
                  child: Column(
                    children: [
                      Icon(
                        Icons.receipt_long_outlined,
                        size: 38,
                        color: colors.outline,
                      ),
                      const SizedBox(height: 8),
                      Text(
                        'Your bill is empty',
                        style: TextStyle(
                          color: colors.onSurfaceVariant,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      const SizedBox(height: 3),
                      Text(
                        'Scan or enter a product above to begin.',
                        style: TextStyle(
                          color: colors.onSurfaceVariant,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ),
                ),
              )
            else
              ...lines.asMap().entries.map((entry) {
                final index = entry.key;
                final line = entry.value;
                return Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: colors.surfaceContainerHighest.withValues(
                        alpha: .5,
                      ),
                      borderRadius: BorderRadius.circular(14),
                    ),
                    child: Row(
                      children: [
                        CircleAvatar(
                          radius: 16,
                          backgroundColor: colors.primaryContainer,
                          child: Text(
                            '${index + 1}',
                            style: TextStyle(
                              color: colors.primary,
                              fontWeight: FontWeight.w800,
                            ),
                          ),
                        ),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                line.itemName.isEmpty
                                    ? line.barcode
                                    : line.itemName,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                              const SizedBox(height: 3),
                              Text(
                                '${line.quantity} × ₹${line.salePrice.toStringAsFixed(2)}  •  ${line.discountPercent.toStringAsFixed(0)}% discount',
                                style: TextStyle(
                                  fontSize: 12,
                                  color: colors.onSurfaceVariant,
                                ),
                              ),
                            ],
                          ),
                        ),
                        Text(
                          '₹${line.amount.toStringAsFixed(2)}',
                          style: const TextStyle(fontWeight: FontWeight.w800),
                        ),
                        IconButton(
                          tooltip: 'Remove item',
                          onPressed: () => onRemove(index),
                          icon: Icon(
                            Icons.delete_outline_rounded,
                            color: colors.error,
                          ),
                        ),
                      ],
                    ),
                  ),
                );
              }),
          ],
        ),
      ),
    );
  }
}

class _SummaryCard extends StatelessWidget {
  const _SummaryCard({
    required this.subtotal,
    required this.discount,
    required this.basketDiscount,
    required this.total,
  });

  final double subtotal;
  final double discount;
  final double basketDiscount;
  final double total;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Card(
      color: colors.primary,
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          children: [
            _summaryRow('Subtotal', subtotal, Colors.white70),
            const SizedBox(height: 8),
            _summaryRow('Discount', -discount, Colors.white70),
            if (basketDiscount > 0) ...[
              const SizedBox(height: 6),
              _summaryRow(
                'Basket discount (cash)',
                -basketDiscount,
                Colors.white70,
              ),
            ],
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 12),
              child: Divider(color: Colors.white24),
            ),
            Row(
              children: [
                const Text(
                  'Provisional total',
                  style: TextStyle(
                    color: Colors.white,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const Spacer(),
                Text(
                  '₹${total.toStringAsFixed(2)}',
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 24,
                    fontWeight: FontWeight.w900,
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  Widget _summaryRow(String label, double amount, Color color) => Row(
    children: [
      Text(label, style: TextStyle(color: color)),
      const Spacer(),
      Text(
        '₹${amount.toStringAsFixed(2)}',
        style: TextStyle(color: color, fontWeight: FontWeight.w700),
      ),
    ],
  );
}

class _ProvisionalBanner extends StatelessWidget {
  const _ProvisionalBanner({required this.pending});

  final int pending;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: colors.tertiaryContainer,
        borderRadius: BorderRadius.circular(20),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(Icons.info_outline_rounded, color: colors.onTertiaryContainer),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'Provisional bill',
                  style: TextStyle(
                    color: colors.onTertiaryContainer,
                    fontWeight: FontWeight.w900,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  'Not a tax invoice. The owner will review and create the official invoice.',
                  style: TextStyle(
                    color: colors.onTertiaryContainer,
                    fontSize: 13,
                  ),
                ),
                if (pending > 0) ...[
                  const SizedBox(height: 8),
                  Text(
                    '$pending bill${pending == 1 ? '' : 's'} securely waiting to sync',
                    style: TextStyle(
                      color: colors.onTertiaryContainer,
                      fontWeight: FontWeight.w700,
                      fontSize: 12,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _PendingChip extends StatelessWidget {
  const _PendingChip({required this.count});

  final int count;

  @override
  Widget build(BuildContext context) => Chip(
    avatar: const Icon(Icons.cloud_upload_outlined, size: 16),
    label: Text('$count pending'),
    visualDensity: VisualDensity.compact,
  );
}

class _InlineMessage extends StatelessWidget {
  const _InlineMessage({required this.message, required this.error});

  final String message;
  final bool error;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final background = error
        ? colors.errorContainer
        : colors.secondaryContainer;
    final foreground = error
        ? colors.onErrorContainer
        : colors.onSecondaryContainer;
    return Container(
      padding: const EdgeInsets.all(13),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(14),
      ),
      child: Row(
        children: [
          Icon(
            error
                ? Icons.error_outline_rounded
                : Icons.check_circle_outline_rounded,
            color: foreground,
            size: 20,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              message,
              style: TextStyle(
                color: foreground,
                fontSize: 13,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _StatusCard extends StatelessWidget {
  const _StatusCard({
    required this.icon,
    required this.title,
    required this.message,
    required this.action,
  });

  final IconData icon;
  final String title;
  final String message;
  final Widget action;

  @override
  Widget build(BuildContext context) => Card(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 42, color: Theme.of(context).colorScheme.primary),
          const SizedBox(height: 14),
          Text(
            title,
            style: Theme.of(
              context,
            ).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w800),
            textAlign: TextAlign.center,
          ),
          const SizedBox(height: 8),
          Text(
            message,
            textAlign: TextAlign.center,
            style: TextStyle(
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
          ),
          const SizedBox(height: 18),
          action,
        ],
      ),
    ),
  );
}

String _friendlyAuthError(FirebaseAuthException error) {
  switch (error.code) {
    case 'invalid-credential':
    case 'wrong-password':
    case 'user-not-found':
      return 'The email or password is incorrect.';
    case 'too-many-requests':
      return 'Too many attempts. Please wait and try again.';
    case 'network-request-failed':
      return 'No internet connection. Please try again when online.';
    default:
      return error.message ?? 'Sign-in failed. Please try again.';
  }
}
