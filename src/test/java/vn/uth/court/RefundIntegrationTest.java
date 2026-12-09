package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Thanh toán 100%, hủy trước giờ chơi từ 3 tiếng hoàn 90%, chủ sân hoàn trong 48 giờ. */
@SpringBootTest(properties = {"app.demo.seed=false", "app.hold-job.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:refunds;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
class RefundIntegrationTest {
  static class TestClock extends Clock {
    volatile Instant instant = Instant.parse("2026-11-14T00:00:00Z");
    public ZoneId getZone() { return AppConstants.ZONE; }
    public Clock withZone(ZoneId zone) { return Clock.fixed(instant, zone); }
    public Instant instant() { return instant; }
  }

  @TestConfiguration
  static class TimeConfig {
    @Bean @Primary TestClock testClock() { return new TestClock(); }
  }

  @Autowired TestClock clock;
  @Autowired AccountRepository accounts;
  @Autowired CourtRepository courts;
  @Autowired VenueRepository venues;
  @Autowired BookingRepository bookings;
  @Autowired NotificationRepository notifications;
  @Autowired BookingService service;
  @Autowired MockMvc mvc;

  Account owner, guest, admin;
  Court court;
  LocalDate day;

  @BeforeEach
  void setup() {
    notifications.deleteAll();
    bookings.deleteAll();
    courts.deleteAll();
    venues.deleteAll();
    accounts.deleteAll();
    clock.instant = Instant.parse("2026-11-14T00:00:00Z");
    owner = account("owner", "OWNER");
    owner.setBankCode("VCB");
    owner.setBankAccountNo("0123456789");
    owner.setBankAccountName("TEST OWNER");
    owner = accounts.saveAndFlush(owner);
    guest = account("guest", "CUSTOMER");
    admin = account("admin", "ADMIN");
    CourtForm f = new CourtForm();
    f.setName("Sân hoàn tiền");
    f.setVenueName("Địa điểm hoàn tiền");
    f.setCourtCount(1);
    f.setSport("Cầu lông");
    f.setArea("Thủ Đức");
    f.setAddress("1 địa chỉ kiểm thử");
    f.setPrice(new BigDecimal("101000"));
    court = service.saveCourt(null, f, owner, List.of());
    day = service.today().plusDays(1);
  }

  Account account(String name, String role) {
    Account a = new Account();
    a.setName(name);
    a.setEmail(name + "@refund.vn");
    a.setPhone("091" + name);
    a.setPassword("unused");
    a.setRole(role);
    TestOwnerTerms.accept(a);
    return accounts.saveAndFlush(a);
  }

  /** Đặt các giờ liên tiếp, khách báo chuyển khoản; chủ sân xác nhận nếu confirm. */
  List<Booking> paid(List<Integer> hours, boolean confirm) {
    List<Booking> rows = service.bookHours(court.getId(), day, hours, guest, UUID.randomUUID().toString());
    long id = rows.get(0).getId();
    service.commit(id, guest);
    service.reportDeposit(id, guest);
    if (confirm) service.confirmDeposit(id, owner);
    return rows;
  }

  Booking read(Booking b) { return bookings.findById(b.getId()).orElseThrow(); }

  void at(int hour, int minute) {
    clock.instant = day.atTime(hour, minute).atZone(AppConstants.ZONE).toInstant();
  }

  BookingService.RefundAccount bank() {
    return BookingService.RefundAccount.of("VCB", "9988776655", "Tran Thi B");
  }

  @Test
  void refundAccountIsValidated() {
    assertThat(BookingService.RefundAccount.of(" ", "", null)).isNull();
    assertThatThrownBy(() -> BookingService.RefundAccount.of("XYZ", "123456", "A")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> BookingService.RefundAccount.of("VCB", "12ab56", "A")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> BookingService.RefundAccount.of("VCB", "12345", "A")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> BookingService.RefundAccount.of("VCB", "123456", " ")).isInstanceOf(IllegalArgumentException.class);
    assertThat(BookingService.refundFor(new BigDecimal("101000"))).isEqualByComparingTo("90900");
    assertThat(BookingService.refundFor(new BigDecimal("185000"))).isEqualByComparingTo("166500");
  }

  @Test
  void cancellingExactlyThreeHoursAheadRefundsNinetyPercentOfTheGroup() {
    List<Booking> rows = paid(List.of(10, 11), true);
    at(7, 0);
    assertThat(service.refundableNow(read(rows.get(0)))).isTrue();
    Booking cancelled = service.cancel(rows.get(1).getId(), guest, bank());
    assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
    for (Booking b : rows) {
      Booking saved = read(b);
      assertThat(saved.getStatus()).isEqualTo("CANCELLED");
      assertThat(saved.getRefundAmount()).isEqualByComparingTo("90900");
      assertThat(saved.getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
      assertThat(saved.getRefundDueAt()).isEqualTo(service.now().plusHours(48));
    }
    assertThat(service.recentNotifications(owner).get(0).getMessage())
        .contains("yêu cầu hoàn 181.800đ", "trước 07:00 " + day.plusDays(2).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
    BookingService.RevenueReport r = service.revenueReport(owner.getId(), day, day, null);
    assertThat(r.forfeited()).isEqualByComparingTo("20200");
    assertThat(r.forfeitedCount()).isEqualTo(2);
  }

  @Test
  void cancellingLessThanThreeHoursAheadRefundsNothing() {
    List<Booking> rows = paid(List.of(10, 11), true);
    at(7, 1);
    assertThat(service.refundableNow(read(rows.get(0)))).isFalse();
    // giờ 11h còn hơn 3 tiếng nhưng đơn nhiều giờ tính theo giờ bắt đầu sớm nhất
    assertThat(service.refundableNow(read(rows.get(1)))).isFalse();
    service.cancel(rows.get(1).getId(), guest);
    for (Booking b : rows) {
      Booking saved = read(b);
      assertThat(saved.getStatus()).isEqualTo("CANCELLED");
      assertThat(saved.getDepositForfeited()).isTrue();
      assertThat(saved.getRefundAmount()).isNull();
      assertThat(saved.getRefundStatus()).isNull();
    }
    assertThat(service.openRefundsForOwner(owner.getId())).isEmpty();
    assertThat(service.revenueReport(owner.getId(), day, day, null).forfeited()).isEqualByComparingTo("202000");
  }

  @Test
  void startedSlotCannotBeCancelled() {
    List<Booking> rows = paid(List.of(10), true);
    at(10, 0);
    assertThatThrownBy(() -> service.cancel(rows.get(0).getId(), guest)).isInstanceOf(IllegalArgumentException.class);
    assertThat(read(rows.get(0)).getStatus()).isEqualTo("CONFIRMED");
  }

  @Test
  void ownerCancellationRefundsEverythingOnceCustomerGivesAnAccount() throws Exception {
    List<Booking> rows = paid(List.of(10, 11), true);
    long id = rows.get(0).getId();
    service.cancel(id, owner);
    for (Booking b : rows) {
      Booking saved = read(b);
      assertThat(saved.getRefundAmount()).isEqualByComparingTo("101000");
      assertThat(saved.getRefundStatus()).isEqualTo(Booking.REFUND_WAITING_ACCOUNT);
      assertThat(saved.getRefundDueAt()).isNull();
    }
    assertThatThrownBy(() -> service.markRefunded(id, owner)).isInstanceOf(IllegalArgumentException.class);
    assertThat(service.revenueReport(owner.getId(), day, day, null).forfeited()).isZero();
    Account stranger = account("stranger", "CUSTOMER");
    assertThatThrownBy(() -> service.provideRefundAccount(id, stranger, bank())).isInstanceOf(AccessDeniedException.class);

    clock.instant = clock.instant.plusSeconds(3600);
    mvc.perform(post("/bookings/" + id + "/refund-account")
            .param("refundBank", "VCB").param("refundAccountNo", "9988776655").param("refundAccountName", "Tran Thi B")
            .with(user(guest.getEmail()).roles("CUSTOMER")).with(csrf()))
        .andExpect(status().is3xxRedirection());
    for (Booking b : rows) {
      Booking saved = read(b);
      assertThat(saved.getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
      assertThat(saved.getRefundAccountName()).isEqualTo("TRAN THI B");
      assertThat(saved.getRefundDueAt()).isEqualTo(service.now().plusHours(48));
    }
    assertThat(service.recentNotifications(owner).get(0).getMessage()).contains("đã nhập tài khoản nhận hoàn tiền");

    mvc.perform(get("/bookings/" + id).with(user(owner.getEmail()).roles("OWNER")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("9988776655")));
    Account otherOwner = account("owner2", "OWNER");
    assertThatThrownBy(() -> service.markRefunded(id, otherOwner)).isInstanceOf(AccessDeniedException.class);
    mvc.perform(post("/owner/bookings/" + id + "/refund/done").with(user(owner.getEmail()).roles("OWNER")).with(csrf()))
        .andExpect(status().is3xxRedirection());
    assertThat(rows).allMatch(b -> Booking.REFUND_DONE.equals(read(b).getRefundStatus()));
    assertThat(service.recentNotifications(guest).get(0).getMessage()).contains("đã hoàn 202.000đ", "9988776655");
    service.markRefunded(id, owner);
    assertThat(service.openRefundsForOwner(owner.getId())).isEmpty();
  }

  @Test
  void cancelFormCarriesTheRefundAccount() throws Exception {
    List<Booking> rows = paid(List.of(10), true);
    long id = rows.get(0).getId();
    mvc.perform(post("/bookings/" + id + "/cancel").with(user(guest.getEmail()).roles("CUSTOMER")).with(csrf()))
        .andExpect(status().is3xxRedirection());
    assertThat(read(rows.get(0)).getStatus()).isEqualTo("CONFIRMED");
    mvc.perform(post("/bookings/" + id + "/cancel")
            .param("refundBank", "VCB").param("refundAccountNo", "9988776655").param("refundAccountName", "Tran Thi B")
            .with(user(guest.getEmail()).roles("CUSTOMER")).with(csrf()))
        .andExpect(status().is3xxRedirection());
    Booking saved = read(rows.get(0));
    assertThat(saved.getStatus()).isEqualTo("CANCELLED");
    assertThat(saved.getRefundAmount()).isEqualByComparingTo("90900");
    assertThat(saved.getRefundBankCode()).isEqualTo("VCB");
  }

  @Test
  void ownerWhoNeverReceivedTheMoneyOwesNothing() {
    List<Booking> unconfirmed = paid(List.of(10), false);
    service.cancel(unconfirmed.get(0).getId(), guest, bank());
    assertThat(read(unconfirmed.get(0)).getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
    service.markRefundNotReceived(unconfirmed.get(0).getId(), owner);
    assertThat(read(unconfirmed.get(0)).getRefundStatus()).isEqualTo(Booking.REFUND_NOT_RECEIVED);
    assertThat(service.recentNotifications(guest).get(0).getMessage()).contains("chưa nhận được tiền");

    List<Booking> confirmed = paid(List.of(12), true);
    service.cancel(confirmed.get(0).getId(), guest, bank());
    assertThatThrownBy(() -> service.markRefundNotReceived(confirmed.get(0).getId(), owner))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(read(confirmed.get(0)).getRefundStatus()).isEqualTo(Booking.REFUND_REQUESTED);
    BookingService.RevenueReport r = service.revenueReport(owner.getId(), day, day, null);
    assertThat(r.forfeited()).isEqualByComparingTo("10100");
    assertThat(r.forfeitedCount()).isEqualTo(1);
  }

  @Test
  void adminSeesRefundsPastTheFortyEightHourDeadline() throws Exception {
    List<Booking> rows = paid(List.of(10), true);
    long id = rows.get(0).getId();
    service.cancel(id, guest, bank());
    assertThat(service.refundsForAdmin(false, 0).getContent()).extracting(Booking::getId).containsExactly(id);
    assertThat(service.refundsForAdmin(true, 0).getContent()).isEmpty();
    clock.instant = clock.instant.plus(Duration.ofHours(48));
    assertThat(service.refundsForAdmin(true, 0).getContent()).isEmpty();
    clock.instant = clock.instant.plusSeconds(60);
    assertThat(service.refundsForAdmin(true, 0).getContent()).extracting(Booking::getId).containsExactly(id);
    mvc.perform(get("/admin/refunds").param("overdue", "true").with(user(admin.getEmail()).roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("#" + id + " · " + court.getName())));
    mvc.perform(get("/admin/refunds").with(user(owner.getEmail()).roles("OWNER")))
        .andExpect(status().isForbidden());
    service.markRefunded(id, owner);
    assertThat(service.refundsForAdmin(true, 0).getContent()).isEmpty();
  }
}
