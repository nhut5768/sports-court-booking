package vn.uth.court;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AppConstants {
  public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  public static final List<String> SPORTS = List.of(
      "Cầu lông", "Bóng đá", "Tennis", "Bóng rổ",
      "Bóng chuyền", "Pickleball", "Bóng bàn");
  public static final List<String> AREAS = List.of(
      "Quận 1", "Quận 2", "Quận 3", "Quận 4",
      "Quận 5", "Quận 6", "Quận 7", "Quận 8",
      "Quận 9", "Quận 10", "Quận 11", "Quận 12",
      "Bình Thạnh", "Bình Tân", "Gò Vấp", "Phú Nhuận",
      "Tân Bình", "Tân Phú", "Thủ Đức",
      "Bình Chánh", "Cần Giờ", "Củ Chi", "Hóc Môn",
      "Nhà Bè", "Khác");
  public static final int MAX_BOOKING_DAYS = 30;
  // Chủ sân được ghi lại đơn khách ngoài đã chơi trong khoảng này để đủ doanh thu tháng trước
  public static final int WALK_IN_PAST_DAYS = 31;
  public static final int CUSTOMER_CANCEL_HOURS = 2;
  // Khách thanh toán 100% tiền sân khi đặt (tên hằng giữ từ thời đặt cọc)
  public static final int DEPOSIT_PERCENT = 100;
  // Khách hủy đơn đã thanh toán trước giờ chơi từ chừng này tiếng trở lên được hoàn REFUND_PERCENT; muộn hơn thì không hoàn
  public static final int REFUND_CUTOFF_HOURS = 3;
  public static final int REFUND_PERCENT = 90;
  // Chủ sân phải hoàn tiền trong chừng này giờ kể từ khi có tài khoản nhận hoàn
  public static final int REFUND_DEADLINE_HOURS = 48;
  // Đơn chờ cọc chỉ giữ khung giờ trong khoảng này
  public static final int DEPOSIT_HOLD_MINUTES = 10;
  public static final List<String> ACTIVE_STATUSES =
      List.of("PENDING_DEPOSIT", "DEPOSIT_SENT", "CONFIRMED");
  // Mã ngân hàng theo VietQR, dùng cho ảnh QR chuyển khoản
  public static final Map<String, String> BANKS = new LinkedHashMap<>();
  public static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
  public static final int MAX_IMAGES = 8;

  static {
    BANKS.put("VCB", "Vietcombank");
    BANKS.put("BIDV", "BIDV");
    BANKS.put("ICB", "VietinBank");
    BANKS.put("VBA", "Agribank");
    BANKS.put("MB", "MB Bank");
    BANKS.put("TCB", "Techcombank");
    BANKS.put("ACB", "ACB");
    BANKS.put("VPB", "VPBank");
    BANKS.put("TPB", "TPBank");
    BANKS.put("STB", "Sacombank");
    BANKS.put("VIB", "VIB");
    BANKS.put("OCB", "OCB");
  }

  private AppConstants() {}
}
