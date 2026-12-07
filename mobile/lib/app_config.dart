import 'package:material_ui/material_ui.dart';

/// Web address the app shows. Override for local testing, e.g.
/// `flutter run --dart-define=SANNHA_BASE_URL=http://10.0.2.2:8084` (Android emulator -> host machine).
const String kBaseUrl = String.fromEnvironment('SANNHA_BASE_URL', defaultValue: 'https://sannha.site');

/// Brand colours shared with the website (theme-fitness.css / theme-sneat.css).
class SnColors {
  static const navy = Color(0xFF0C1844);
  static const navyDeep = Color(0xFF08112F);
  static const green = Color(0xFF0A8A5F);
  static const greenDark = Color(0xFF066B49);
  static const lime = Color(0xFFC8F169);
  static const cream = Color(0xFFFFF5E1);
}

/// One bottom-bar destination: a page of the website.
class AppTab {
  const AppTab(this.label, this.path, this.icon, this.selectedIcon);
  final String label;
  final String path;
  final IconData icon;
  final IconData selectedIcon;
}

const customerTabs = <AppTab>[
  AppTab('Trang chủ', '/', Icons.home_outlined, Icons.home),
  AppTab('Kèo', '/matches', Icons.groups_outlined, Icons.groups),
  AppTab('Đơn đặt', '/bookings', Icons.receipt_long_outlined, Icons.receipt_long),
  AppTab('Tin nhắn', '/messages', Icons.chat_bubble_outline, Icons.chat_bubble),
  AppTab('Tài khoản', '/account', Icons.person_outline, Icons.person),
];

const ownerTabs = <AppTab>[
  AppTab('Tổng quan', '/owner', Icons.dashboard_outlined, Icons.dashboard),
  AppTab('Địa điểm', '/owner/venues', Icons.stadium_outlined, Icons.stadium),
  AppTab('Tin nhắn', '/owner/messages', Icons.chat_bubble_outline, Icons.chat_bubble),
  AppTab('Tài khoản', '/account', Icons.person_outline, Icons.person),
];

/// Where a link should open.
enum LinkTarget { inApp, external, blocked }

/// Pages of Sân Nhà stay inside the app; other websites, maps, phone, e-mail, Zalo and banking-app
/// links open in the right app on the phone.
LinkTarget classifyLink(Uri uri, {Uri? base}) {
  final home = base ?? Uri.parse(kBaseUrl);
  final scheme = uri.scheme.toLowerCase();
  if (scheme == 'about' || scheme == 'data' || scheme == 'blob') return LinkTarget.inApp;
  if (scheme == 'javascript' || scheme == 'file' || scheme == 'content') return LinkTarget.blocked;
  if (scheme == 'http' || scheme == 'https') {
    final host = uri.host.toLowerCase();
    final sameSite = host == home.host || host == 'www.${home.host}';
    final samePort = !uri.hasPort || !home.hasPort || uri.port == home.port;
    return sameSite && samePort ? LinkTarget.inApp : LinkTarget.external;
  }
  return LinkTarget.external;
}

/// Index of the tab whose page is [path], or -1 when the page is not a tab root.
int tabIndexFor(String path, List<AppTab> tabs) {
  var best = -1, bestLength = 0;
  for (var i = 0; i < tabs.length; i++) {
    final root = tabs[i].path;
    final match = root == '/' ? path == '/' || path.isEmpty : path == root || path.startsWith('$root/');
    if (match && root.length >= bestLength) {
      best = i;
      bestLength = root.length;
    }
  }
  return best;
}
