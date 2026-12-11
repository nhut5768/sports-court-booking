import 'package:material_ui/material_ui.dart';

import 'app_config.dart';

/// Shown instead of the page when it cannot be loaded (no network, server unreachable).
class OfflineView extends StatelessWidget {
  const OfflineView({super.key, required this.onRetry});

  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: SnColors.paper,
      child: Center(
        // Scrolls on short screens (landscape phones) so the retry button stays reachable.
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(32),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Container(
                width: 84,
                height: 84,
                decoration: const BoxDecoration(color: SnColors.deep, shape: BoxShape.circle),
                child: const Icon(Icons.wifi_off_rounded, color: SnColors.lime, size: 40),
              ),
              const SizedBox(height: 20),
              const Text(
                'Chưa kết nối được',
                style: TextStyle(fontSize: 22, fontWeight: FontWeight.w800, color: SnColors.ink),
              ),
              const SizedBox(height: 8),
              const Text(
                'Kiểm tra Wi-Fi hoặc dữ liệu di động rồi thử lại. Lịch sân sẽ được tải lại khi có mạng.',
                textAlign: TextAlign.center,
                style: TextStyle(color: SnColors.muted, height: 1.4),
              ),
              const SizedBox(height: 24),
              FilledButton.icon(
                onPressed: onRetry,
                icon: const Icon(Icons.refresh),
                label: const Text('Thử lại'),
                style: FilledButton.styleFrom(
                  backgroundColor: SnColors.green,
                  padding: const EdgeInsets.symmetric(horizontal: 28, vertical: 14),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
