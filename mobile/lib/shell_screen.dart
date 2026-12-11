import 'dart:async';
import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

import 'app_config.dart';
import 'browser.dart';
import 'google_login.dart';
import 'offline_view.dart';
import 'splash_overlay.dart';

/// The app: the Sân Nhà website in a web view, with a native bottom bar, splash, progress bar,
/// offline screen, back handling and links to other apps (bank, Zalo, maps, phone).
class ShellScreen extends StatefulWidget {
  const ShellScreen({super.key});

  @override
  State<ShellScreen> createState() => _ShellScreenState();
}

class _ShellScreenState extends State<ShellScreen> {
  final Uri _base = Uri.parse(kBaseUrl);
  late final SnBrowser _browser;
  bool _ready = false;
  List<AppTab> _tabs = customerTabs;
  int _tab = 0;
  int _progress = 0;
  bool _offline = false;
  bool _firstPageShown = false;
  Timer? _splashTimeout;
  final GoogleLogin _googleLogin = GoogleLogin();

  /// `sannha://login?code=...` links, delivered by MainActivity.kt (Android).
  static const _links = MethodChannel('vn.uth.sannha/links');

  /// Small adjustments for the app: the native bottom bar replaces the top info strip and the
  /// footer link grid; the page tells the app whether it is the owner workspace.
  static const _appTweaks = r'''
(() => {
  document.documentElement.classList.add('sn-in-app');
  if (!document.getElementById('sn-app-style')) {
    const style = document.createElement('style');
    style.id = 'sn-app-style';
    style.textContent = '.sn-topbar,.site-footer .footer-grid,.sn-back-top{display:none!important}'
      + '.site-footer{margin-top:24px!important}.sn-season-toggle{bottom:16px!important}'
      + 'html{scrollbar-width:none}::-webkit-scrollbar{display:none}';
    document.head.appendChild(style);
  }
  const owner = !!document.querySelector('.workspace-nav');
  if (window.SanNhaApp) SanNhaApp.postMessage(JSON.stringify({owner, path: location.pathname}));
})();
''';

  @override
  void initState() {
    super.initState();
    _browser = SnBrowser.forPlatform(
      base: _base,
      onProgress: (value) => _update(() => _progress = value),
      onPageStarted: () => _update(() => _offline = false),
      onPageFinished: () {
        _browser.runScript(_appTweaks);
        _hideSplash();
      },
      onError: () {
        _update(() => _offline = true);
        _hideSplash();
      },
      onMessage: _onPageMessage,
      onExternal: _openOutside,
      onGoogleLogin: _startGoogleLogin,
    );
    _links.setMethodCallHandler((call) async {
      if (call.method == 'link' && call.arguments is String) _onLoginLink(call.arguments as String);
    });
    _start();
    _splashTimeout = Timer(const Duration(seconds: 8), _hideSplash);
  }

  Future<void> _start() async {
    try {
      await _browser.initialize();
      _update(() => _ready = true);
      await _browser.load(_base);
    } catch (_) {
      _update(() => _offline = true);
      _hideSplash();
    }
    // The app was closed while Google signed in, then reopened by the link.
    try {
      final link = await _links.invokeMethod<String>('initialLink');
      if (link != null) _onLoginLink(link);
    } on MissingPluginException {
      // Not Android: no links.
    } on PlatformException {
      // No link.
    }
  }

  /// Google refuses web views: sign in through a browser tab instead (see google_login.dart).
  Future<void> _startGoogleLogin() async {
    final page = _googleLogin.start(_base);
    for (final mode in [LaunchMode.inAppBrowserView, LaunchMode.externalApplication]) {
      try {
        if (await launchUrl(page, mode: mode)) return;
      } catch (_) {
        // Try the next way.
      }
    }
    _say('Không mở được trình duyệt để đăng nhập Google.');
  }

  void _onLoginLink(String raw) {
    final link = Uri.tryParse(raw);
    final page = link == null ? null : _googleLogin.finish(link, _base);
    if (page == null) {
      _say('Phiên đăng nhập Google đã hết hạn. Hãy bấm Đăng nhập bằng Google lại.');
      return;
    }
    _browser.load(page, headers: GoogleLogin.exchangeHeaders);
  }

  void _say(String message) {
    if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(message)));
  }

  @override
  void dispose() {
    _splashTimeout?.cancel();
    _browser.dispose();
    super.dispose();
  }

  void _update(VoidCallback change) {
    if (mounted) setState(change);
  }

  void _hideSplash() {
    if (!_firstPageShown) _update(() => _firstPageShown = true);
  }

  void _onPageMessage(String raw) {
    Map<String, dynamic> info;
    try {
      info = jsonDecode(raw) as Map<String, dynamic>;
    } catch (_) {
      return; // Not one of our messages.
    }
    final open = info['open'];
    if (open is String) {
      final uri = Uri.tryParse(open);
      if (uri != null && classifyLink(uri, base: _base) == LinkTarget.external) _openOutside(uri);
      return;
    }
    final tabs = info['owner'] == true ? ownerTabs : customerTabs;
    final index = tabIndexFor('${info['path'] ?? '/'}', tabs);
    _update(() {
      _tabs = tabs;
      if (index >= 0) _tab = index;
      if (_tab >= _tabs.length) _tab = 0;
    });
  }

  /// Opens bank apps, Zalo, maps, phone and other websites outside the app. Android `intent://`
  /// links fall back to their `browser_fallback_url` when the target app is not installed.
  Future<void> _openOutside(Uri uri) async {
    var target = uri;
    if (uri.scheme == 'intent') {
      final fallback = RegExp(r'S\.browser_fallback_url=([^;]+)').firstMatch(uri.toString());
      if (fallback != null) target = Uri.parse(Uri.decodeComponent(fallback.group(1)!));
    }
    var opened = false;
    try {
      opened = await launchUrl(target, mode: LaunchMode.externalApplication);
    } catch (_) {
      opened = false;
    }
    if (!opened && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Không mở được liên kết này trên máy.')));
    }
  }

  void _selectTab(int index) {
    setState(() => _tab = index);
    _browser.load(_base.resolve(_tabs[index].path));
  }

  Future<void> _reload() async {
    setState(() => _offline = false);
    final current = await _browser.currentUrl();
    await _browser.load(Uri.parse(current == null || current.startsWith('about:') ? kBaseUrl : current));
  }

  Future<void> _onBack() async {
    if (await _browser.canGoBack()) {
      await _browser.goBack();
    } else if (_tab != 0) {
      _selectTab(0);
    } else {
      await SystemNavigator.pop();
    }
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _onBack();
      },
      child: Scaffold(
        body: Stack(
          children: [
            SafeArea(
              bottom: false,
              child: Column(
                children: [
                  AnimatedOpacity(
                    opacity: _progress < 100 ? 1 : 0,
                    duration: const Duration(milliseconds: 250),
                    child: LinearProgressIndicator(
                      value: _progress / 100,
                      minHeight: 3,
                      color: SnColors.green,
                      backgroundColor: SnColors.line,
                    ),
                  ),
                  Expanded(
                    child: _offline
                        ? OfflineView(onRetry: _reload)
                        : _ready
                            ? _browser.view()
                            : const SizedBox.shrink(),
                  ),
                ],
              ),
            ),
            IgnorePointer(
              ignoring: _firstPageShown,
              child: AnimatedOpacity(
                opacity: _firstPageShown ? 0 : 1,
                duration: const Duration(milliseconds: 450),
                child: const SplashOverlay(),
              ),
            ),
          ],
        ),
        bottomNavigationBar: NavigationBar(
          selectedIndex: _tab,
          height: 66,
          onDestinationSelected: _selectTab,
          destinations: [
            for (final tab in _tabs)
              NavigationDestination(icon: Icon(tab.icon), selectedIcon: Icon(tab.selectedIcon), label: tab.label),
          ],
        ),
      ),
    );
  }
}
