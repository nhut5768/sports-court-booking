package vn.uth.court;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Public page to download the Android app. The APK itself is not served from here: the button points at
 * the latest GitHub release of the team repository, so a new build needs no web change.
 */
@Controller
public class AppDownloadController {
 static final String DEFAULT_APK_URL = "https://github.com/nhut5768/sports-court-booking/releases/latest/download/san-nha.apk";

 private final String apkUrl;

 AppDownloadController(@Value("${sannha.app.apk-url:" + DEFAULT_APK_URL + "}") String apkUrl) {
  this.apkUrl = apkUrl == null || apkUrl.isBlank() ? DEFAULT_APK_URL : apkUrl.trim();
 }

 @GetMapping("/app") String download(Model model) {
  model.addAttribute("apkUrl", apkUrl);
  return "app-download";
 }
}
