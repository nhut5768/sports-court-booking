package vn.uth.court;

import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Trang cộng đồng: bảng tin, đăng bài, chi tiết bài, thích, bình luận, báo cáo, ảnh/video và trang kiểm duyệt. */
@Controller
public class CommunityController {
  private final CommunityService service;
  private final AccountService accounts;
  private final ImageStorageService storage;

  public CommunityController(CommunityService service, AccountService accounts, ImageStorageService storage) {
    this.service = service;
    this.accounts = accounts;
    this.storage = storage;
  }

  private Account viewer(Principal p) { return p == null ? null : accounts.current(p.getName()); }

  private static String sport(String value) { return AppConstants.SPORTS.contains(value) ? value : ""; }

  @GetMapping("/community")
  String feed(@RequestParam(defaultValue = "new") String tab, @RequestParam(defaultValue = "") String sport,
      @RequestParam(defaultValue = "0") int page, Principal p, Model m) {
    var v = viewer(p);
    String t = CommunityService.TABS.containsKey(tab) ? tab : "new";
    String s = sport(sport);
    int current = Math.max(0, page);
    m.addAttribute("feed", service.feed(t, s, v, current));
    m.addAttribute("weekTop", "new".equals(t) && current == 0 ? service.weekTop(s, v) : List.of());
    m.addAttribute("activity", service.activity(v));
    m.addAttribute("canPost", service.canPost(v));
    m.addAttribute("tabs", CommunityService.TABS);
    m.addAttribute("tab", t);
    m.addAttribute("sport", s);
    m.addAttribute("page", current);
    m.addAttribute("pageDescription", "Cộng đồng Sân Nhà: người chơi chia sẻ kinh nghiệm, ảnh và video sau mỗi trận, review sân và tìm đồng đội.");
    return "community";
  }

  @GetMapping("/community/new")
  String form(@RequestParam(required = false) Long booking, Principal p, Model m, RedirectAttributes ra) {
    var v = viewer(p);
    if (!service.canPost(v)) {
      ra.addFlashAttribute("error", v != null && v.isOwner()
          ? "Chủ sân cần được duyệt hồ sơ trước khi đăng bài."
          : "Tài khoản cần xác thực email trước khi đăng bài.");
      return "redirect:/community";
    }
    var played = service.playedOptions(v);
    m.addAttribute("played", played);
    m.addAttribute("courts", service.ownCourts(v));
    if (!m.containsAttribute("selectedBooking"))
      m.addAttribute("selectedBooking", booking != null && played.stream().anyMatch(o -> o.bookingId().equals(booking)) ? booking : null);
    m.addAttribute("maxTitle", CommunityService.MAX_TITLE);
    m.addAttribute("maxBody", CommunityService.MAX_BODY);
    m.addAttribute("maxVideoMb", ImageStorageService.MAX_VIDEO_BYTES / 1024 / 1024);
    return "community-new";
  }

  @PostMapping("/community")
  String create(@RequestParam(defaultValue = "") String title, @RequestParam(defaultValue = "") String body,
      @RequestParam(defaultValue = "") String sport, @RequestParam(required = false) Long booking,
      @RequestParam(required = false) Long court, @RequestParam(name = "media", required = false) List<MultipartFile> media,
      Principal p, RedirectAttributes ra) {
    try {
      Long id = service.create(viewer(p), new CommunityService.Draft(title, body, sport, booking, court), media);
      ra.addFlashAttribute("success", "Đã đăng bài. Chia sẻ cho bạn bè để có thêm lượt thích nhé!");
      return "redirect:/community/" + id;
    } catch (IllegalArgumentException e) {
      ra.addFlashAttribute("error", e.getMessage());
      ra.addFlashAttribute("draftTitle", title);
      ra.addFlashAttribute("draftBody", body);
      ra.addFlashAttribute("draftSport", sport);
      ra.addFlashAttribute("selectedBooking", booking);
      ra.addFlashAttribute("selectedCourt", court);
      return "redirect:/community/new";
    }
  }

  @GetMapping("/community/{id:\\d+}")
  String detail(@PathVariable Long id, Principal p, Model m) {
    var v = viewer(p);
    var post = service.get(id, v);
    m.addAttribute("post", post);
    m.addAttribute("comments", service.comments(id));
    m.addAttribute("canDelete", service.canDelete(post, v));
    m.addAttribute("canInteract", v != null && !v.isAdmin());
    m.addAttribute("pageDescription", post.excerpt());
    var cover = post.cover();
    if (cover != null && !cover.video()) m.addAttribute("pageImage", m.getAttribute("publicUrl") + cover.url());
    return "community-post";
  }

  private static boolean wantsJson(String accept) { return accept != null && accept.contains(MediaType.APPLICATION_JSON_VALUE); }

  @PostMapping("/community/{id:\\d+}/like")
  ResponseEntity<?> like(@PathVariable Long id, @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String accept, Principal p) {
    var result = service.toggleLike(id, viewer(p));
    if (wantsJson(accept)) return ResponseEntity.ok(result);
    return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create("/community/" + id)).build();
  }

  @PostMapping("/community/{id:\\d+}/comments")
  String comment(@PathVariable Long id, @RequestParam(defaultValue = "") String body, @RequestParam(required = false) Long parent,
      Principal p, RedirectAttributes ra) {
    try {
      Long comment = service.comment(id, parent, body, viewer(p));
      return "redirect:/community/" + id + "#comment-" + comment;
    } catch (IllegalArgumentException e) {
      ra.addFlashAttribute("error", e.getMessage());
      return "redirect:/community/" + id + "#comments";
    }
  }

  @PostMapping("/community/comments/{commentId:\\d+}/delete")
  String deleteComment(@PathVariable Long commentId, Principal p, RedirectAttributes ra) {
    Long postId = service.deleteComment(commentId, viewer(p));
    ra.addFlashAttribute("success", "Đã xóa bình luận.");
    return "redirect:/community/" + postId + "#comments";
  }

  @PostMapping("/community/{id:\\d+}/delete")
  String deletePost(@PathVariable Long id, Principal p, RedirectAttributes ra) {
    service.deletePost(id, viewer(p));
    ra.addFlashAttribute("success", "Đã xóa bài viết.");
    return "redirect:/community";
  }

  @PostMapping("/community/{id:\\d+}/report")
  String reportPost(@PathVariable Long id, Principal p, RedirectAttributes ra) {
    boolean first = service.reportPost(id, viewer(p));
    ra.addFlashAttribute("success", first ? "Cảm ơn bạn đã báo cáo. Sân Nhà sẽ xem lại bài viết này." : "Bạn đã báo cáo bài này rồi.");
    return "redirect:/community/" + id;
  }

  @PostMapping("/community/comments/{commentId:\\d+}/report")
  String reportComment(@PathVariable Long commentId, Principal p, RedirectAttributes ra) {
    Long postId = service.reportComment(commentId, viewer(p));
    ra.addFlashAttribute("success", "Cảm ơn bạn đã báo cáo bình luận.");
    return "redirect:/community/" + postId + "#comments";
  }

  /** Ảnh và video của bài đang hiện; bài đã ẩn chỉ người đăng và quản trị viên xem được. Video hỗ trợ tua (Range). */
  @GetMapping("/media/posts/{postId:\\d+}/{filename}")
  ResponseEntity<Resource> media(@PathVariable Long postId, @PathVariable String filename, Principal p) throws IOException {
    var post = service.get(postId, viewer(p));
    var media = post.media().stream().filter(x -> x.storedName().equals(filename)).findFirst()
        .orElseThrow(() -> new NotFoundException("Không tìm thấy ảnh."));
    var path = storage.resolvePostMedia(postId, filename);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(media.contentType()))
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CACHE_CONTROL, post.visible() ? "public, max-age=86400" : "private, no-store")
        .body(new FileSystemResource(path));
  }

  @GetMapping("/admin/community")
  String moderation(Model m) {
    m.addAttribute("items", service.moderation());
    return "admin-community";
  }

  @PostMapping("/admin/community/{kind}/{id:\\d+}")
  String moderate(@PathVariable String kind, @PathVariable Long id, @RequestParam String action, Principal p, RedirectAttributes ra) {
    boolean show = "show".equals(action);
    service.moderate(kind.toUpperCase(java.util.Locale.ROOT), id, show, viewer(p));
    ra.addFlashAttribute("success", show ? "Đã cho hiện lại và xóa các báo cáo." : "Đã ẩn nội dung.");
    return "redirect:/admin/community";
  }
}
