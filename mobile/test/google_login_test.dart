import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:sannha_app/google_login.dart';

void main() {
  final base = Uri.parse('https://sannha.site');
  // Expected challenge computed independently:
  // printf %s VERIFIER | openssl dgst -sha256 -binary | base64url (same pair as the server test).
  const verifier = 'dBjftJeZ4CVP-mJ92K9GTE6zh0cJV1wsqyY93bD3UJE';
  const challenge = 'NXxmwsYJIvXvmQeItYW4RUIE11MGxf_sxa2LkuvsjWo';
  final code = 'A' * 43;

  test('challenge is base64url SHA-256 of the verifier', () {
    expect(GoogleLogin.challengeOf(verifier), challenge);
  });

  test('recognises the site Google button only', () {
    expect(GoogleLogin.isGoogleButton(base.resolve('/oauth2/authorization/google')), isTrue);
    expect(GoogleLogin.isGoogleButton(base.resolve('/login')), isFalse);
  });

  test('start opens the app login page with a challenge of a fresh verifier', () {
    final login = GoogleLogin(random: Random(1));
    final page = login.start(base);
    expect(page.origin, 'https://sannha.site');
    expect(page.path, '/app/login/google');
    expect(page.queryParameters['challenge'], matches(RegExp(r'^[A-Za-z0-9_-]{43}$')));

    final exchange = login.finish(Uri.parse('sannha://login?code=$code'), base)!;
    expect(exchange.path, '/app/login/exchange');
    expect(exchange.queryParameters['code'], code);
    expect(GoogleLogin.challengeOf(exchange.queryParameters['verifier']!), page.queryParameters['challenge']);
  });

  test('finish refuses links without a started login, foreign links and reuse', () {
    final login = GoogleLogin();
    expect(login.finish(Uri.parse('sannha://login?code=$code'), base), isNull, reason: 'not started');
    login.start(base);
    expect(login.finish(Uri.parse('sannha://other?code=$code'), base), isNull);
    expect(login.finish(Uri.parse('https://login?code=$code'), base), isNull);
    expect(login.finish(Uri.parse('sannha://login?code=short'), base), isNull);
    expect(login.finish(Uri.parse('sannha://login?code=$code'), base), isNotNull);
    expect(login.finish(Uri.parse('sannha://login?code=$code'), base), isNull, reason: 'used once');
  });
}
