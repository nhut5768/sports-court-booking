import 'package:material_ui/material_ui.dart';

import 'app_config.dart';

/// Branded screen shown while the first page loads: navy background, slanted green logo tile,
/// "Sân Nhà" wordmark and a lime loading stripe, matching the website header.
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
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [SnColors.navy, SnColors.navyDeep],
        ),
      ),
      child: SizedBox.expand(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            TweenAnimationBuilder<double>(
              tween: Tween(begin: .6, end: 1),
              duration: const Duration(milliseconds: 700),
              curve: Curves.easeOutBack,
              builder: (context, scale, child) => Transform.scale(scale: scale, child: child),
              child: ClipPath(
                clipper: _SlantClipper(),
                child: Container(
                  width: 104,
                  height: 88,
                  color: SnColors.green,
                  alignment: Alignment.center,
                  child: const Icon(Icons.grid_on_rounded, color: Colors.white, size: 46),
                ),
              ),
            ),
            const SizedBox(height: 22),
            RichText(
              text: const TextSpan(
                style: TextStyle(fontSize: 40, fontWeight: FontWeight.w800, color: Colors.white, letterSpacing: .5),
                children: [TextSpan(text: 'Sân Nhà'), TextSpan(text: '.', style: TextStyle(color: SnColors.lime))],
              ),
            ),
            const SizedBox(height: 6),
            const Text(
              'HẸN NHAU TRÊN SÂN',
              style: TextStyle(color: Color(0xFFAAB3D4), fontSize: 12, letterSpacing: 4, fontWeight: FontWeight.w600),
            ),
            const SizedBox(height: 40),
            SizedBox(
              width: 140,
              height: 5,
              child: AnimatedBuilder(
                animation: _motion,
                builder: (context, _) => CustomPaint(painter: _StripePainter(_motion.value)),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Parallelogram, like the slanted buttons of the website.
class _SlantClipper extends CustomClipper<Path> {
  @override
  Path getClip(Size size) => Path()
    ..moveTo(14, 0)
    ..lineTo(size.width, 0)
    ..lineTo(size.width - 14, size.height)
    ..lineTo(0, size.height)
    ..close();

  @override
  bool shouldReclip(covariant CustomClipper<Path> oldClipper) => false;
}

class _StripePainter extends CustomPainter {
  _StripePainter(this.t);
  final double t;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.drawRect(Offset.zero & size, Paint()..color = const Color(0x33FFFFFF));
    final width = size.width * .4;
    final left = (size.width + width) * t - width;
    canvas.drawRect(Rect.fromLTWH(left.clamp(0, size.width), 0, (left + width).clamp(0, size.width) - left.clamp(0, size.width), size.height),
        Paint()..color = SnColors.lime);
  }

  @override
  bool shouldRepaint(covariant _StripePainter oldDelegate) => oldDelegate.t != t;
}
