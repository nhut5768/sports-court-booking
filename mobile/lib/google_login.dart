import 'dart:convert';
import 'dart:math';

import 'package:crypto/crypto.dart';

/// Google sign-in for the app. Google refuses to sign in inside a web view, so:
/// 1. the app keeps a secret verifier and opens `/app/login/google?challenge=...` in a browser tab;
/// 2. after Google, the site sends the tab back to the app as `sannha://login?code=...`;
/// 3. the web view opens `/app/login/exchange` with the code and the verifier and is signed in.
/// The code is useless without the verifier, which never leaves the app until that last step.
class GoogleLogin {
  GoogleLogin({Random? random}) : _random = random ?? Random.secure();

  final Random _random;
  String? _verifier;

  /// Header the site requires on the exchange, so another page cannot start it.
  static const exchangeHeaders = {'X-SanNha-App': 'google-login'};

  /// The site's Google button, which the app takes over.
  static bool isGoogleButton(Uri uri) => uri.path == '/oauth2/authorization/google';

  /// base64url(SHA-256(verifier)) without padding (PKCE "S256").
  static String challengeOf(String verifier) =>
      base64Url.encode(sha256.convert(ascii.encode(verifier)).bytes).replaceAll('=', '');

  /// Starts a sign-in: the page to open in the browser tab.
  Uri start(Uri base) {
    final bytes = List<int>.generate(32, (_) => _random.nextInt(256));
    final verifier = base64Url.encode(bytes).replaceAll('=', '');
    _verifier = verifier;
    return base.replace(path: '/app/login/google', queryParameters: {'challenge': challengeOf(verifier)});
  }

  /// The page that signs the web view in, for a `sannha://login?code=...` link; null when the link
  /// is not ours, malformed, or no sign-in was started in this app session. Each start is used once.
  Uri? finish(Uri link, Uri base) {
    if (link.scheme != 'sannha' || link.host != 'login') return null;
    final code = link.queryParameters['code'];
    final verifier = _verifier;
    if (code == null || !RegExp(r'^[A-Za-z0-9_-]{43}$').hasMatch(code) || verifier == null) return null;
    _verifier = null;
    return base.replace(path: '/app/login/exchange', queryParameters: {'code': code, 'verifier': verifier});
  }
}
