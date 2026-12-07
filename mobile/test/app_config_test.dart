import 'package:flutter_test/flutter_test.dart';
import 'package:sannha_app/app_config.dart';

void main() {
  final base = Uri.parse('https://sannha.site');

  group('classifyLink', () {
    test('keeps Sân Nhà pages inside the app', () {
      expect(classifyLink(Uri.parse('https://sannha.site/courts/3'), base: base), LinkTarget.inApp);
      expect(classifyLink(Uri.parse('https://www.sannha.site/'), base: base), LinkTarget.inApp);
      expect(classifyLink(Uri.parse('about:blank'), base: base), LinkTarget.inApp);
    });

    test('opens other websites and apps outside', () {
      expect(classifyLink(Uri.parse('https://maps.google.com/?q=1'), base: base), LinkTarget.external);
      expect(classifyLink(Uri.parse('tel:0900000000'), base: base), LinkTarget.external);
      expect(classifyLink(Uri.parse('https://zalo.me/0900000000'), base: base), LinkTarget.external);
      expect(classifyLink(Uri.parse('https://sannha.site.evil.example/'), base: base), LinkTarget.external);
    });

    test('blocks local files and script urls', () {
      expect(classifyLink(Uri.parse('file:///sdcard/a.png'), base: base), LinkTarget.blocked);
      expect(classifyLink(Uri.parse('javascript:alert(1)'), base: base), LinkTarget.blocked);
    });

    test('respects the port of a local server', () {
      final local = Uri.parse('http://10.0.2.2:8084');
      expect(classifyLink(Uri.parse('http://10.0.2.2:8084/owner'), base: local), LinkTarget.inApp);
      expect(classifyLink(Uri.parse('http://10.0.2.2:9000/'), base: local), LinkTarget.external);
    });
  });

  group('tabIndexFor', () {
    test('picks the most specific tab', () {
      expect(tabIndexFor('/', customerTabs), 0);
      expect(tabIndexFor('/matches/12', customerTabs), 1);
      expect(tabIndexFor('/owner/messages', ownerTabs), 2);
      expect(tabIndexFor('/owner/bookings/4', ownerTabs), 0);
      expect(tabIndexFor('/courts/1', customerTabs), -1);
    });
  });
}
