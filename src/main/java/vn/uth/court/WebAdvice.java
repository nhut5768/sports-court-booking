package vn.uth.court;

import java.security.Principal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class WebAdvice {
  private final AccountService accounts;
  private final CourtMessagingService chat;
  private final BookingService bookings;
  private final BookingRepository bookingRepo;
  private final NotificationRepository notifications;
  private final WorkspaceTasks tasks;

  public WebAdvice(
      AccountService accounts, CourtMessagingService chat,
      BookingService bookings,
      BookingRepository bookingRepo,
      NotificationRepository notifications,
      WorkspaceTasks tasks) {
    this.accounts = accounts;
    this.chat = chat;
    this.bookings = bookings;
    this.bookingRepo = bookingRepo;
    this.notifications = notifications;
    this.tasks = tasks;
  }

  /** Đường dẫn khách dùng cột menu (xem fragments siteHeader). */
  static final java.util.List<String> CUSTOMER_PATHS = java.util.List.of("/bookings", "/matches", "/teammates", "/community", "/messages", "/account", "/notifications");

  @ModelAttribute
  public void common(Model m, Principal p,jakarta.servlet.http.HttpServletRequest request) {
    String path=request.getRequestURI().substring(request.getContextPath().length());
    // REST/SSE responses do not render template attributes, including after stream revocation.
    if(path.equals("/api/messages")||path.startsWith("/api/messages/"))return;
    boolean workspace=path.startsWith("/owner")||path.startsWith("/admin")||path.startsWith("/account");
    m.addAttribute("workspaceMode",workspace);
    // Trang của khách đã đăng nhập dùng cột menu bên trái như chủ sân; trang chủ tìm sân và trang sân giữ giao diện công khai.
    m.addAttribute("customerSpace",CUSTOMER_PATHS.stream().anyMatch(x->path.equals(x)||path.startsWith(x+"/")));
    m.addAttribute("today", bookings.today());
    m.addAttribute("sports", AppConstants.SPORTS);
    m.addAttribute("areas", AppConstants.AREAS);
    if (p != null) {
      Account viewer = accounts.current(p.getName());
      m.addAttribute("viewer", viewer);
      m.addAttribute("chatUnreadCount", viewer.isAdmin() ? 0L : chat.totalUnread(p.getName()));
      m.addAttribute("unreadNotifications", notifications.countByAccountIdAndReadAtIsNull(viewer.getId()));
      // Việc đang chờ xử lý: số trên menu quản lý và danh sách "Việc cần làm".
      if (workspace && viewer.isOwner()) m.addAttribute("ownerTasks", tasks.owner(viewer));
      if (workspace && viewer.isAdmin()) m.addAttribute("adminTasks", tasks.admin());
      if (viewer.isOwner()) {
        // Số đơn khách báo đã chuyển cọc, chờ chủ sân xác nhận
        m.addAttribute(
            "depositAlerts",
            bookingRepo.countByCourtOwnerIdAndStatus(viewer.getId(), "DEPOSIT_SENT"));
      }
    }
  }
}
