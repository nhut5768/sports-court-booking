import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sannha_app/offline_view.dart';
import 'package:sannha_app/splash_overlay.dart';

void main() {
  testWidgets('splash shows the Sân Nhà brand', (tester) async {
    await tester.pumpWidget(const MaterialApp(home: SplashOverlay()));
    expect(find.text('HẸN NHAU TRÊN SÂN'), findsOneWidget);
    expect(find.textContaining('Sân Nhà', findRichText: true), findsOneWidget);
  });

  testWidgets('offline screen retries when tapped', (tester) async {
    var retried = 0;
    await tester.pumpWidget(MaterialApp(home: OfflineView(onRetry: () => retried++)));
    expect(find.text('Chưa kết nối được'), findsOneWidget);
    await tester.ensureVisible(find.text('Thử lại'));
    await tester.tap(find.text('Thử lại'));
    expect(retried, 1);
  });
}
