package vn.uth.court;

import java.security.Principal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Admin oversight of refunds owners owe customers after cancelled paid bookings, overdue ones first. */
@Controller
public class AdminRefundController {
  private final AccountService accounts;
  private final BookingService bookings;

  public AdminRefundController(AccountService accounts, BookingService bookings) {
    this.accounts = accounts;
    this.bookings = bookings;
  }

  @GetMapping("/admin/refunds")
  String list(Principal p, @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(defaultValue = "0") int page, Model m) {
    Account admin = accounts.current(p.getName());
    if (!admin.isAdmin() || admin.isLocked()) throw new AccessDeniedException("Không có quyền quản trị.");
    m.addAttribute("refunds", bookings.refundsForAdmin(overdue, page));
    m.addAttribute("overdue", overdue);
    m.addAttribute("deadlineHours", AppConstants.REFUND_DEADLINE_HOURS);
    return "admin-refunds";
  }
}
