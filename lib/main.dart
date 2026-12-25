import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:google_mobile_ads/google_mobile_ads.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await MobileAds.instance.initialize();
  runApp(const ZenoVoiceApp());
}

class ZenoVoiceApp extends StatefulWidget {
  const ZenoVoiceApp({super.key});
  @override
  State<ZenoVoiceApp> createState() => _ZenoVoiceAppState();
}

class _ZenoVoiceAppState extends State<ZenoVoiceApp> {
  String _lang = 'en';
  bool _isDark = true;
  bool _loaded = false;

  @override
  void initState() {
    super.initState();
    _loadPrefs();
  }

  Future<void> _loadPrefs() async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      _lang = prefs.getString('app_lang') ?? 'en';
      _isDark = prefs.getBool('is_dark') ?? true;
      _loaded = true;
    });
  }

  Future<void> _setLang(String code) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('app_lang', code);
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
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'ZenoVoice',
      theme: ThemeData(
        brightness: _isDark ? Brightness.dark : Brightness.light,
        scaffoldBackgroundColor: _isDark ? const Color(0xFF0B141A) : const Color(0xFFF4F7F6),
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF25D366),
          brightness: _isDark ? Brightness.dark : Brightness.light,
        ),
        useMaterial3: true,
      ),
      home: WelcomeLanguageScreen(
        lang: _lang,
        isDark: _isDark,
        onLangChanged: _setLang,
        onToggleTheme: _toggleTheme,
      ),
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
      'privacy_body': 'ZenoVoice processes incoming private chat and missed call notifications locally in temporary memory solely to read them aloud. No messages, contacts, or audio are ever stored or sent to external servers. Independent utility app not affiliated with WhatsApp or Meta.',
      'perm_title': 'Required Permissions',
      'perm_desc': 'Grant these permissions once so ZenoVoice can read private alerts and show the floating stop bar.',
      'perm_notif': '1. Notification Access',
      'perm_overlay': '2. Floating Stop Bar Overlay',
      'perm_alert': '3. Silent Status Notification',
      'granted': 'Granted ✓',
      'grant': 'Enable',
      'next': 'Open Control Panel',
      'active_title': 'Voice Reader Active',
      'paused_title': 'Voice Reader Paused',
      'volume': 'Media Voice Volume',
      'test_voice': 'Test Female Voice',
      'test_phrase': 'Hello! ZenoVoice is active and ready to read your private messages.',
      'plan_24h': '24 Hours (1 Ad)',
      'plan_3d': '3 Days (3 Ads)',
      'plan_7d': '7 Days (5 Ads)',
      'turn_off': 'Turn Off Voice Reader',
      'expired_title': 'ZenoVoice Paused • Time Expired',
      'expired_body': 'Your voice reader timer has ended. Tap to reactivate for 1, 3, or 7 days.',
      'ad_loading': 'Loading rewarded ad, please wait...',
    },
    'pt': {
      'subtitle': 'Leitor de Voz para Mensagens Privadas e Ligações',
      'choose_lang': 'Escolha seu idioma',
      'continue': 'Continuar',
      'privacy': 'Política de Privacidade',
      'privacy_body': 'O ZenoVoice processa notificações de mensagens privadas e ligações perdidas apenas na memória temporária do aparelho para lê-las em voz alta. Nenhuma mensagem, contato ou áudio é salvo ou enviado para servidores. Aplicativo independente sem vínculo com WhatsApp ou Meta.',
      'perm_title': 'Permissões Necessárias',
      'perm_desc': 'Libere estas permissões apenas na primeira vez para ler mensagens privadas e exibir a barra flutuante.',
      'perm_notif': '1. Acesso às Notificações',
      'perm_overlay': '2. Barra Flutuante no Topo',
      'perm_alert': '3. Notificação Silenciosa de Status',
      'granted': 'Ativado ✓',
      'grant': 'Ativar',
      'next': 'Abrir Painel Principal',
      'active_title': 'Leitor de Voz Ativo',
      'paused_title': 'Leitor de Voz Pausado',
      'volume': 'Volume da Voz (Mídia)',
      'test_voice': 'Testar Voz Feminina',
      'test_phrase': 'Olá! O ZenoVoice está ativo e pronto para ler suas mensagens privadas.',
      'plan_24h': '24 Horas (1 Anúncio)',
      'plan_3d': '3 Dias (3 Anúncios)',
      'plan_7d': '7 Dias (5 Anúncios)',
      'turn_off': 'Desligar Leitor de Voz',
      'expired_title': 'ZenoVoice Pausado • Tempo Expirado',
      'expired_body': 'Seu tempo de leitura por voz terminou. Toque para reativar por 1, 3 ou 7 dias.',
      'ad_loading': 'Carregando anúncio premiado, aguarde...',
    },
    'es': {
      'subtitle': 'Lector de Voz para Mensajes Privados y Llamadas',
      'choose_lang': 'Elige tu idioma',
      'continue': 'Continuar',
      'privacy': 'Política de Privacidad',
      'privacy_body': 'ZenoVoice procesa notificaciones de chats privados y llamadas perdidas localmente en memoria temporal solo para leerlas en voz alta. Nunca se guardan ni envían mensajes o contactos a servidores. Aplicación independiente sin afiliación con WhatsApp o Meta.',
      'perm_title': 'Permisos Necesarios',
      'perm_desc': 'Concede estos permisos una sola vez para leer alertas privadas y mostrar la barra flotante.',
      'perm_notif': '1. Acceso a Notificaciones',
      'perm_overlay': '2. Barra Flotante Superior',
      'perm_alert': '3. Notificación Silenciosa de Estado',
      'granted': 'Activado ✓',
      'grant': 'Activar',
      'next': 'Abrir Panel Principal',
      'active_title': 'Lector de Voz Activo',
      'paused_title': 'Lector de Voz Pausado',
      'volume': 'Volumen de Voz (Multimedia)',
      'test_voice': 'Probar Voz Femenina',
      'test_phrase': '¡Hola! ZenoVoice está activo y listo para leer tus mensajes privados.',
      'plan_24h': '24 Horas (1 Anuncio)',
      'plan_3d': '3 Días (3 Anuncios)',
      'plan_7d': '7 Días (5 Anuncios)',
      'turn_off': 'Apagar Lector de Voz',
      'expired_title': 'ZenoVoice Pausado • Tiempo Expirado',
      'expired_body': 'Tu tiempo de lectura por voz terminó. Toca para reactivar por 1, 3 o 7 días.',
      'ad_loading': 'Cargando anuncio premiado, espera...',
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
      adUnitId: 'ca-app-pub-3940256099942544/6300978111',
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
    if (!_ready || _banner == null) return const SizedBox(height: 50);
    return SizedBox(
      height: _banner!.size.height.toDouble(),
      width: _banner!.size.width.toDouble(),
      child: AdWidget(ad: _banner!),
    );
  }
}
class WelcomeLanguageScreen extends StatelessWidget {
  final String lang;
  final bool isDark;
  final Function(String) onLangChanged;
  final VoidCallback onToggleTheme;

  const WelcomeLanguageScreen({
    super.key,
    required this.lang,
    required this.isDark,
    required this.onLangChanged,
    required this.onToggleTheme,
  });

  Future<void> _goNext(BuildContext context) async {
    const channel = MethodChannel('com.lazaro.zenovoice/native');
    final notifOk = await channel.invokeMethod<bool>('isNotificationServiceEnabled') ?? false;
    final overlayOk = await channel.invokeMethod<bool>('canDrawOverlays') ?? false;
    final alertOk = await Permission.notification.isGranted;

    if (!context.mounted) return;
    if (notifOk && overlayOk && alertOk) {
      Navigator.push(context, MaterialPageRoute(builder: (_) => ControlPanelScreen(lang: lang, isDark: isDark)));
    } else {
      Navigator.push(context, MaterialPageRoute(builder: (_) => PermissionsScreen(lang: lang, isDark: isDark)));
    }
  }

  void _showPrivacy(BuildContext context) {
    showDialog(
      context: context,
      builder: (_) => AlertDialog(
        title: Text(AppStrings.t(lang, 'privacy')),
        content: Text(AppStrings.t(lang, 'privacy_body')),
        actions: [
          TextButton(onPressed: () => Navigator.pop(context), child: const Text('OK')),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        actions: [
          IconButton(
            icon: Icon(isDark ? Icons.wb_sunny_rounded : Icons.nightlight_round),
            onPressed: onToggleTheme,
          ),
        ],
      ),
      body: Column(
        children: [
          Expanded(
            child: Center(
              child: SingleChildScrollView(
                padding: const EdgeInsets.all(24),
                child: Column(
                  children: [
                    ClipRRect(
                      borderRadius: BorderRadius.circular(28),
                      child: Image.asset('assets/imagem_512x512-1.png', width: 115, height: 115),
                    ),
                    const SizedBox(height: 16),
                    const Text('ZenoVoice', style: TextStyle(fontSize: 28, fontWeight: FontWeight.bold)),
                    const SizedBox(height: 6),
                    Text(AppStrings.t(lang, 'subtitle'), textAlign: TextAlign.center),
                    const SizedBox(height: 28),
                    Text(AppStrings.t(lang, 'choose_lang'), style: const TextStyle(fontWeight: FontWeight.w600)),
                    const SizedBox(height: 12),
                    Wrap(
                      spacing: 10,
                      children: [
                        ChoiceChip(label: const Text('English'), selected: lang == 'en', onSelected: (_) => onLangChanged('en')),
                        ChoiceChip(label: const Text('Português'), selected: lang == 'pt', onSelected: (_) => onLangChanged('pt')),
                        ChoiceChip(label: const Text('Español'), selected: lang == 'es', onSelected: (_) => onLangChanged('es')),
                      ],
                    ),
                    const SizedBox(height: 30),
                    SizedBox(
                      width: double.infinity,
                      height: 52,
                      child: ElevatedButton(
                        style: ElevatedButton.styleFrom(
                          backgroundColor: const Color(0xFF25D366),
                          foregroundColor: Colors.black,
                        ),
                        onPressed: () => _goNext(context),
                        child: Text(AppStrings.t(lang, 'continue'), style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                      ),
                    ),
                    const SizedBox(height: 12),
                    TextButton(
                      onPressed: () => _showPrivacy(context),
                      child: Text(AppStrings.t(lang, 'privacy')),
                    ),
                  ],
                ),
              ),
            ),
          ),
          const BottomBannerWidget(),
        ],
      ),
    );
  }
}

class PermissionsScreen extends StatefulWidget {
  final String lang;
  final bool isDark;
  const PermissionsScreen({super.key, required this.lang, required this.isDark});

  @override
  State<PermissionsScreen> createState() => _PermissionsScreenState();
}

class _PermissionsScreenState extends State<PermissionsScreen> with WidgetsBindingObserver {
  static const _channel = MethodChannel('com.lazaro.zenovoice/native');
  bool _notifOk = false;
  bool _overlayOk = false;
  bool _alertOk = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _checkAll();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _checkAll();
  }

  Future<void> _checkAll() async {
    final n = await _channel.invokeMethod<bool>('isNotificationServiceEnabled') ?? false;
    final o = await _channel.invokeMethod<bool>('canDrawOverlays') ?? false;
    final a = await Permission.notification.isGranted;
    if (!mounted) return;
    setState(() {
      _notifOk = n;
      _overlayOk = o;
      _alertOk = a;
    });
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
    final allReady = _notifOk && _overlayOk && _alertOk;
    return Scaffold(
      appBar: AppBar(title: Text(AppStrings.t(widget.lang, 'perm_title'))),
      body: Column(
        children: [
          Expanded(
            child: ListView(
              padding: const EdgeInsets.all(20),
              children: [
                Text(AppStrings.t(widget.lang, 'perm_desc')),
                const SizedBox(height: 20),
                _permTile(AppStrings.t(widget.lang, 'perm_notif'), _notifOk, () => _channel.invokeMethod('openNotificationListenerSettings')),
                _permTile(AppStrings.t(widget.lang, 'perm_overlay'), _overlayOk, () => _channel.invokeMethod('openOverlaySettings')),
                _permTile(AppStrings.t(widget.lang, 'perm_alert'), _alertOk, () async {
                  await Permission.notification.request();
                  _checkAll();
                }),
                const SizedBox(height: 24),
                SizedBox(
                  height: 52,
                  child: ElevatedButton(
                    style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black),
                    onPressed: allReady
                        ? () => Navigator.pushReplacement(context, MaterialPageRoute(builder: (_) => ControlPanelScreen(lang: widget.lang, isDark: widget.isDark)))
                        : null,
                    child: Text(AppStrings.t(widget.lang, 'next'), style: const TextStyle(fontWeight: FontWeight.bold)),
                  ),
                ),
              ],
            ),
          ),
          const BottomBannerWidget(),
        ],
      ),
    );
  }
}

class ControlPanelScreen extends StatefulWidget {
  final String lang;
  final bool isDark;
  const ControlPanelScreen({super.key, required this.lang, required this.isDark});

  @override
  State<ControlPanelScreen> createState() => _ControlPanelScreenState();
}

class _ControlPanelScreenState extends State<ControlPanelScreen> {
  static const _channel = MethodChannel('com.lazaro.zenovoice/native');
  int _expiryMillis = 0;
  double _volume = 0.85;
  Timer? _timer;
  bool _loadingAd = false;

  @override
  void initState() {
    super.initState();
    _loadState();
    _timer = Timer.periodic(const Duration(seconds: 1), (_) => _tick());
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _loadState() async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      _expiryMillis = prefs.getInt('expiry_millis') ?? 0;
      _volume = prefs.getDouble('media_vol') ?? 0.85;
    });
  }

  Future<void> _tick() async {
    if (_expiryMillis > 0 && DateTime.now().millisecondsSinceEpoch >= _expiryMillis) {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setInt('expiry_millis', 0);
      setState(() => _expiryMillis = 0);
      await _channel.invokeMethod('stopAllVoice');
      await _channel.invokeMethod('showSilentExpiredNotification', {
        'title': AppStrings.t(widget.lang, 'expired_title'),
        'body': AppStrings.t(widget.lang, 'expired_body'),
      });
    } else if (_expiryMillis > 0) {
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

  Future<void> _activatePlan(int hours, int adsRequired) async {
    if (_loadingAd) return;
    setState(() => _loadingAd = true);
    int watched = 0;

    void showNextAd() {
      RewardedAd.load(
        adUnitId: 'ca-app-pub-3940256099942544/5224354917',
        request: const AdRequest(),
        rewardedAdLoadCallback: RewardedAdLoadCallback(
          onAdLoaded: (ad) {
            ad.fullScreenContentCallback = FullScreenContentCallback(
              onAdDismissedFullScreenContent: (ad) {
                ad.dispose();
                if (watched >= adsRequired) {
                  _grantTime(hours);
                } else {
                  showNextAd();
                }
              },
              onAdFailedToShowFullScreenContent: (ad, _) {
                ad.dispose();
                setState(() => _loadingAd = false);
              },
            );
            ad.show(onUserEarnedReward: (_, __) => watched++);
          },
          onAdFailedToLoad: (_) => setState(() => _loadingAd = false),
        ),
      );
    }

    showNextAd();
  }

  Future<void> _grantTime(int hours) async {
    final now = DateTime.now().millisecondsSinceEpoch;
    final base = _expiryMillis > now ? _expiryMillis : now;
    final newExpiry = base + (hours * 3600000);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setInt('expiry_millis', newExpiry);
    if (!mounted) return;
    setState(() {
      _expiryMillis = newExpiry;
      _loadingAd = false;
    });
  }

  Future<void> _turnOff() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setInt('expiry_millis', 0);
    await _channel.invokeMethod('stopAllVoice');
    if (!mounted) return;
    setState(() => _expiryMillis = 0);
  }

  @override
  Widget build(BuildContext context) {
    final isActive = _expiryMillis > DateTime.now().millisecondsSinceEpoch;
    return Scaffold(
      appBar: AppBar(title: const Text('ZenoVoice')),
      body: Column(
        children: [
          Expanded(
            child: ListView(
              padding: const EdgeInsets.all(20),
              children: [
                Card(
                  color: isActive ? const Color(0xFF075E54) : null,
                  child: Padding(
                    padding: const EdgeInsets.all(20),
                    child: Column(
                      children: [
                        Icon(isActive ? Icons.record_voice_over : Icons.voice_over_off, size: 44, color: isActive ? const Color(0xFF25D366) : Colors.grey),
                        const SizedBox(height: 8),
                        Text(AppStrings.t(widget.lang, isActive ? 'active_title' : 'paused_title'), style: const TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: Colors.white)),
                        const SizedBox(height: 8),
                        Text(_formatRemaining(), style: const TextStyle(fontSize: 24, fontWeight: FontWeight.bold, color: Color(0xFF25D366))),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                Text('${AppStrings.t(widget.lang, 'volume')}: ${(_volume * 100).round()}%'),
                Slider(
                  value: _volume,
                  activeColor: const Color(0xFF25D366),
                  onChanged: (v) async {
                    setState(() => _volume = v);
                    final prefs = await SharedPreferences.getInstance();
                    await prefs.setDouble('media_vol', v);
                    await _channel.invokeMethod('setMediaVolume', {'level': v});
                  },
                ),
                OutlinedButton.icon(
                  icon: const Icon(Icons.volume_up),
                  label: Text(AppStrings.t(widget.lang, 'test_voice')),
                  onPressed: () => _channel.invokeMethod('testVoice', {'text': AppStrings.t(widget.lang, 'test_phrase'), 'lang': widget.lang}),
                ),
                const SizedBox(height: 20),
                if (_loadingAd) Center(child: Padding(padding: const EdgeInsets.all(12), child: Text(AppStrings.t(widget.lang, 'ad_loading')))),
                ElevatedButton(
                  style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black, minimumSize: const Size.fromHeight(50)),
                  onPressed: _loadingAd ? null : () => _activatePlan(24, 1),
                  child: Text(AppStrings.t(widget.lang, 'plan_24h'), style: const TextStyle(fontWeight: FontWeight.bold)),
                ),
                const SizedBox(height: 10),
                ElevatedButton(
                  style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black, minimumSize: const Size.fromHeight(50)),
                  onPressed: _loadingAd ? null : () => _activatePlan(72, 3),
                  child: Text(AppStrings.t(widget.lang, 'plan_3d'), style: const TextStyle(fontWeight: FontWeight.bold)),
                ),
                const SizedBox(height: 10),
                ElevatedButton(
                  style: ElevatedButton.styleFrom(backgroundColor: const Color(0xFF25D366), foregroundColor: Colors.black, minimumSize: const Size.fromHeight(50)),
                  onPressed: _loadingAd ? null : () => _activatePlan(168, 5),
                  child: Text(AppStrings.t(widget.lang, 'plan_7d'), style: const TextStyle(fontWeight: FontWeight.bold)),
                ),
                const SizedBox(height: 20),
                if (isActive)
                  ElevatedButton.icon(
                    style: ElevatedButton.styleFrom(backgroundColor: Colors.red.shade700, foregroundColor: Colors.white, minimumSize: const Size.fromHeight(50)),
                    icon: const Icon(Icons.power_settings_new),
                    label: Text(AppStrings.t(widget.lang, 'turn_off'), style: const TextStyle(fontWeight: FontWeight.bold)),
                    onPressed: _turnOff,
                  ),
              ],
            ),
          ),
          const BottomBannerWidget(),
        ],
      ),
    );
  }
}
