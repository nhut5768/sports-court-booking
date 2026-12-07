import 'dart:async';
import 'dart:convert';

import 'package:file_selector/file_selector.dart';
import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:webview_flutter/webview_flutter.dart';
import 'package:webview_flutter_android/webview_flutter_android.dart';
import 'package:webview_windows/webview_windows.dart' as win;

import 'app_config.dart';
import 'google_login.dart';

/// What the app shell needs from a web view, on Android (system WebView) and on Windows
/// (Edge WebView2, so the app can run from VS Code without an Android emulator).
abstract class SnBrowser {
  SnBrowser({
    required this.base,
    required this.onProgress,
    required this.onPageStarted,
    required this.onPageFinished,
    required this.onError,
    required this.onMessage,
    required this.onExternal,
    this.onGoogleLogin,
  });

  final Uri base;
  final ValueChanged<int> onProgress;
  final VoidCallback onPageStarted;
  final VoidCallback onPageFinished;
  final VoidCallback onError;
  final ValueChanged<String> onMessage;
  final ValueChanged<Uri> onExternal;

  /// The site's "Sign in with Google" button was pressed (Android only; see google_login.dart).
  final VoidCallback? onGoogleLogin;

  static const userAgentSuffix = ' SanNhaApp/1.0';

  /// Android or Windows, depending on where the app runs.
  factory SnBrowser.forPlatform({
    required Uri base,
    required ValueChanged<int> onProgress,
    required VoidCallback onPageStarted,
    required VoidCallback onPageFinished,
    required VoidCallback onError,
    required ValueChanged<String> onMessage,
    required ValueChanged<Uri> onExternal,
    VoidCallback? onGoogleLogin,
  }) {
    if (!kIsWeb && defaultTargetPlatform == TargetPlatform.windows) {
      return _WindowsBrowser(
        base: base,
        onProgress: onProgress,
        onPageStarted: onPageStarted,
        onPageFinished: onPageFinished,
        onError: onError,
        onMessage: onMessage,
        onExternal: onExternal,
      );
    }
    return _MobileBrowser(
      base: base,
      onProgress: onProgress,
      onPageStarted: onPageStarted,
      onPageFinished: onPageFinished,
      onError: onError,
      onMessage: onMessage,
      onExternal: onExternal,
      onGoogleLogin: onGoogleLogin,
    );
  }

  Future<void> initialize();
  Widget view();
  Future<void> load(Uri uri, {Map<String, String> headers = const {}});
  Future<bool> canGoBack();
  Future<void> goBack();
  Future<String?> currentUrl();
  Future<void> runScript(String script);
  void dispose() {}
}

/// Android (and iOS): webview_flutter, with links filtered before they load.
class _MobileBrowser extends SnBrowser {
  _MobileBrowser({
    required super.base,
    required super.onProgress,
    required super.onPageStarted,
    required super.onPageFinished,
    required super.onError,
    required super.onMessage,
    required super.onExternal,
    super.onGoogleLogin,
  });

  late final WebViewController _web;

  @override
  Future<void> initialize() async {
    _web = WebViewController()
      ..setJavaScriptMode(JavaScriptMode.unrestricted)
      ..setBackgroundColor(Colors.white)
      ..addJavaScriptChannel('SanNhaApp', onMessageReceived: (message) => onMessage(message.message))
      ..setNavigationDelegate(NavigationDelegate(
        onNavigationRequest: (request) {
          final uri = Uri.tryParse(request.url);
          if (uri == null) return NavigationDecision.prevent;
          switch (classifyLink(uri, base: base)) {
            case LinkTarget.inApp:
              final googleLogin = onGoogleLogin;
              if (googleLogin != null && GoogleLogin.isGoogleButton(uri)) {
                googleLogin();
                return NavigationDecision.prevent;
              }
              return NavigationDecision.navigate;
            case LinkTarget.blocked:
              return NavigationDecision.prevent;
            case LinkTarget.external:
              onExternal(uri);
              return NavigationDecision.prevent;
          }
        },
        onProgress: onProgress,
        onPageStarted: (_) => onPageStarted(),
        onPageFinished: (_) => onPageFinished(),
        onWebResourceError: (error) {
          if (error.isForMainFrame ?? true) onError();
        },
      ));
    final agent = await _web.getUserAgent();
    await _web.setUserAgent('${agent ?? ''}${SnBrowser.userAgentSuffix} (Android)');
    final platform = _web.platform;
    if (platform is AndroidWebViewController) {
      await platform.setMediaPlaybackRequiresUserGesture(true);
      await platform.setOnShowFileSelector(_pickFiles);
    }
  }

  /// Photo uploads (court pictures) through the system file picker.
  Future<List<String>> _pickFiles(FileSelectorParams params) async {
    final groups = [
      XTypeGroup(label: 'Ảnh', mimeTypes: params.acceptTypes.where((type) => type.contains('/')).toList()),
    ];
    final files = params.mode == FileSelectorMode.openMultiple
        ? await openFiles(acceptedTypeGroups: groups)
        : [if (await openFile(acceptedTypeGroups: groups) case final file?) file];
    return files.map((file) => Uri.file(file.path).toString()).toList();
  }

  @override
  Widget view() => WebViewWidget(controller: _web);
  @override
  Future<void> load(Uri uri, {Map<String, String> headers = const {}}) => _web.loadRequest(uri, headers: headers);
  @override
  Future<bool> canGoBack() => _web.canGoBack();
  @override
  Future<void> goBack() => _web.goBack();
  @override
  Future<String?> currentUrl() => _web.currentUrl();
  @override
  Future<void> runScript(String script) => _web.runJavaScript(script);
}

/// Windows: Edge WebView2. Navigation cannot be vetoed here, so external links are caught by a
/// click listener in the page (see [windowsLinkScript]) and, as a fallback, sent back when they load.
class _WindowsBrowser extends SnBrowser {
  _WindowsBrowser({
    required super.base,
    required super.onProgress,
    required super.onPageStarted,
    required super.onPageFinished,
    required super.onError,
    required super.onMessage,
    required super.onExternal,
  });

  final _web = win.WebviewController();
  final _subscriptions = <StreamSubscription<dynamic>>[];
  bool _canGoBack = false;
  String? _url;

  @override
  Future<void> initialize() async {
    await _web.initialize();
    await _web.setBackgroundColor(Colors.white);
    await _web.setPopupWindowPolicy(win.WebviewPopupWindowPolicy.sameWindow);
    await _web.setUserAgent('Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) '
        'Chrome/126.0 Mobile Safari/537.36${SnBrowser.userAgentSuffix} (Windows)');
    await _web.addScriptToExecuteOnDocumentCreated(windowsBridgeScript);
    _subscriptions
      ..add(_web.loadingState.listen((state) {
        if (state == win.LoadingState.loading) {
          onPageStarted();
          onProgress(35);
        } else if (state == win.LoadingState.navigationCompleted) {
          onProgress(100);
          onPageFinished();
        }
      }))
      ..add(_web.historyChanged.listen((history) => _canGoBack = history.canGoBack))
      ..add(_web.onLoadError.listen((_) => onError()))
      ..add(_web.webMessage.listen((message) => onMessage(message is String ? message : jsonEncode(message))))
      ..add(_web.url.listen((url) {
        _url = url;
        final uri = Uri.tryParse(url);
        if (uri != null && classifyLink(uri, base: base) != LinkTarget.inApp) {
          if (_canGoBack) _web.goBack();
          if (classifyLink(uri, base: base) == LinkTarget.external) onExternal(uri);
        }
      }));
  }

  @override
  Widget view() => win.Webview(_web);
  @override
  Future<void> load(Uri uri, {Map<String, String> headers = const {}}) => _web.loadUrl(uri.toString());
  @override
  Future<bool> canGoBack() async => _canGoBack;
  @override
  Future<void> goBack() => _web.goBack();
  @override
  Future<String?> currentUrl() async => _url;
  @override
  Future<void> runScript(String script) async {
    await _web.executeScript(script);
  }

  @override
  void dispose() {
    for (final subscription in _subscriptions) {
      subscription.cancel();
    }
    _web.dispose();
  }
}

/// WebView2 has no named JavaScript channel: expose the same `SanNhaApp.postMessage` as Android,
/// and send clicks on links to other sites to the app instead of loading them in the window.
const windowsBridgeScript = r'''
(() => {
  if (window.SanNhaApp || !window.chrome || !window.chrome.webview) return;
  window.SanNhaApp = {postMessage: message => window.chrome.webview.postMessage(message)};
  document.addEventListener('click', event => {
    const link = event.target.closest && event.target.closest('a[href]');
    if (!link) return;
    const url = new URL(link.href, location.href);
    const same = url.host === location.host || url.host === 'www.' + location.host;
    if ((url.protocol === 'http:' || url.protocol === 'https:') && same) return;
    event.preventDefault();
    window.chrome.webview.postMessage(JSON.stringify({open: url.href}));
  }, true);
})();
''';
