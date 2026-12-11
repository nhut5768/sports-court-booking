import 'package:material_ui/material_ui.dart';

import 'app_config.dart';

/// Branded screen shown while the first page loads: deep green background, the Sân Nhà logo
/// (assets/icon.png, same mark as the website's images/logo.svg), wordmark and a lime loading bar.
class SplashOverlay extends StatefulWidget {
  const SplashOverlay({super.key});

  @override
  State<SplashOverlay> createState() => _SplashOverlayState();
}

class _SplashOverlayState extends State<SplashOverlay> with SingleTickerProviderStateMixin {
  late final AnimationController _motion = AnimationController(vsync: this, duration: const Duration(milliseconds: 1400))
    ..repeat();

  @override
  void dispose() {
    _motion.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return DecoratedBox(
      decoration: const BoxDecoration(
        gradient: RadialGradient(
          center: Alignment(.8, -.9),
          radius: 1.3,
          colors: [Color(0xFF16402F), SnColors.deep, SnColors.deepest],
          stops: [0, .45, 1],
        ),
      ),
      child: SizedBox.expand(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            TweenAnimationBuilder<double>(
              tween: Tween(begin: .7, end: 1),
              duration: const Duration(milliseconds: 700),
              curve: Curves.easeOutBack,
              builder: (context, scale, child) => Transform.scale(scale: scale, child: child),
              child: DecoratedBox(
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(28),
                  boxShadow: const [BoxShadow(color: Color(0x6616B880), blurRadius: 36, offset: Offset(0, 14))],
                ),
                child: Image.asset('assets/icon.png', width: 112, height: 112, filterQuality: FilterQuality.medium),
              ),
            ),
            const SizedBox(height: 24),
            RichText(
              text: const TextSpan(
                style: TextStyle(fontSize: 38, fontWeight: FontWeight.w800, color: Colors.white, letterSpacing: -1),
                children: [TextSpan(text: 'Sân Nhà'), TextSpan(text: '.', style: TextStyle(color: SnColors.lime))],
              ),
            ),
            const SizedBox(height: 8),
            const Text(
              'HẸN NHAU TRÊN SÂN',
              style: TextStyle(color: Color(0xFF9BB3A8), fontSize: 11.5, letterSpacing: 4, fontWeight: FontWeight.w600),
            ),
            const SizedBox(height: 40),
            ClipRRect(
              borderRadius: BorderRadius.circular(99),
              child: SizedBox(
                width: 132,
                height: 5,
                child: AnimatedBuilder(
                  animation: _motion,
                  builder: (context, _) => CustomPaint(painter: _StripePainter(_motion.value)),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _StripePainter extends CustomPainter {
  _StripePainter(this.t);
  final double t;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.drawRect(Offset.zero & size, Paint()..color = const Color(0x26FFFFFF));
    final width = size.width * .4;
    final left = (size.width + width) * t - width;
    final start = left.clamp(0, size.width).toDouble(), end = (left + width).clamp(0, size.width).toDouble();
    canvas.drawRRect(RRect.fromLTRBR(start, 0, end, size.height, Radius.circular(size.height)), Paint()..color = SnColors.lime);
  }

  @override
  bool shouldRepaint(covariant _StripePainter oldDelegate) => oldDelegate.t != t;
}
