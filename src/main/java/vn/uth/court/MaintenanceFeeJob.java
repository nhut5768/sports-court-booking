package vn.uth.court;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Lập phí duy trì tháng cho chủ sân: mỗi ngày lúc 00:15 và khi khởi động, không lập trùng. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.fee-job.enabled", havingValue = "true", matchIfMissing = true)
public class MaintenanceFeeJob {
  private static final Logger log = LoggerFactory.getLogger(MaintenanceFeeJob.class);
  private final FeeService fees;

  public MaintenanceFeeJob(FeeService fees) {
    this.fees = fees;
  }

  @EventListener(ApplicationReadyEvent.class)
  @Scheduled(cron = "0 15 0 * * *", zone = "Asia/Ho_Chi_Minh")
  public void bill() {
    try {
      int created = fees.billCurrentMonth((Long) null);
      if (created > 0) log.info("Created {} monthly owner fee charge(s)", created);
    } catch (RuntimeException ex) {
      log.warn("Monthly owner fee billing failed: {}", ex.getMessage());
    }
  }
}
