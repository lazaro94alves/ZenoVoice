import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:google_mobile_ads/google_mobile_ads.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:shared_preferences/shared_preferences.dart';

final ValueNotifier<bool> notifGrantedNotifier = ValueNotifier<bool>(false);

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await MobileAds.instance.initialize();
  runApp(const AlertVoiceApp());
}

class AlertVoiceApp extends StatefulWidget {
  const AlertVoiceApp({super.key});
  @override
  State<AlertVoiceApp> createState() => _AlertVoiceAppState();
}

class _AlertVoiceAppState extends State<AlertVoiceApp> {
  static const _channel = MethodChannel('com.lazaro.zenovoice/native');
  final GlobalKey<NavigatorState> _navKey = GlobalKey<NavigatorState>();
  String _lang = 'en';
  bool _isDark = true;
  int _initialExpiry = 0;
  bool _openRenewalDirect = false;
  bool _loaded = false;

  @override
  void initState() {
    super.initState();
    _loadPrefs();
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'onOpenRenewalRequested') {
        await _navigateToRenewalDirect();
      } else if (call.method == 'onNotificationAccessGranted') {
        notifGrantedNotifier.value = true;
      }
    });
  }

  Future<void> _navigateToRenewalDirect() async {
    final notifOk = await _channel.invokeMethod<bool>('isNotificationServiceEnabled') ?? false;
    final alertOk = await Permission.notification.isGranted;
    final batteryOk = await _channel.invokeMethod<bool>('isBatteryUnrestricted') ?? false;
    if (notifOk && alertOk && batteryOk) {
      _navKey.currentState?.pushAndRemoveUntil(
        MaterialPageRoute(
          builder: (_) => PlanActivationScreen(
            lang: _lang,
            isDark: _isDark,
            onLangChanged: _setLang,
            onToggleTheme: _toggleTheme,
          ),
        ),
        (_) => false,
      );
    }
  }

  Future<void> _loadPrefs() async {
    final prefs = await SharedPreferences.getInstance();
    final expiry = await _channel.invokeMethod<int>('getTimerState') ?? 0;
    final wantsRenewal = await _channel.invokeMethod<bool>('consumeOpenRenewal') ?? false;
    bool canOpenRenewal = false;
    if (wantsRenewal) {
      final notifOk = await _channel.invokeMethod<bool>('isNotificationServiceEnabled') ?? false;
      final alertOk = await Permission.notification.isGranted;
      final batteryOk = await _channel.invokeMethod<bool>('isBatteryUnrestricted') ?? false;
      canOpenRenewal = notifOk && alertOk && batteryOk;
    }
    await _channel.invokeMethod('setMediaVolume', {'level': 1.0});
    setState(() {
      _lang = prefs.getString('app_lang') ?? 'en';
      _isDark = prefs.getBool('is_dark') ?? true;
      _initialExpiry = expiry;
      _openRenewalDirect = canOpenRenewal;
      _loaded = true;
    });
  }

  Future<void> _setLang(String code) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('app_lang', code);
    await _channel.invokeMethod('syncLang', {'lang': code});
    setState(() => _lang = code);
  }

  Future<void> _toggleTheme() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool('is_dark', !_isDark);
    setState(() => _isDark = !_isDark);
  }

  @override
  Widget build(BuildContext context) {
    if (!_loaded) return const SizedBox.shrink();
    final isAlreadyActive = _initialExpiry > DateTime.now().millisecondsSinceEpoch;
    Widget homeScreen;
    if (isAlreadyActive) {
      homeScreen = ActiveCountdownScreen(
        lang: _lang,
        isDark: _isDark,
        initialExpiry: _initialExpiry,
        onLangChanged: _setLang,
        onToggleTheme: _toggleTheme,
      );
    } else if (_openRenewalDirect) {
      homeScreen = PlanActivationScreen(
        lang: _lang,
        isDark: _isDark,
        onLangChanged: _setLang,
        onToggleTheme: _toggleTheme,
      );
    } else {
      homeScreen = WelcomeScreen(
        lang: _lang,
        isDark: _isDark,
        onLangChanged: _setLang,
        onToggleTheme: _toggleTheme,
      );
    }

    return MaterialApp(
      navigatorKey: _navKey,
      debugShowCheckedModeBanner: false,
      title: 'AlertVoice',
      theme: ThemeData(
        brightness: _isDark ? Brightness.dark : Brightness.light,
        scaffoldBackgroundColor: _isDark ? const Color(0xFF0B141A) : const Color(0xFFF4F7F6),
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF25D366),
          brightness: _isDark ? Brightness.dark : Brightness.light,
        ),
        useMaterial3: true,
      ),
      home: homeScreen,
    );
  }
}

class AppStrings {
  static Map<String, Map<String, String>> data = {
    'en': {
      'subtitle': 'Private Chat & Missed Call Voice Reader',
      'choose_lang': 'Choose your language',
      'continue': 'Continue',
      'privacy': 'Privacy Policy',
      'privacy_body': 'AlertVoice processes incoming private chat and missed call alerts locally in temporary memory solely to announce sender names aloud. Message content, contacts, and audio are never read, stored, or sent to external servers. Independent utility app not affiliated with WhatsApp or Meta.',
      'perm_title': 'Required Permissions',
      'perm_desc': 'Grant these 3 permissions once so AlertVoice stays active in the background and announces private alerts.',
      'perm_notif': '1. Notification Access (AlertVoice)',
      'perm_alert': '2. Silent Status Notification',
      'perm_battery': '3. Unrestricted Battery Usage',
      'notif_guide': '(IF NEEDED) On the next screen tap only: (AlertVoice) and then enable: (Allow notification access)',
      'battery_guide': 'Tap (OK) / (Allow) or select (No restrictions)',
      'granted': 'Granted ✓',
      'grant': 'Enable',
      'next': 'Continue to Activation',
      'select_plan': 'Select Free Activation Time',
      'vol_tip': 'To hear notifications clearly, always keep your phone volume at maximum',
      'volume': 'Media Voice Volume',
      'test_voice': 'Test Female Voice',
      'test_phrase': 'A new message from AlertVoice',
      'plan_24h': '24 Hours (1 Ad)',
      'plan_3d': '3 Days (3 Ads)',
      'plan_7d': '7 Days (5 Ads)',
      'active_title': 'AlertVoice Active',
      'paused_title': 'Reading Temporarily Paused',
      'remaining': 'Remaining Time',
      'pause_temp': 'Disable Temporarily',
      'resume_temp': 'Re-enable Notification Reading',
      'turn_off': 'Turn Off AlertVoice',
      'expired_title': 'AlertVoice Paused • Time Expired',
      'expired_body': 'Your voice reader timer has ended. Tap to reactivate for 1, 3, or 7 days.',
      'ad_loading': 'Loading rewarded ad, please wait...',
      'ad_step_msg': 'Ad {done} of {total} completed! Tap below to watch the next ad.',
      'ad_next_btn': 'Watch Next Ad ({next}/{total})',
      'cancel': 'Cancel',
    },
    'pt': {
      'subtitle': 'Leitor de Voz para Mensagens Privadas e Ligações',
      'choose_lang': 'Escolha seu idioma',
      'continue': 'Continuar',
      'privacy': 'Política de Privacidade',
      'privacy_body': 'O AlertVoice processa alertas de mensagens privadas e ligações perdidas apenas na memória temporária do aparelho para anunciar quem entrou em contato. O conteúdo das mensagens e seus contatos nunca são lidos, salvos ou enviados para servidores. Aplicativo independente sem vínculo com WhatsApp ou Meta.',
      'perm_title': 'Permissões Necessárias',
      'perm_desc': 'Libere estas 3 permissões apenas na primeira vez para manter o AlertVoice ativo e anunciar alertas privados.',
      'perm_notif': '1. Acesso às Notificações (AlertVoice)',
      'perm_alert': '2. Notificação Silenciosa de Status',
      'perm_battery': '3. Uso Irrestrito de Bateria',
      'notif_guide': '(SE NECESSÁRIO) Na próxima tela clique apenas em: (AlertVoice) e depois ative: (Permitir acesso às notificações)',
      'battery_guide': 'Aperte em (OK) ou em (Nenhuma restrição)',
      'granted': 'Ativado ✓',
      'grant': 'Ativar',
      'next': 'Ir para Ativação',
      'select_plan': 'Escolha o Tempo Grátis',
      'vol_tip': 'Para ouvir as notificações claramente deixe o celular sempre no máximo',
      'volume': 'Volume da Voz (Mídia)',
      'test_voice': 'Testar Voz Feminina',
      'test_phrase': 'Uma nova mensagem de AlertVoice',
      'plan_24h': '24 Horas (1 Anúncio)',
      'plan_3d': '3 Dias (3 Anúncios)',
      'plan_7d': '7 Dias (5 Anúncios)',
      'active_title': 'AlertVoice Ativo',
      'paused_title': 'Leitura Temporariamente Pausada',
      'remaining': 'Tempo Restante',
      'pause_temp': 'Desativar Temporariamente',
      'resume_temp': 'Reativar Leitura de Notificação',
      'turn_off': 'Desligar AlertVoice',
      'expired_title': 'AlertVoice Pausado • Tempo Expirado',
      'expired_body': 'Seu tempo de leitura por voz terminou. Toque para reativar por 1, 3 ou 7 dias.',
      'ad_loading': 'Carregando anúncio premiado, aguarde...',
      'ad_step_msg': 'Anúncio {done} de {total} concluído! Toque abaixo para assistir à próxima propaganda.',
      'ad_next_btn': 'Assistir Próxima Propaganda ({next}/{total})',
      'cancel': 'Cancelar',
    },
    'es': {
      'subtitle': 'Lector de Voz para Mensajes Privados y Llamadas',
      'choose_lang': 'Elige tu idioma',
      'continue': 'Continuar',
      'privacy': 'Política de Privacidad',
      'privacy_body': 'AlertVoice procesa alertas de chats privados y llamadas perdidas localmente en memoria temporal solo para anunciar quién te contactó. El contenido de los mensajes y tus contactos nunca se leen, guardan ni envían a servidores. Aplicación independiente sin afiliación con WhatsApp o Meta.',
      'perm_title': 'Permisos Necesarios',
      'perm_desc': 'Concede estos 3 permisos una sola vez para mantener AlertVoice activo y anunciar alertas privadas.',
      'perm_notif': '1. Acceso a Notificaciones (AlertVoice)',
      'perm_alert': '2. Notificación Silenciosa de Estado',
      'perm_battery': '3. Uso Irrestricto de Batería',
      'notif_guide': '(SI ES NECESARIO) En la siguiente pantalla toca solo en: (AlertVoice) y luego activa: (Permitir acceso a las notificaciones)',
      'battery_guide': 'Toca en (OK) / (Permitir) o en (Sin restricciones)',
      'granted': 'Activado ✓',
      'grant': 'Activar',
      'next': 'Ir a Activación',
      'select_plan': 'Elige tu Tiempo Gratis',
      'vol_tip': 'Para escuchar las notificaciones claramente, mantén el volumen del teléfono siempre al máximo',
      'volume': 'Volumen de Voz (Multimedia)',
      'test_voice': 'Probar Voz Femenina',
      'test_phrase': 'Un nuevo mensaje de AlertVoice',
      'plan_24h': '24 Horas (1 Anuncio)',
      'plan_3d': '3 Días (3 Anuncios)',
      'plan_7d': '7 Días (5 Anuncios)',
      'active_title': 'AlertVoice Activo',
      'paused_title': 'Lectura Pausada Temporalmente',
      'remaining': 'Tiempo Restante',
      'pause_temp': 'Desactivar Temporalmente',
      'resume_temp': 'Reactivar Lectura de Notificación',
      'turn_off': 'Apagar AlertVoice',
      'expired_title': 'AlertVoice Pausado • Tiempo Expirado',
      'expired_body': 'Tu tiempo de lectura por voz terminó. Toca para reactivar por 1, 3 o 7 días.',
      'ad_loading': 'Cargando anuncio premiado, espera...',
      'ad_step_msg': '¡Anuncio {done} de {total} completado! Toca abajo para ver el siguiente anuncio.',
      'ad_next_btn': 'Ver Siguiente Anuncio ({next}/{total})',
      'cancel': 'Cancelar',
    },
  };

  static String t(String lang, String key) => data[lang]?[key] ?? data['en']![key]!;
}
class BottomBannerWidget extends StatefulWidget {
  const BottomBannerWidget({super.key});
  @override
  State<BottomBannerWidget> createState() => _BottomBannerWidgetState();
}

class _BottomBannerWidgetState extends State<BottomBannerWidget> {
  BannerAd? _banner;
  bool _ready = false;

  @override
  void initState() {
    super.initState();
    _banner = BannerAd(
      adUnitId: 'ca-app-pub-1196327630205654/5033762722',
      size: AdSize.banner,
      request: const AdRequest(),
      listener: BannerAdListener(
        onAdLoaded: (_) => setState(() => _ready = true),
        onAdFailedToLoad: (ad, _) => ad.dispose(),
      ),
    )..load();
  }

  @override
  void dispose() {
    _banner?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (!_ready || _banner == null) return const SizedBox(height: 52);
    return SizedBox(
      height: _banner!.size.height.toDouble(),
      width: _banner!.size.width.toDouble(),
      child: AdWidget(ad: _banner!),
    );
  }
}

class WelcomeScreen extends StatefulWidget {
  final String lang;
  final bool isDark;
  final Future<void> Function(String) onLangChanged;
  final Future<void> Function() onToggleTheme;

  const WelcomeScreen({
    super.key,
    required this.lang,
    required this.isDark,
    required this.onLangChanged,
    required this.onToggleTheme,
  });

  @override
  State<WelcomeScreen> createState() => _WelcomeScreenState();
}

class _WelcomeScreenState extends State<WelcomeScreen> {
  late String _curLang;
  late bool _curDark;

  @override
  void initState() {
    super.initState();
    _curLang = widget.lang;
    _curDark = widget.isDark;
  }

  Future<void> _selectLang(String code) async {
    setState(() => _curLang = code);
    await widget.onLangChanged(code);
  }

  Future<void> _flipTheme() async {
    setState(() => _curDark = !_curDark);
    await widget.onToggleTheme();
  }

  Future<void> _goNext() async {
    const channel = MethodChannel('com.lazaro.zenovoice/native');
    final notifOk = await channel.invokeMethod<bool>('isNotificationServiceEnabled') ?? false;
    final alertOk = await Permission.notification.isGranted;
    final batteryOk = await channel.invokeMethod<bool>('isBatteryUnrestricted') ?? false;

    if (!mounted) return;
    if (notifOk && alertOk && batteryOk) {
      Navigator.push(
        context,
        MaterialPageRoute(
          builder: (_) => PlanActivationScreen(
            lang: _curLang,
            isDark: _curDark,
            onLangChanged: widget.onLangChanged,
            onToggleTheme: widget.onToggleTheme,
          ),
        ),
      );
    } else {
      Navigator.push(
        context,
        MaterialPageRoute(
          builder: (_) => PermissionsScreen(
            lang: _curLang,
            isDark: _curDark,
            onLangChanged: widget.onLangChanged,
            onToggleTheme: widget.onToggleTheme,
          ),
        ),
      );
    }
  }

  void _showPrivacy() {
    showDialog(
      context: context,
      builder: (_) => AlertDialog(
        title: Text(AppStrings.t(_curLang, 'privacy')),
        content: Text(AppStrings.t(_curLang, 'privacy_body')),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context), child: const Text('OK')),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        top: true,
        bottom: true,
        child: Column(
          children: [
            Align(
              alignment: Alignment.topRight,
              child: Padding(
                padding: const EdgeInsets.only(top: 8, right: 12),
                child: IconButton(
                  icon: Icon(_curDark ? Icons.wb_sunny_rounded : Icons.nightlight_round),
                  onPressed: _flipTheme,
                ),
              ),
            ),
            Expanded(
              child: Center(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 12),
                  child: Column(
                    children: [
                      ClipRRect(
                        borderRadius: BorderRadius.circular(28),
                        child: Image.asset('assets/imagem_512x512-1.png', width: 112, height: 112),
                      ),
                      const SizedBox(height: 14),
                      const Text('AlertVoice', style: TextStyle(fontSize: 28, fontWeight: FontWeight.bold)),
                      const SizedBox(height: 6),
                      Text(AppStrings.t(_curLang, 'subtitle'), textAlign: TextAlign.center),
                      const SizedBox(height: 24),
                      Text(AppStrings.t(_curLang, 'choose_lang'), style: const TextStyle(fontWeight: FontWeight.w600)),
                      const SizedBox(height: 12),
                      Wrap(
                        spacing: 10,
                        children: [
                          ChoiceChip(label: const Text('English'), selected: _curLang == 'en', onSelected: (_) => _selectLang('en')),
                          ChoiceChip(label: const Text('Português'), selected: _curLang == 'pt', onSelected: (_) => _selectLang('pt')),
                          ChoiceChip(label: const Text('Español'), selected: _curLang == 'es', onSelected: (_) => _selectLang('es')),
                        ],
                      ),
                      const SizedBox(height: 28),
                      SizedBox(
                        width: double.infinity,
                        height: 52,
                        child: ElevatedButton(
                          style: ElevatedButton.styleFrom(
                            backgroundColor: const Color(0xFF25D366),
                            foregroundColor: Colors.black,
                          ),
                          onPressed: _goNext,
                          child: Text(AppStrings.t(_curLang, 'continue'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                        ),
                      ),
                      const SizedBox(height: 10),
                      TextButton(
                        onPressed: _showPrivacy,
                        child: Text(AppStrings.t(_curLang, 'privacy')),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            const Padding(padding: EdgeInsets.only(bottom: 6), child: BottomBannerWidget()),
          ],
        ),
      ),
    );
  }
}

class PermissionsScreen extends StatefulWidget {
  final String lang;
  final bool isDark;
  final Future<void> Function(String) onLangChanged;
  final Future<void> Function() onToggleTheme;

  const PermissionsScreen({
    super.key,
    required this.lang,
    required this.isDark,
    required this.onLangChanged,
    required this.onToggleTheme,
  });

  @override
  State<PermissionsScreen> createState() => _PermissionsScreenState();
}

class _PermissionsScreenState extends State<PermissionsScreen> with WidgetsBindingObserver {
  static const _channel = MethodChannel('com.lazaro.zenovoice/native');
  bool _notifOk = false;
  bool _alertOk = false;
  bool _batteryOk = false;
  Timer? _pollTimer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    notifGrantedNotifier.addListener(_onInstantNotifGrant);
    _checkAll();
    _pollTimer = Timer.periodic(const Duration(milliseconds: 400), (_) {
      if (!_notifOk || !_batteryOk || !_alertOk) {
        _checkAll();
      } else {
        _pollTimer?.cancel();
      }
    });
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    notifGrantedNotifier.removeListener(_onInstantNotifGrant);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void _onInstantNotifGrant() {
    if (notifGrantedNotifier.value && mounted) {
      setState(() => _notifOk = true);
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _checkAll();
      Future.delayed(const Duration(milliseconds: 600), _checkAll);
      Future.delayed(const Duration(milliseconds: 1200), _checkAll);
      Future.delayed(const Duration(milliseconds: 2000), _checkAll);
    }
  }

  Future<void> _checkAll() async {
    final n = await _channel.invokeMethod<bool>('isNotificationServiceEnabled') ?? false;
    final a = await Permission.notification.isGranted;
    final b = await _channel.invokeMethod<bool>('isBatteryUnrestricted') ?? false;
    if (!mounted) return;
    if (n != _notifOk || a != _alertOk || b != _batteryOk) {
      setState(() {
        _notifOk = n;
        _alertOk = a;
        _batteryOk = b;
      });
    }
  }

  void _promptGuideAndOpen(String messageKey, String methodToInvoke) {
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        content: Text(
          AppStrings.t(widget.lang, messageKey),
          style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
        actions: [
          ElevatedButton(
            style: ElevatedButton.styleFrom(
              backgroundColor: const Color(0xFF25D366),
              foregroundColor: Colors.black,
            ),
            onPressed: () {
              Navigator.pop(ctx);
              _channel.invokeMethod(methodToInvoke);
            },
            child: const Text('OK', style: TextStyle(fontWeight: FontWeight.bold)),
          ),
        ],
      ),
    );
  }

  Widget _permTile(String title, bool ok, VoidCallback onTap) {
    return Card(
      margin: const EdgeInsets.only(bottom: 12),
      child: ListTile(
        title: Text(title, style: const TextStyle(fontWeight: FontWeight.w600)),
        trailing: ElevatedButton(
          style: ElevatedButton.styleFrom(
            backgroundColor: ok ? Colors.green.shade700 : const Color(0xFF25D366),
            foregroundColor: ok ? Colors.white : Colors.black,
          ),
          onPressed: ok ? null : onTap,
          child: Text(AppStrings.t(widget.lang, ok ? 'granted' : 'grant')),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final allReady = _notifOk && _alertOk && _batteryOk;
    return Scaffold(
      appBar: AppBar(title: Text(AppStrings.t(widget.lang, 'perm_title'))),
      body: SafeArea(
        top: true,
        bottom: true,
        child: Column(
          children: [
            Expanded(
              child: ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  Text(AppStrings.t(widget.lang, 'perm_desc')),
                  const SizedBox(height: 18),
                  _permTile(
                    AppStrings.t(widget.lang, 'perm_notif'),
                    _notifOk,
                    () => _promptGuideAndOpen('notif_guide', 'openNotificationListenerSettings'),
                  ),
                  _permTile(AppStrings.t(widget.lang, 'perm_alert'), _alertOk, () async {
                    await Permission.notification.request();
                    _checkAll();
                  }),
                  _permTile(
                    AppStrings.t(widget.lang, 'perm_battery'),
                    _batteryOk,
                    () => _promptGuideAndOpen('battery_guide', 'requestBatteryUnrestricted'),
                  ),
                  const SizedBox(height: 22),
                  SizedBox(
                    height: 52,
                    child: ElevatedButton(
                      style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black),
                      onPressed: allReady
                          ? () => Navigator.pushReplacement(
                                context,
                                MaterialPageRoute(
                                  builder: (_) => PlanActivationScreen(
                                    lang: widget.lang,
                                    isDark: widget.isDark,
                                    onLangChanged: widget.onLangChanged,
                                    onToggleTheme: widget.onToggleTheme,
                                  ),
                                ),
                              )
                          : null,
                      child: Text(AppStrings.t(widget.lang, 'next'), style: const TextStyle(fontWeight: FontWeight.bold)),
                    ),
                  ),
                ],
              ),
            ),
            const Padding(padding: EdgeInsets.only(bottom: 6), child: BottomBannerWidget()),
          ],
        ),
      ),
    );
  }
}

class PlanActivationScreen extends StatefulWidget {
  final String lang;
  final bool isDark;
  final Future<void> Function(String) onLangChanged;
  final Future<void> Function() onToggleTheme;

  const PlanActivationScreen({
    super.key,
    required this.lang,
    required this.isDark,
    required this.onLangChanged,
    required this.onToggleTheme,
  });

  @override
  State<PlanActivationScreen> createState() => _PlanActivationScreenState();
}

class _PlanActivationScreenState extends State<PlanActivationScreen> {
  static const _channel = MethodChannel('com.lazaro.zenovoice/native');
  double _volume = 1.0;
  bool _loadingAd = false;
  bool _cancelled = false;
  RewardedAd? _preloadedAd;
  bool _isPreloading = false;

  @override
  void initState() {
    super.initState();
    _forceMaxVolumeOnOpen();
    _preloadAd();
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'onSystemVolumeChanged' && mounted) {
        final v = (call.arguments as num?)?.toDouble() ?? 1.0;
        setState(() => _volume = v.clamp(0.0, 1.0));
      }
    });
  }

  @override
  void dispose() {
    _preloadedAd?.dispose();
    super.dispose();
  }

  Future<void> _forceMaxVolumeOnOpen() async {
    await _channel.invokeMethod('setMediaVolume', {'level': 1.0});
    if (mounted) setState(() => _volume = 1.0);
  }

  void _preloadAd() {
    if (_preloadedAd != null || _isPreloading) return;
    _isPreloading = true;
    RewardedAd.load(
      adUnitId: 'ca-app-pub-1196327630205654/1906549270',
      request: const AdRequest(),
      rewardedAdLoadCallback: RewardedAdLoadCallback(
        onAdLoaded: (ad) {
          _isPreloading = false;
          if (!mounted) {
            ad.dispose();
            return;
          }
          _preloadedAd = ad;
        },
        onAdFailedToLoad: (_) {
          _isPreloading = false;
        },
      ),
    );
  }

  Future<void> _startAdSequence(int hours, int totalAds) async {
    if (_loadingAd) return;
    _cancelled = false;
    await _watchSingleAd(hours, 1, totalAds);
  }

  void _displayReadyAd(RewardedAd ad, int hours, int currentStep, int totalAds) {
    bool earned = false;
    ad.fullScreenContentCallback = FullScreenContentCallback(
      onAdDismissedFullScreenContent: (closedAd) async {
        closedAd.dispose();
        if (!mounted) return;
        setState(() => _loadingAd = false);
        if (!earned || _cancelled) return;
        if (currentStep >= totalAds) {
          await _grantAndGoToActiveScreen(hours);
        } else {
          _showNextAdPrompt(hours, currentStep, totalAds);
        }
      },
      onAdFailedToShowFullScreenContent: (failedAd, _) {
        failedAd.dispose();
        if (mounted) setState(() => _loadingAd = false);
      },
    );
    ad.show(onUserEarnedReward: (_, __) => earned = true);
    if (currentStep < totalAds) _preloadAd();
  }

  Future<void> _watchSingleAd(int hours, int currentStep, int totalAds) async {
    if (_cancelled || !mounted) return;
    final ready = _preloadedAd;
    if (ready != null) {
      _preloadedAd = null;
      _displayReadyAd(ready, hours, currentStep, totalAds);
      return;
    }
    setState(() => _loadingAd = true);
    RewardedAd.load(
      adUnitId: 'ca-app-pub-1196327630205654/1906549270',
      request: const AdRequest(),
      rewardedAdLoadCallback: RewardedAdLoadCallback(
        onAdLoaded: (ad) {
          if (_cancelled || !mounted) {
            ad.dispose();
            return;
          }
          _displayReadyAd(ad, hours, currentStep, totalAds);
        },
        onAdFailedToLoad: (_) {
          if (mounted) setState(() => _loadingAd = false);
        },
      ),
    );
  }

  void _showNextAdPrompt(int hours, int completedCount, int totalAds) {
    final nextStep = completedCount + 1;
    final bodyMsg = AppStrings.t(widget.lang, 'ad_step_msg')
        .replaceAll('{done}', '$completedCount')
        .replaceAll('{total}', '$totalAds');
    final nextBtnLabel = AppStrings.t(widget.lang, 'ad_next_btn')
        .replaceAll('{next}', '$nextStep')
        .replaceAll('{total}', '$totalAds');

    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(bodyMsg, style: const TextStyle(fontSize: 16)),
            const SizedBox(height: 18),
            ElevatedButton(
              style: ElevatedButton.styleFrom(
                backgroundColor: const Color(0xFF25D366),
                foregroundColor: Colors.black,
                minimumSize: const Size.fromHeight(46),
              ),
              onPressed: () {
                Navigator.pop(ctx);
                _watchSingleAd(hours, nextStep, totalAds);
              },
              child: Text(nextBtnLabel, style: const TextStyle(fontWeight: FontWeight.bold)),
            ),
            const SizedBox(height: 8),
            TextButton(
              onPressed: () {
                _cancelled = true;
                Navigator.pop(ctx);
              },
              child: Text(AppStrings.t(widget.lang, 'cancel'), style: const TextStyle(color: Colors.grey)),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _grantAndGoToActiveScreen(int hours) async {
    final now = DateTime.now().millisecondsSinceEpoch;
    final newExpiry = now + (hours * 3600000);
    await _channel.invokeMethod('setTimerState', {
      'expiryMillis': newExpiry,
      'activatedAt': now,
      'lang': widget.lang,
      'expiredTitle': AppStrings.t(widget.lang, 'expired_title'),
      'expiredBody': AppStrings.t(widget.lang, 'expired_body'),
    });
    if (!mounted) return;
    Navigator.pushAndRemoveUntil(
      context,
      MaterialPageRoute(
        builder: (_) => ActiveCountdownScreen(
          lang: widget.lang,
          isDark: widget.isDark,
          initialExpiry: newExpiry,
          onLangChanged: widget.onLangChanged,
          onToggleTheme: widget.onToggleTheme,
        ),
      ),
      (_) => false,
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(AppStrings.t(widget.lang, 'select_plan'))),
      body: SafeArea(
        top: true,
        bottom: true,
        child: Column(
          children: [
            Expanded(
              child: ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  Text(
                    AppStrings.t(widget.lang, 'vol_tip'),
                    style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: Color(0xFF25D366)),
                  ),
                  const SizedBox(height: 6),
                  Text('${AppStrings.t(widget.lang, 'volume')}: ${(_volume * 100).round()}%'),
                  Slider(
                    value: _volume,
                    activeColor: const Color(0xFF25D366),
                    onChanged: (v) async {
                      setState(() => _volume = v);
                      await _channel.invokeMethod('setMediaVolume', {'level': v});
                    },
                  ),
                  OutlinedButton.icon(
                    icon: const Icon(Icons.volume_up),
                    label: Text(AppStrings.t(widget.lang, 'test_voice')),
                    onPressed: () => _channel.invokeMethod('testVoice', {'text': AppStrings.t(widget.lang, 'test_phrase'), 'lang': widget.lang}),
                  ),
                  const SizedBox(height: 24),
                  if (_loadingAd) Center(child: Padding(padding: const EdgeInsets.all(12), child: Text(AppStrings.t(widget.lang, 'ad_loading')))),
                  ElevatedButton(
                    style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black, minimumSize: const Size.fromHeight(54)),
                    onPressed: _loadingAd ? null : () => _startAdSequence(24, 1),
                    child: Text(AppStrings.t(widget.lang, 'plan_24h'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                  ),
                  const SizedBox(height: 12),
                  ElevatedButton(
                    style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black, minimumSize: const Size.fromHeight(54)),
                    onPressed: _loadingAd ? null : () => _startAdSequence(72, 3),
                    child: Text(AppStrings.t(widget.lang, 'plan_3d'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                  ),
                  const SizedBox(height: 12),
                  ElevatedButton(
                    style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black, minimumSize: const Size.fromHeight(54)),
                    onPressed: _loadingAd ? null : () => _startAdSequence(168, 5),
                    child: Text(AppStrings.t(widget.lang, 'plan_7d'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                  ),
                ],
              ),
            ),
            const Padding(padding: EdgeInsets.only(bottom: 6), child: BottomBannerWidget()),
          ],
        ),
      ),
    );
  }
}

class ActiveCountdownScreen extends StatefulWidget {
  final String lang;
  final bool isDark;
  final int initialExpiry;
  final Future<void> Function(String) onLangChanged;
  final Future<void> Function() onToggleTheme;

  const ActiveCountdownScreen({
    super.key,
    required this.lang,
    required this.isDark,
    required this.initialExpiry,
    required this.onLangChanged,
    required this.onToggleTheme,
  });

  @override
  State<ActiveCountdownScreen> createState() => _ActiveCountdownScreenState();
}

class _ActiveCountdownScreenState extends State<ActiveCountdownScreen> {
  static const _channel = MethodChannel('com.lazaro.zenovoice/native');
  late int _expiryMillis;
  double _volume = 1.0;
  bool _isPaused = false;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _expiryMillis = widget.initialExpiry;
    _initScreenState();
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'onSystemVolumeChanged' && mounted) {
        final v = (call.arguments as num?)?.toDouble() ?? 1.0;
        setState(() => _volume = v.clamp(0.0, 1.0));
      }
    });
    _timer = Timer.periodic(const Duration(seconds: 1), (_) => _tick());
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _initScreenState() async {
    await _channel.invokeMethod('setMediaVolume', {'level': 1.0});
    final paused = await _channel.invokeMethod<bool>('getPausedState') ?? false;
    if (mounted) {
      setState(() {
        _volume = 1.0;
        _isPaused = paused;
      });
    }
  }

  Future<void> _toggleTempPause() async {
    final nextState = !_isPaused;
    await _channel.invokeMethod('setPausedState', {'paused': nextState});
    if (mounted) setState(() => _isPaused = nextState);
  }

  Future<void> _tick() async {
    if (_expiryMillis > 0 && DateTime.now().millisecondsSinceEpoch >= _expiryMillis) {
      await _stopAndGoHome(expired: true);
    } else if (mounted) {
      setState(() {});
    }
  }

  String _formatRemaining() {
    final diff = _expiryMillis - DateTime.now().millisecondsSinceEpoch;
    if (diff <= 0) return '00d 00h 00m 00s';
    final d = diff ~/ 86400000;
    final h = (diff % 86400000) ~/ 3600000;
    final m = (diff % 3600000) ~/ 60000;
    final s = (diff % 60000) ~/ 1000;
    return '${d.toString().padLeft(2, '0')}d ${h.toString().padLeft(2, '0')}h ${m.toString().padLeft(2, '0')}m ${s.toString().padLeft(2, '0')}s';
  }

  Future<void> _stopAndGoHome({required bool expired}) async {
    _timer?.cancel();
    await _channel.invokeMethod('setTimerState', {
      'expiryMillis': 0,
      'activatedAt': 0,
      'lang': widget.lang,
      'expiredTitle': AppStrings.t(widget.lang, 'expired_title'),
      'expiredBody': AppStrings.t(widget.lang, 'expired_body'),
    });
    await _channel.invokeMethod('stopAllVoice');
    if (expired) {
      await _channel.invokeMethod('showSilentExpiredNotification', {
        'title': AppStrings.t(widget.lang, 'expired_title'),
        'body': AppStrings.t(widget.lang, 'expired_body'),
      });
    }
    if (!mounted) return;
    Navigator.pushAndRemoveUntil(
      context,
      MaterialPageRoute(
        builder: (_) => WelcomeScreen(
          lang: widget.lang,
          isDark: widget.isDark,
          onLangChanged: widget.onLangChanged,
          onToggleTheme: widget.onToggleTheme,
        ),
      ),
      (_) => false,
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('AlertVoice')),
      body: SafeArea(
        top: true,
        bottom: true,
        child: Column(
          children: [
            Expanded(
              child: ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  Card(
                    color: _isPaused ? Colors.blueGrey.shade800 : const Color(0xFF075E54),
                    child: Padding(
                      padding: const EdgeInsets.all(22),
                      child: Column(
                        children: [
                          Icon(
                            _isPaused ? Icons.voice_over_off : Icons.record_voice_over,
                            size: 46,
                            color: _isPaused ? Colors.amber : const Color(0xFF25D366),
                          ),
                          const SizedBox(height: 8),
                          Text(
                            AppStrings.t(widget.lang, _isPaused ? 'paused_title' : 'active_title'),
                            style: const TextStyle(fontSize: 19, fontWeight: FontWeight.bold, color: Colors.white),
                            textAlign: TextAlign.center,
                          ),
                          const SizedBox(height: 6),
                          Text(AppStrings.t(widget.lang, 'remaining'), style: const TextStyle(color: Colors.white70)),
                          const SizedBox(height: 6),
                          Text(_formatRemaining(), style: const TextStyle(fontSize: 26, fontWeight: FontWeight.bold, color: Color(0xFF25D366))),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 16),
                  Text(
                    AppStrings.t(widget.lang, 'vol_tip'),
                    style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: Color(0xFF25D366)),
                  ),
                  const SizedBox(height: 6),
                  Text('${AppStrings.t(widget.lang, 'volume')}: ${(_volume * 100).round()}%'),
                  Slider(
                    value: _volume,
                    activeColor: const Color(0xFF25D366),
                    onChanged: (v) async {
                      setState(() => _volume = v);
                      await _channel.invokeMethod('setMediaVolume', {'level': v});
                    },
                  ),
                  OutlinedButton.icon(
                    icon: const Icon(Icons.volume_up),
                    label: Text(AppStrings.t(widget.lang, 'test_voice')),
                    onPressed: () => _channel.invokeMethod('testVoice', {'text': AppStrings.t(widget.lang, 'test_phrase'), 'lang': widget.lang}),
                  ),
                  const SizedBox(height: 14),
                  ElevatedButton.icon(
                    style: ElevatedButton.styleFrom(
                      backgroundColor: _isPaused ? const Color(0xFF25D366) : Colors.amber.shade700,
                      foregroundColor: Colors.black,
                      minimumSize: const Size.fromHeight(50),
                    ),
                    icon: Icon(_isPaused ? Icons.play_arrow_rounded : Icons.pause_circle_filled),
                    label: Text(
                      AppStrings.t(widget.lang, _isPaused ? 'resume_temp' : 'pause_temp'),
                      style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold),
                    ),
                    onPressed: _toggleTempPause,
                  ),
                  const SizedBox(height: 14),
                  ElevatedButton.icon(
                    style: ElevatedButton.styleFrom(backgroundColor: Colors.red.shade700, foregroundColor: Colors.white, minimumSize: const Size.fromHeight(50)),
                    icon: const Icon(Icons.power_settings_new),
                    label: Text(AppStrings.t(widget.lang, 'turn_off'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                    onPressed: () => _stopAndGoHome(expired: false),
                  ),
                ],
              ),
            ),
            const Padding(padding: EdgeInsets.only(bottom: 6), child: BottomBannerWidget()),
          ],
        ),
      ),
    );
  }
}
