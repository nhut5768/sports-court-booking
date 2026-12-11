import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';

import 'app_config.dart';
import 'shell_screen.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setSystemUIOverlayStyle(const SystemUiOverlayStyle(
    // White like the website header, so the page continues the status bar.
    statusBarColor: Colors.white,
    statusBarIconBrightness: Brightness.dark,
    systemNavigationBarColor: Colors.white,
    systemNavigationBarIconBrightness: Brightness.dark,
  ));
  runApp(const SanNhaApp());
}

class SanNhaApp extends StatelessWidget {
  const SanNhaApp({super.key});

  @override
  Widget build(BuildContext context) {
    final scheme = ColorScheme.fromSeed(seedColor: SnColors.green, primary: SnColors.green, secondary: SnColors.lime);
    return MaterialApp(
      title: 'Sân Nhà',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: scheme,
        useMaterial3: true,
        scaffoldBackgroundColor: Colors.white,
        navigationBarTheme: NavigationBarThemeData(
          backgroundColor: Colors.white,
          indicatorColor: SnColors.green.withValues(alpha: .14),
          labelTextStyle: WidgetStateProperty.resolveWith((states) => TextStyle(
                fontSize: 11.5,
                fontWeight: states.contains(WidgetState.selected) ? FontWeight.w700 : FontWeight.w500,
                color: states.contains(WidgetState.selected) ? SnColors.green : SnColors.muted,
              )),
          iconTheme: WidgetStateProperty.resolveWith((states) => IconThemeData(
                color: states.contains(WidgetState.selected) ? SnColors.green : SnColors.muted,
              )),
        ),
      ),
      home: const ShellScreen(),
    );
  }
}
