package vn.uth.court;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Mỗi phút hủy các đơn chờ cọc đã quá hạn giữ chỗ để trả lại khung giờ. */
@Configuration
@EnableScheduling
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.hold-job.enabled",havingValue="true",matchIfMissing=true)
public class DepositHoldJob {
  private static final Logger log = LoggerFactory.getLogger(DepositHoldJob.class);

  private final BookingService bookings;
  private final PlayMatchService matches;

  public DepositHoldJob(BookingService bookings, PlayMatchService matches) {
    this.bookings = bookings;
    this.matches = matches;
  }

  @Scheduled(fixedDelay = 5_000, initialDelay = 5_000)
  void expireHolds() {
    int count = bookings.expireHolds();
    if (count > 0) {
      log.info("Đã tự hủy {} đơn quá hạn chuyển cọc", count);
    }
  }

  /** Mỗi 30 giây trả lại chỗ kèo quá hạn chuyển tiền và hủy giữ sân của nhóm ghép đội quá hạn (trước đây chỉ chạy khi có người mở trang kèo). */
  @Scheduled(fixedDelay = 30_000, initialDelay = 15_000)
  void expireMatchSeats() {
    int count = matches.expireOverdue();
    if (count > 0) {
      log.info("Đã xử lý {} chỗ kèo quá hạn chuyển tiền", count);
    }
  }
}
