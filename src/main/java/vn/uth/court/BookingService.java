package vn.uth.court;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class BookingService {
  @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;
  /** Báo SlotRefillService khi một khung giờ được trả lại (hủy đơn, quá hạn giữ chỗ) để mời người khác lấp vào. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  private org.springframework.context.ApplicationEventPublisher events;
  public record Slot(int hour, String label, String state, BigDecimal price) {}
  /** Khung giờ vừa được trả lại; actorId là người hủy (không cần báo lại cho họ). */
  public record SlotFreed(Long courtId, LocalDate date, int hour, Long actorId) {}

  private void freed(Booking b, Long actorId) {
    if (events != null && b.getPlayDate() != null) events.publishEvent(new SlotFreed(b.getCourt().getId(), b.getPlayDate(), b.getStartHour(), actorId));
  }

  private final CourtRepository courts;
  private final BookingRepository bookings;
  private final BlockedSlotRepository blocks;
  private final PriceRuleRepository prices;
  private final CourtImageRepository images;
  private final ImageStorageService storage;
  private final NotificationRepository notifications;
  private final Clock clock;

  public BookingService(
      CourtRepository courts,
      BookingRepository bookings,
      BlockedSlotRepository blocks,
      PriceRuleRepository prices,
      CourtImageRepository images,
      ImageStorageService storage,
      NotificationRepository notifications,
      Clock clock) {
    this.courts = courts;
    this.bookings = bookings;
    this.blocks = blocks;
    this.prices = prices;
    this.images = images;
    this.storage = storage;
    this.notifications = notifications;
    this.clock = clock;
  }

  public LocalDate today() {
    return LocalDate.now(clock);
  }

  public LocalDateTime now() {
    return LocalDateTime.now(clock);
  }

  public static String key(Long courtId, LocalDate date, int hour) {
    return courtId + ":" + date + ":" + hour;
  }

  public Court requireCourt(Long id) {
    return courts.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy sân."));
  }

  @Transactional(readOnly = true)
  public Court loadDetails(Long id) {
    Court c = requireCourt(id);
    if(c.isDeleted()||c.getOwner().isDeleted())throw new NotFoundException("Sân con đã được xóa, không còn nhận đặt mới.");
    // Load the lazy collections while the transaction is open; the page reads them afterwards.
    org.hibernate.Hibernate.initialize(c.getPriceRules());
    org.hibernate.Hibernate.initialize(c.getImages());
    return c;
  }

  private Court lock(Long id) {
    Court court=courts.lockById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy sân."));
    // The root row is already locked by lockById. Refresh without extending
    // FOR UPDATE to eager owner/venue joins (which would change lock ordering).
    entityManager.refresh(court);
    entityManager.refresh(court.getOwner());
    return court;
  }

  public void requireOwner(Court court, Account user) {
    if (!user.canManageCourts() || !court.getOwner().getId().equals(user.getId())) {
      throw new AccessDeniedException("Bạn không quản lý sân này.");
    }
  }

  public Booking requireOwnedBooking(Long id, Account actor) {
    if (actor == null) {
      throw new AccessDeniedException("Bạn không được xem đơn này.");
    }
    Booking b =
        bookings.findById(id).orElseThrow(() -> new NotFoundException("Không tìm thấy đơn."));
    boolean owner = b.getCourt().getOwner().getId().equals(actor.getId());
    boolean customer = b.getCustomer().getId().equals(actor.getId());
    if (!owner && !customer) {
      throw new AccessDeniedException("Bạn không được xem đơn này.");
    }
    if (owner && !actor.isOwner()) {
      throw new AccessDeniedException("Bạn không được xem đơn này.");
    }
    return b;
  }

  public void checkDate(LocalDate date) {
    if (date == null
        || date.isBefore(today())
        || date.isAfter(today().plusDays(AppConstants.MAX_BOOKING_DAYS))) {
      throw new IllegalArgumentException("Chỉ xem và đặt lịch từ hôm nay đến 30 ngày tới.");
    }
  }

  public BigDecimal priceFor(Court court, int hour) {
    for (PriceRule rule : prices.findByCourtIdOrderByStartHourAsc(court.getId())) {
      if (hour >= rule.getStartHour() && hour < rule.getEndHour()) {
        return rule.getPrice();
      }
    }
    return court.getPrice();
  }

  private void futureSlot(Court c, LocalDate date, int hour) {
    checkDate(date);
    if (hour < c.getOpenHour() || hour >= c.getCloseHour()) {
      throw new IllegalArgumentException("Khung giờ nằm ngoài giờ mở cửa.");
    }
    if (!date.atTime(hour, 0).isAfter(now())) {
      throw new IllegalArgumentException("Khung giờ đã bắt đầu.");
    }
  }

  @Transactional(readOnly = true)
  public List<Slot> slots(Court c, LocalDate date) {
    checkDate(date);
    if(c.isDeleted()||c.getOwner().isDeleted())return List.of();
    Set<Integer> taken = new HashSet<>();
    Set<Integer> blocked = new HashSet<>();
    bookings.findByCourtIdAndPlayDate(c.getId(), date).stream()
        .filter(b -> b.isActive() && !holdExpired(b))
        .forEach(b -> taken.add(b.getStartHour()));
    blocks.findByCourtIdAndPlayDate(c.getId(), date).forEach(b -> blocked.add(b.getStartHour()));
    List<Slot> out = new ArrayList<>();
    for (int h = c.getOpenHour(); h < c.getCloseHour(); h++) {
      String state =
          !date.atTime(h, 0).isAfter(now())
              ? "PAST"
              : taken.contains(h)
                  ? "BOOKED"
                  : blocked.contains(h) ? "BLOCKED" : !c.getActive() ? "CLOSED" : "FREE";
      out.add(
          new Slot(h, String.format("%02d:00 – %02d:00", h, h + 1), state, priceFor(c, h)));
    }
    return out;
  }

  public void assertBookable(Court c, LocalDate date, int hour) {
    if(c.isDeleted()||c.getOwner().isDeleted())throw new IllegalArgumentException("Sân con đã được xóa, không thể đặt mới.");
    futureSlot(c, date, hour);
    if (!c.getActive()) {
      throw new IllegalArgumentException("Sân đang ngừng nhận đặt.");
    }
    String slotKey = key(c.getId(), date, hour);
    if (blocks.existsBySlotKey(slotKey) || bookings.existsByActiveSlotKey(slotKey)) {
      throw new IllegalArgumentException("Khung giờ vừa được đặt hoặc đã bị khóa. Vui lòng chọn giờ khác.");
    }
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Booking book(Long courtId, LocalDate date, int hour, Account customer) {
    return bookHours(courtId,date,List.of(hour),customer,java.util.UUID.randomUUID().toString()).get(0);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public List<Booking> bookHours(Long courtId, LocalDate date, List<Integer> hours, Account customer, String token) {
    List<Integer> ordered=validateHours(hours);
    if(token==null || !token.matches("[a-fA-F0-9-]{36}"))throw new IllegalArgumentException("Mã yêu cầu đặt sân không hợp lệ.");
    Account actual=entityManager.find(Account.class,customer.getId(),jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    if(actual!=null)entityManager.refresh(actual);
    if(actual==null || actual.isLocked() || actual.requiresEmailOtp())throw new AccessDeniedException("Tài khoản cần xác thực hoặc đang bị khóa.");
    customer=actual;
    if (!"CUSTOMER".equals(customer.getRole())) {
      throw new AccessDeniedException("Chỉ khách hàng được đặt sân trên tài khoản này.");
    }
    if (customer.getPhone() == null) {
      throw new IllegalArgumentException(
          "Vui lòng cập nhật số điện thoại trong trang Tài khoản trước khi đặt sân.");
    }
    Court c = lock(courtId);
    String request=customer.getId()+":"+token;
    Optional<Booking> prior=bookings.findByRequestKey(request);
    if(prior.isPresent()) {
      List<Booking> previous=group(prior.get());
      if(!prior.get().getCourt().getId().equals(courtId) || !prior.get().getPlayDate().equals(date)
          || !previous.stream().map(Booking::getStartHour).toList().equals(ordered))
        throw new IllegalArgumentException("Yêu cầu đã được dùng cho lịch khác.");
      return previous;
    }
    for(int hour:ordered) {
      bookings.findByActiveSlotKey(key(courtId,date,hour)).filter(this::holdExpired).ifPresent(b -> {
        for(Booking member:group(b))if(holdExpired(member))expireHold(member);
      });
      assertBookable(c,date,hour);
    }
    List<Booking> result=new ArrayList<>();
    String groupKey=java.util.UUID.randomUUID().toString();
    LocalDateTime created=now();
    for(int hour:ordered) {
    Booking b = new Booking();
    b.setCourt(c);
    b.setCustomer(customer);
    b.setPlayDate(date);
    b.setStartHour(hour);
    b.setAmount(priceFor(c, hour));
    b.setDepositAmount(depositFor(b.getAmount()));
    b.setStatus("PENDING_DEPOSIT");
    b.setActiveSlotKey(key(courtId, date, hour));
    b.setCreatedAt(created);
    b.setHoldUntil(created.plusMinutes(AppConstants.DEPOSIT_HOLD_MINUTES));
    if(ordered.size()>1)b.setGroupKey(groupKey);
    if(result.isEmpty())b.setRequestKey(request);
    result.add(bookings.saveAndFlush(b));
    }
    return result;
  }

  /** Khách ngoài chủ sân ghi: tên bắt buộc, số điện thoại và ghi chú tùy chọn, tổng tiền để trống thì theo bảng giá. */
  public record WalkIn(String name, String phone, String note, boolean paid, BigDecimal total) {
    public static WalkIn of(String name, String phone, String note, boolean paid, String total) {
      String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
      if (n.isEmpty() || n.length() > 100 || n.chars().anyMatch(Character::isISOControl))
        throw new IllegalArgumentException("Nhập tên khách (tối đa 100 ký tự).");
      String ph = phone == null ? "" : phone.replaceAll("[\\s.-]", "");
      if (!ph.isEmpty() && !ph.matches("\\+?[0-9]{8,15}"))
        throw new IllegalArgumentException("Số điện thoại khách gồm 8–15 chữ số.");
      String nt = note == null ? "" : note.trim();
      if (nt.length() > 200) throw new IllegalArgumentException("Ghi chú tối đa 200 ký tự.");
      String t = total == null ? "" : total.replaceAll("[\\s.,đ]", "");
      BigDecimal amount = null;
      if (!t.isEmpty()) {
        if (!t.matches("[0-9]{1,9}")) throw new IllegalArgumentException("Tổng tiền là số đồng, tối đa 999.999.999.");
        amount = new BigDecimal(t);
      }
      return new WalkIn(n, ph.isEmpty() ? null : ph, nt.isEmpty() ? null : nt, paid, amount);
    }
  }

  /** Lịch để chủ sân ghi khách ngoài: giờ đã qua vẫn chọn được (ghi lại khách đã chơi), trùng đơn hoặc giờ khóa thì không. */
  @Transactional(readOnly = true)
  public List<Slot> walkInSlots(Court c, LocalDate date) {
    checkWalkInDate(date);
    Set<Integer> taken = new HashSet<>();
    bookings.findByCourtIdAndPlayDate(c.getId(), date).stream()
        .filter(b -> b.getActiveSlotKey() != null && !holdExpired(b))
        .forEach(b -> taken.add(b.getStartHour()));
    Set<Integer> blocked = new HashSet<>();
    blocks.findByCourtIdAndPlayDate(c.getId(), date).forEach(b -> blocked.add(b.getStartHour()));
    List<Slot> out = new ArrayList<>();
    for (int h = c.getOpenHour(); h < c.getCloseHour(); h++) {
      String state = taken.contains(h) ? "BOOKED" : blocked.contains(h) ? "BLOCKED" : !date.atTime(h, 0).isAfter(now()) ? "PAST" : "FREE";
      out.add(new Slot(h, String.format("%02d:00 – %02d:00", h, h + 1), state, priceFor(c, h)));
    }
    return out;
  }

  public void checkWalkInDate(LocalDate date) {
    if (date == null || date.isBefore(today().minusDays(AppConstants.WALK_IN_PAST_DAYS))
        || date.isAfter(today().plusDays(AppConstants.MAX_BOOKING_DAYS)))
      throw new IllegalArgumentException("Chỉ ghi đơn khách ngoài trong " + AppConstants.WALK_IN_PAST_DAYS
          + " ngày qua đến " + AppConstants.MAX_BOOKING_DAYS + " ngày tới.");
  }

  /**
   * Chủ sân ghi đơn cho khách đặt ngoài app. Khung giờ được giữ như đơn thường để khách khác không
   * đặt trùng. Giờ đã kết thúc và đã thu tiền thì ghi nhận hoàn tất (vào doanh thu) ngay; còn lại
   * là đơn đã xác nhận, chủ sân bấm hoàn tất sau khi thu như đơn trên app.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public List<Booking> ownerBook(Long courtId, LocalDate date, List<Integer> hours, Account owner, WalkIn guest) {
    List<Integer> ordered = validateHours(hours);
    checkWalkInDate(date);
    Court c = lock(courtId);
    requireOwner(c, owner);
    if (c.isDeleted()) throw new IllegalArgumentException("Sân con đã được xóa, không thể ghi đơn mới.");
    for (int hour : ordered) {
      if (hour < c.getOpenHour() || hour >= c.getCloseHour())
        throw new IllegalArgumentException("Khung giờ nằm ngoài giờ mở cửa.");
      bookings.findByActiveSlotKey(key(courtId, date, hour)).filter(this::holdExpired).ifPresent(b -> {
        for (Booking member : group(b)) if (holdExpired(member)) expireHold(member);
      });
      String slotKey = key(courtId, date, hour);
      if (blocks.existsBySlotKey(slotKey) || bookings.existsByActiveSlotKey(slotKey))
        throw new IllegalArgumentException(String.format("Khung %02d:00 đã có đơn hoặc đang khóa. Vui lòng chọn giờ khác.", hour));
    }
    List<BigDecimal> amounts = new ArrayList<>();
    if (guest.total() == null) {
      for (int hour : ordered) amounts.add(priceFor(c, hour));
    } else {
      // chia đều tổng tiền cho các giờ, phần lẻ cộng vào giờ cuối để tổng khớp đúng số chủ sân nhập
      BigDecimal each = guest.total().divide(BigDecimal.valueOf(ordered.size()), 0, RoundingMode.DOWN);
      for (int i = 0; i < ordered.size(); i++) amounts.add(each);
      amounts.set(ordered.size() - 1, guest.total().subtract(each.multiply(BigDecimal.valueOf(ordered.size() - 1))));
    }
    LocalDateTime created = now();
    String groupKey = java.util.UUID.randomUUID().toString();
    List<Booking> result = new ArrayList<>();
    for (int i = 0; i < ordered.size(); i++) {
      int hour = ordered.get(i);
      Booking b = new Booking();
      b.setCourt(c);
      b.setCustomer(c.getOwner());
      b.setWalkIn(guest.name(), guest.phone(), guest.note());
      b.setPlayDate(date);
      b.setStartHour(hour);
      b.setAmount(amounts.get(i));
      b.setCreatedAt(created);
      b.setCommittedAt(created);
      if (guest.paid()) {
        b.setDepositAmount(amounts.get(i));
        b.setDepositSentAt(created);
        b.setDepositConfirmedAt(created);
      }
      boolean ended = !created.isBefore(date.atTime(hour, 0).plusHours(1));
      b.setStatus(guest.paid() && ended ? "COMPLETED" : "CONFIRMED");
      b.setActiveSlotKey(key(courtId, date, hour));
      if (ordered.size() > 1) b.setGroupKey(groupKey);
      result.add(bookings.saveAndFlush(b));
    }
    return result;
  }

  public static List<Integer> validateHours(List<Integer> hours) {
    if(hours==null || hours.isEmpty() || hours.size()>24 || hours.stream().anyMatch(h -> h==null || h<0 || h>23)
        || new HashSet<>(hours).size()!=hours.size())throw new IllegalArgumentException("Chọn từ 1 đến 24 giờ hợp lệ, không trùng nhau.");
    return hours.stream().sorted().toList();
  }

  public List<Booking> group(Booking b) {
    return b.getGroupKey()==null?List.of(b):bookings.findByGroupKeyOrderByStartHourAsc(b.getGroupKey());
  }

  List<Booking> lockedGroup(Long id) {
    Booking b=lockBooking(id);
    List<Booking> members=group(b);
    for(Booking member:members)entityManager.refresh(member,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    return members;
  }

  public BigDecimal groupAmount(List<Booking> members) {return members.stream().map(Booking::getAmount).reduce(BigDecimal.ZERO,BigDecimal::add);}
  public BigDecimal groupDeposit(List<Booking> members) {return members.stream().map(b -> b.getDepositAmount()==null?BigDecimal.ZERO:b.getDepositAmount()).reduce(BigDecimal.ZERO,BigDecimal::add);}
  public String groupQr(Booking b,List<Booking> members) {
    Account owner=b.getCourt().getOwner();
    if(b.getDepositAmount()==null)return null;
    if(owner.hasPaymentQr())return "/payment-qr/"+owner.getId()+"/"+owner.getPaymentQr();
    return owner.hasBankAccount()?VietQr.url(owner.getBankCode(),owner.getBankAccountNo(),owner.getBankAccountName(),groupDeposit(members),b.transferNote()):null;
  }

  private boolean holdExpired(Booking b) {
    return "PENDING_DEPOSIT".equals(b.getStatus())
        && b.getHoldUntil() != null
        && !now().isBefore(b.getHoldUntil());
  }

  private void requireHoldActive(Booking b) {
    if (holdExpired(b)) {
      throw new IllegalArgumentException(
          "Đơn đã quá "
              + AppConstants.DEPOSIT_HOLD_MINUTES
              + " phút giữ chỗ mà chưa thanh toán nên bị hủy. Vui lòng đặt lại.");
    }
  }

  private void expireHold(Booking b) {
    b.setStatus("CANCELLED");
    b.setActiveSlotKey(null);
    bookings.saveAndFlush(b);
    freed(b, b.getCustomer().getId());
    notify(
        b,
        "Đơn #"
            + b.getId()
            + " ("
            + describe(b)
            + ") đã tự hủy vì quá "
            + AppConstants.DEPOSIT_HOLD_MINUTES
            + " phút chưa thanh toán. Khung giờ đã được trả lại, bạn có thể đặt lại.");
  }

  /** Hủy các đơn chờ cọc quá hạn giữ chỗ; gọi định kỳ bởi DepositHoldJob. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public int expireHolds() {
    int count = 0;
    for (Long id : bookings.expiredHoldIds(now())) {
      Booking b = lockBooking(id);
      // đọc lại sau khi khóa: khách có thể vừa báo chuyển cọc
      if (holdExpired(b)) {
        expireHold(b);
        count++;
      }
    }
    return count;
  }

  /** Tiền cọc theo phần trăm giá đơn, làm tròn lên hàng nghìn đồng. */
  public static BigDecimal depositFor(BigDecimal amount) {
    BigDecimal thousand = BigDecimal.valueOf(1000);
    return amount
        .multiply(BigDecimal.valueOf(AppConstants.DEPOSIT_PERCENT))
        .divide(BigDecimal.valueOf(100).multiply(thousand), 0, RoundingMode.CEILING)
        .multiply(thousand)
        .min(amount);
  }

  /**
   * Ảnh QR nhận cọc: ưu tiên ảnh chủ sân tự tải lên (khách tự nhập số tiền, nội dung), nếu không
   * thì tạo VietQR điền sẵn từ tài khoản ngân hàng; null nếu chủ sân chưa có cả hai.
   */
  public static String depositQrUrl(Booking b) {
    Account owner = b.getCourt().getOwner();
    if (b.getDepositAmount() == null) {
      return null;
    }
    if (owner.hasPaymentQr()) {
      return "/payment-qr/" + owner.getId() + "/" + owner.getPaymentQr();
    }
    if (!owner.hasBankAccount()) {
      return null;
    }
    return VietQr.url(owner.getBankCode(),owner.getBankAccountNo(),owner.getBankAccountName(),b.getDepositAmount(),b.transferNote());
  }

  private Booking lockBooking(Long id) {
    Long courtId =
        bookings.courtIdFor(id).orElseThrow(() -> new NotFoundException("Không tìm thấy đơn."));
    lock(courtId);
    Booking b=bookings.findById(id).orElseThrow();
    entityManager.refresh(b,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    return b;
  }

  private void requireCustomer(Booking b, Account actor) {
    if (b.walkIn() || !b.getCustomer().getId().equals(actor.getId())) {
      throw new AccessDeniedException("Bạn không được thao tác trên đơn này.");
    }
  }

  private void requireNotStarted(Booking b) {
    if (!b.getPlayDate().atTime(b.getStartHour(), 0).isAfter(now())) {
      throw new IllegalArgumentException("Khung giờ đã bắt đầu.");
    }
  }

  /** Bước 1: khách xác nhận chắc chắn đến sân, sau đó mới được chuyển cọc. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void commit(Long id, Account customer) {
    List<Booking> members=lockedGroup(id);
    for(Booking member:members)commitOne(member.getId(),customer);
  }

  private void commitOne(Long id, Account customer) {
    Booking b = lockBooking(id);
    requireCustomer(b, customer);
    if(b.getCommittedAt()!=null)return;
    if (!"PENDING_DEPOSIT".equals(b.getStatus()) || b.getCommittedAt() != null) {
      throw new IllegalArgumentException("Đơn không ở bước xác nhận đến sân.");
    }
    requireHoldActive(b);
    requireNotStarted(b);
    b.setCommittedAt(now());
    bookings.saveAndFlush(b);
  }

  /** Bước 2: khách báo đã chuyển khoản cọc, chờ chủ sân kiểm tra. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void reportDeposit(Long id, Account customer) {
    List<Booking> members=lockedGroup(id);
    for(Booking member:members)reportDepositOne(member.getId(),customer);
  }

  private void reportDepositOne(Long id, Account customer) {
    Booking b = lockBooking(id);
    requireCustomer(b, customer);
    if("DEPOSIT_SENT".equals(b.getStatus()) || "CONFIRMED".equals(b.getStatus()))return;
    if (!"PENDING_DEPOSIT".equals(b.getStatus())) {
      throw new IllegalArgumentException("Đơn không ở bước chờ thanh toán.");
    }
    if (b.getCommittedAt() == null) {
      throw new IllegalArgumentException("Hãy xác nhận chắc chắn đến sân trước khi thanh toán.");
    }
    if (!b.getCourt().getOwner().canReceiveDeposit()) {
      throw new IllegalArgumentException("Chủ sân chưa cập nhật tài khoản nhận thanh toán.");
    }
    requireHoldActive(b);
    requireNotStarted(b);
    b.setStatus("DEPOSIT_SENT");
    b.setDepositSentAt(now());
    bookings.saveAndFlush(b);
  }

  /**
   * Bước 3: chủ sân kiểm tra tài khoản và xác nhận đã nhận cọc, khách được thông báo. Đơn khách
   * đã hủy (mất cọc) trước khi chủ sân kịp kiểm tra vẫn được xác nhận để ghi nhận vào doanh thu.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void confirmDeposit(Long id, Account owner) {
    List<Booking> members=lockedGroup(id);
    for(Booking member:members)confirmDepositOne(member.getId(),owner);
  }

  private void confirmDepositOne(Long id, Account owner) {
    Booking b = lockBooking(id);
    requireOwner(b.getCourt(), owner);
    if(b.getDepositConfirmedAt()!=null)return;
    if (!b.needsDepositCheck()) {
      throw new IllegalArgumentException("Đơn không có báo chuyển khoản cần xác nhận.");
    }
    b.setDepositConfirmedAt(now());
    if ("DEPOSIT_SENT".equals(b.getStatus())) {
      b.setStatus("CONFIRMED");
      notify(
          b,
          (b.paidInFull() ? "Chủ sân đã nhận đủ " : "Chủ sân đã nhận cọc ")
              + money(b.getDepositAmount())
              + " cho đơn #"
              + b.getId()
              + " ("
              + describe(b)
              + "). Lịch chơi đã được xác nhận"
              + (b.paidInFull() ? ", không phải trả thêm tại sân." : ", còn " + money(b.remainingAmount()) + " trả tại sân."));
    }
    bookings.saveAndFlush(b);
  }

  /** Đơn có mã chuyển khoản này (SANNHA 123 hoặc SANNHA G<nhóm>), hoặc null. */
  public Long bookingIdForNote(Long id, String groupHex) {
    if (id != null) return bookings.existsById(id) ? id : null;
    String key = groupHex.substring(0, 8) + "-" + groupHex.substring(8, 12) + "-" + groupHex.substring(12, 16) + "-"
        + groupHex.substring(16, 20) + "-" + groupHex.substring(20);
    return bookings.findByGroupKeyOrderByStartHourAsc(key.toLowerCase(java.util.Locale.ROOT)).stream().map(Booking::getId).findFirst().orElse(null);
  }

  /**
   * SePay báo tiền về tài khoản chủ sân với mã của đơn: xác nhận thanh toán thay chủ sân, kể cả khi
   * khách chưa bấm "Tôi đã chuyển". Chuyển thiếu, chuyển trùng hoặc đơn đã hủy thì để chủ sân xử lý.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AutoPaymentService.Outcome autoPaid(Long ownerId, Long id, BigDecimal amount) {
    List<Booking> members = lockedGroup(id);
    Booking first = members.get(0);
    String target = "BOOKING:" + first.getId();
    if (!first.getCourt().getOwner().getId().equals(ownerId) || first.walkIn())
      return AutoPaymentService.Outcome.ignored(null, "Mã đơn #" + first.getId() + " không thuộc sân của bạn.");
    BigDecimal due = groupDeposit(members);
    boolean awaiting = members.stream().anyMatch(b -> "PENDING_DEPOSIT".equals(b.getStatus()) || "DEPOSIT_SENT".equals(b.getStatus()) || b.needsDepositCheck());
    if (due.signum() == 0) return AutoPaymentService.Outcome.unmatched(target, "Đơn #" + first.getId() + " không cần thanh toán trước.");
    if (!awaiting) {
      String why = members.stream().allMatch(b -> b.getDepositConfirmedAt() != null)
          ? "Đơn #" + first.getId() + " đã xác nhận thanh toán trước đó, khoản này có thể là khách chuyển trùng."
          : "Đơn #" + first.getId() + " đã hủy trước khi tiền về. Liên hệ khách để hoàn lại " + money(amount) + ".";
      notifyOwner(first, "Nhận " + money(amount) + " cho đơn #" + first.getId() + " (" + describe(first) + ") nhưng cần bạn kiểm tra: " + why);
      return AutoPaymentService.Outcome.unmatched(target, why);
    }
    if (amount.compareTo(due) < 0) {
      String why = "Khách chuyển thiếu: nhận " + money(amount) + ", cần " + money(due) + ".";
      notifyOwner(first, "Đơn #" + first.getId() + " (" + describe(first) + "): " + why + " Kiểm tra với khách trước khi xác nhận.");
      return AutoPaymentService.Outcome.unmatched(target, why);
    }
    LocalDateTime at = now();
    for (Booking member : members) {
      Booking b = lockBooking(member.getId());
      if ("PENDING_DEPOSIT".equals(b.getStatus()) || "DEPOSIT_SENT".equals(b.getStatus())) {
        if (b.getCommittedAt() == null) b.setCommittedAt(at);
        if (b.getDepositSentAt() == null) b.setDepositSentAt(at);
        b.setDepositConfirmedAt(at);
        b.setStatus("CONFIRMED");
      } else if (b.needsDepositCheck()) {
        b.setDepositConfirmedAt(at);
      }
      bookings.saveAndFlush(b);
    }
    String extra = amount.compareTo(due) > 0 ? " (khách chuyển dư " + money(amount.subtract(due)) + ")" : "";
    if (members.stream().anyMatch(b -> "CONFIRMED".equals(b.getStatus())))
      notify(first, "Chủ sân đã nhận " + money(due) + " cho đơn #" + first.getId() + " (" + describe(first) + "). Lịch chơi đã được xác nhận"
          + (first.paidInFull() ? ", không phải trả thêm tại sân." : ", phần còn lại trả tại sân."));
    notifyOwner(first, "Đã tự xác nhận nhận " + money(amount) + " cho đơn #" + first.getId() + " (" + describe(first) + ")" + extra + ".");
    return AutoPaymentService.Outcome.matched(target, "Đã xác nhận thanh toán đơn #" + first.getId() + extra + ".");
  }

  /** SePay báo chủ sân đã chuyển tiền ra với nội dung HOAN SANNHA …: ghi nhận đã hoàn tiền thay chủ sân. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AutoPaymentService.Outcome autoRefunded(Long ownerId, Long id, BigDecimal amount) {
    List<Booking> members = lockedGroup(id);
    Booking first = members.get(0);
    String target = "BOOKING:" + first.getId();
    if (!first.getCourt().getOwner().getId().equals(ownerId))
      return AutoPaymentService.Outcome.ignored(null, "Mã đơn #" + first.getId() + " không thuộc sân của bạn.");
    List<Booking> open = members.stream().filter(b -> Booking.REFUND_REQUESTED.equals(b.getRefundStatus())).toList();
    if (open.isEmpty()) {
      boolean done = members.stream().anyMatch(b -> Booking.REFUND_DONE.equals(b.getRefundStatus()));
      return done ? AutoPaymentService.Outcome.ignored(target, "Đơn #" + first.getId() + " đã ghi nhận hoàn tiền trước đó.")
          : AutoPaymentService.Outcome.unmatched(target, "Đơn #" + first.getId() + " không có khoản hoàn đang chờ (khách chưa nhập tài khoản nhận?).");
    }
    BigDecimal owed = open.stream().map(Booking::getRefundAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    if (amount.compareTo(owed) < 0)
      return AutoPaymentService.Outcome.unmatched(target, "Chuyển hoàn thiếu: đã chuyển " + money(amount) + ", cần hoàn " + money(owed) + ".");
    for (Booking member : open) {
      Booking b = lockBooking(member.getId());
      b.setRefundStatus(Booking.REFUND_DONE);
      b.setRefundDoneAt(now());
      bookings.saveAndFlush(b);
    }
    notify(open.get(0), "Chủ sân đã hoàn " + money(owed) + " cho đơn #" + first.getId() + " (" + describe(first) + ") vào tài khoản "
        + open.get(0).getRefundAccountNo() + ". Vui lòng kiểm tra tài khoản.");
    return AutoPaymentService.Outcome.matched(target, "Đã ghi nhận hoàn " + money(owed) + " cho đơn #" + first.getId() + ".");
  }

  /** Chủ sân chưa thấy tiền về: đưa đơn về chờ đặt cọc để khách kiểm tra lại. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void rejectDeposit(Long id, Account owner) {
    List<Booking> members=lockedGroup(id);
    for(Booking member:members)rejectDepositOne(member.getId(),owner);
  }

  private void rejectDepositOne(Long id, Account owner) {
    Booking b = lockBooking(id);
    requireOwner(b.getCourt(), owner);
    if (!"DEPOSIT_SENT".equals(b.getStatus())) {
      throw new IllegalArgumentException("Đơn không có báo chuyển khoản cần xác nhận.");
    }
    b.setStatus("PENDING_DEPOSIT");
    b.setDepositSentAt(null);
    // cho khách thêm thời gian kiểm tra giao dịch và báo chuyển lại
    b.setHoldUntil(now().plusMinutes(AppConstants.DEPOSIT_HOLD_MINUTES));
    bookings.saveAndFlush(b);
    notify(
        b,
        "Chủ sân chưa nhận được tiền chuyển khoản cho đơn #"
            + b.getId()
            + " ("
            + describe(b)
            + "). Vui lòng kiểm tra lại giao dịch rồi báo đã chuyển khoản lại.");
  }

  private void notify(Booking b, String message) {
    // khách ngoài không có tài khoản trên app, không có ai để nhận thông báo
    if (b.walkIn()) return;
    Notification n = new Notification();
    n.setAccount(b.getCustomer());
    n.setBooking(b);
    n.setMessage(message.length() > 300 ? message.substring(0, 300) : message);
    n.setCreatedAt(now());
    notifications.save(n);
  }

  private static String describe(Booking b) {
    return String.format(
        "%s, %02d:00 %s",
        b.getCourt().getName(),
        b.getStartHour(),
        b.getPlayDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
  }

  private static String money(BigDecimal value) {
    return String.format(java.util.Locale.ROOT, "%,d", value.longValue()).replace(',', '.') + "đ";
  }

  @Transactional
  public List<Notification> recentNotifications(Account account) {
    return notifications.recentFor(account.getId());
  }

  @Transactional
  public void markNotificationsRead(Account account, Long bookingId) {
    notifications.markRead(account.getId(), bookingId, now());
  }

  @Transactional
  public void markAllNotificationsRead(Account account) {
    notifications.markAllRead(account.getId(), now());
  }

  public record FeedItem(long id, String message, String link, String time) {}

  /** latest: mốc mới; unread: số chưa đọc; items: thông báo đến sau mốc after (after < 0 là lần đầu mở trang, không trả lại cái cũ). */
  public record NotificationFeed(long latest, long unread, List<FeedItem> items) {}

  /** Thông báo nổi: những gì mới đến kể từ lần hỏi trước, kèm link mở đúng trang của người nhận. */
  @Transactional(readOnly = true)
  public NotificationFeed notificationFeed(Account account, long after) {
    long latest = notifications.latestId(account.getId());
    long unread = notifications.countByAccountIdAndReadAtIsNull(account.getId());
    if (after < 0 || after >= latest) return new NotificationFeed(latest, unread, List.of());
    var when = java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM");
    var items = notifications.unreadAfter(account.getId(), after).stream()
        .map(n -> new FeedItem(n.getId(), n.getMessage(), notificationLink(n, account), n.getCreatedAt().format(when)))
        .toList();
    return new NotificationFeed(latest, unread, items);
  }

  /** Link của thông báo: link riêng nếu có; đơn đặt thì chủ sân mở trang quản lý đơn, khách mở trang đơn của mình. */
  static String notificationLink(Notification n, Account viewer) {
    if (n.getLink() != null) return n.getLink();
    var b = n.getBooking();
    if (b == null) return "/bookings";
    var owner = b.getCourt() == null ? null : b.getCourt().getOwner();
    return owner != null && owner.getId().equals(viewer.getId()) ? "/owner/bookings/" + b.getId() : "/bookings/" + b.getId();
  }

  /** Người xem bấm vào một thông báo: đánh dấu đúng thông báo đó đã đọc. Thông báo của người khác thì bỏ qua. */
  @Transactional
  public boolean markNotificationRead(Account account, Long id) {
    return notifications.markOneRead(account.getId(), id, now()) > 0;
  }

  /** Tài khoản khách nhận tiền hoàn. */
  public record RefundAccount(String bankCode, String accountNo, String accountName) {
    public static RefundAccount of(String bank, String number, String name) {
      String b = bank == null ? "" : bank.trim(), n = number == null ? "" : number.replaceAll("\\s", ""), h = name == null ? "" : name.trim();
      if (b.isEmpty() && n.isEmpty() && h.isEmpty()) return null;
      if (!AppConstants.BANKS.containsKey(b)) throw new IllegalArgumentException("Chọn ngân hàng nhận hoàn tiền.");
      if (!n.matches("[0-9]{6,30}")) throw new IllegalArgumentException("Số tài khoản nhận hoàn tiền gồm 6–30 chữ số.");
      if (h.isEmpty() || h.length() > 100 || h.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Nhập tên chủ tài khoản nhận hoàn tiền (tối đa 100 ký tự).");
      return new RefundAccount(b, n, h.toUpperCase(java.util.Locale.ROOT));
    }
  }

  /** Tiền hoàn khi khách hủy sớm: REFUND_PERCENT của số đã trả, làm tròn đến đồng. */
  public static BigDecimal refundFor(BigDecimal paid) {
    return paid.multiply(BigDecimal.valueOf(AppConstants.REFUND_PERCENT)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
  }

  /** Khách đã trả tiền và hủy lúc này thì có được hoàn không; đơn nhiều giờ tính theo giờ bắt đầu sớm nhất. */
  public boolean refundableNow(Booking b) {
    return b.depositPaid() && refundableAt(group(b), now());
  }

  private static boolean refundableAt(List<Booking> members, LocalDateTime at) {
    LocalDateTime start = members.stream().map(m -> m.getPlayDate().atTime(m.getStartHour(), 0)).min(LocalDateTime::compareTo).orElseThrow();
    return !start.isBefore(at.plusHours(AppConstants.REFUND_CUTOFF_HOURS));
  }

  /** Khách hủy đơn đã trả tiền trước giờ chơi từ 3 tiếng được hoàn 90% (cần tài khoản nhận), muộn hơn thì không hoàn; chủ sân hủy thì hoàn toàn bộ. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Booking cancel(Long id, Account actor) {
    return cancel(id, actor, null);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Booking cancel(Long id, Account actor, RefundAccount refundTo) {
    List<Booking> members=lockedGroup(id);
    Booking result=null;
    LocalDateTime at=now();
    boolean refundable=refundableAt(members,at);
    for(Booking member:members){Booking changed=cancelOne(member.getId(),actor,refundTo,refundable,at);if(changed.getId().equals(id))result=changed;}
    BigDecimal refund=members.stream().map(m->bookings.findById(m.getId()).orElseThrow().getRefundAmount()).filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO,BigDecimal::add);
    if(result!=null&&Booking.REFUND_REQUESTED.equals(result.getRefundStatus()))
      notifyOwner(result,"Khách hủy đơn #"+result.getId()+" ("+describe(result)+") và yêu cầu hoàn "+money(refund)
          +". Hãy chuyển khoản hoàn lại trước "+result.getRefundDueAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy"))+".");
    return result;
  }

  /** Chủ sân hủy đơn đã trả tiền: khách nhập tài khoản nhận hoàn, hạn 48 giờ tính từ lúc này. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void provideRefundAccount(Long id, Account customer, RefundAccount to) {
    if (to == null) throw new IllegalArgumentException("Nhập tài khoản ngân hàng nhận hoàn tiền.");
    List<Booking> members=lockedGroup(id);
    Booking first=null;
    LocalDateTime at = now();
    for (Booking member : members) {
      Booking b = lockBooking(member.getId());
      requireCustomer(b, customer);
      if (!Booking.REFUND_WAITING_ACCOUNT.equals(b.getRefundStatus())) continue;
      b.setRefundAccount(to.bankCode(), to.accountNo(), to.accountName());
      b.setRefundStatus(Booking.REFUND_REQUESTED);
      b.setRefundDueAt(at.plusHours(AppConstants.REFUND_DEADLINE_HOURS));
      bookings.saveAndFlush(b);
      if (first == null) first = b;
    }
    if (first == null) throw new IllegalArgumentException("Đơn không có khoản hoàn tiền đang chờ tài khoản.");
    notifyOwner(first, "Khách đã nhập tài khoản nhận hoàn tiền cho đơn #" + first.getId() + " (" + describe(first) + "). Hãy hoàn tiền trước "
        + first.getRefundDueAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")) + ".");
  }

  /** Chủ sân đã chuyển khoản hoàn lại cho khách. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void markRefunded(Long id, Account owner) {
    settleRefund(id, owner, Booking.REFUND_DONE);
  }

  /** Chủ sân kiểm tra không thấy tiền khách chuyển nên không có gì để hoàn. */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void markRefundNotReceived(Long id, Account owner) {
    settleRefund(id, owner, Booking.REFUND_NOT_RECEIVED);
  }

  private void settleRefund(Long id, Account owner, String outcome) {
    List<Booking> members=lockedGroup(id);
    Booking first=null;BigDecimal total=BigDecimal.ZERO;
    for (Booking member : members) {
      Booking b = lockBooking(member.getId());
      requireOwner(b.getCourt(), owner);
      if (outcome.equals(b.getRefundStatus())) { if (first == null) first = b; continue; }
      if (Booking.REFUND_DONE.equals(outcome) && !Booking.REFUND_REQUESTED.equals(b.getRefundStatus()))
        throw new IllegalArgumentException("Khách chưa nhập tài khoản nhận hoàn tiền hoặc đơn không có khoản cần hoàn.");
      if (Booking.REFUND_NOT_RECEIVED.equals(outcome) && (!b.refundOpen() || b.getDepositConfirmedAt() != null))
        throw new IllegalArgumentException("Bạn đã xác nhận nhận tiền của đơn này nên cần hoàn tiền cho khách.");
      b.setRefundStatus(outcome);
      b.setRefundDoneAt(now());
      bookings.saveAndFlush(b);
      total = total.add(b.getRefundAmount());
      if (first == null) first = b;
    }
    if (first == null) throw new IllegalArgumentException("Đơn không có khoản hoàn tiền.");
    if (total.signum() > 0) notify(first, Booking.REFUND_DONE.equals(outcome)
        ? "Chủ sân đã hoàn " + money(total) + " cho đơn #" + first.getId() + " (" + describe(first) + ") vào tài khoản " + first.getRefundAccountNo() + ". Vui lòng kiểm tra tài khoản."
        : "Chủ sân báo chưa nhận được tiền bạn chuyển cho đơn #" + first.getId() + " (" + describe(first) + ") nên không có khoản hoàn. Nếu bạn đã chuyển, hãy liên hệ chủ sân hoặc Sân Nhà.");
  }

  @Transactional(readOnly = true)
  public List<Booking> openRefundsForOwner(Long ownerId) {
    return bookings.openRefundsForOwner(ownerId, List.of(Booking.REFUND_WAITING_ACCOUNT, Booking.REFUND_REQUESTED));
  }

  @Transactional(readOnly = true)
  public List<Booking> settledRefundsForOwner(Long ownerId) {
    return bookings.settledRefundsForOwner(ownerId, List.of(Booking.REFUND_DONE, Booking.REFUND_NOT_RECEIVED), org.springframework.data.domain.PageRequest.of(0, 30));
  }

  private void notifyOwner(Booking b, String message) {
    Notification n = new Notification();
    n.setAccount(b.getCourt().getOwner());
    n.setBooking(b);
    n.setMessage(message.length() > 300 ? message.substring(0, 300) : message);
    n.setCreatedAt(now());
    notifications.save(n);
  }

  private Booking cancelOne(Long id, Account actor, RefundAccount refundTo, boolean refundable, LocalDateTime at) {
    Booking b = lockBooking(id);
    boolean owner = b.getCourt().getOwner().getId().equals(actor.getId());
    if(owner)requireOwner(b.getCourt(),actor);
    if (!owner && !b.getCustomer().getId().equals(actor.getId())) {
      throw new AccessDeniedException("Bạn không được hủy đơn này.");
    }
    if (b.walkIn()) {
      // đơn khách ngoài do chủ sân tự ghi: hủy bất cứ lúc nào (kể cả ghi nhầm đơn đã hoàn tất), không có hoàn tiền qua app
      if (!owner) throw new AccessDeniedException("Bạn không được hủy đơn này.");
      if ("CANCELLED".equals(b.getStatus())) return b;
      b.setStatus("CANCELLED");
      b.setActiveSlotKey(null);
      b.setDepositForfeited(false);
      Booking cancelled = bookings.saveAndFlush(b);
      if (start(b).isAfter(at)) freed(b, actor.getId());
      return cancelled;
    }
    if (!b.isActive()) {
      if("CANCELLED".equals(b.getStatus()))return b;
      throw new IllegalArgumentException("Chỉ hủy đơn đang giữ khung giờ.");
    }
    LocalDateTime start = b.getPlayDate().atTime(b.getStartHour(), 0);
    if (!start.isAfter(at)) {
      throw new IllegalArgumentException("Không thể hủy sau khi giờ chơi bắt đầu.");
    }
    if (b.depositPaid()) {
      if (owner) {
        // chủ sân hủy: hoàn toàn bộ số khách đã trả, chờ khách nhập tài khoản nhận
        b.setRefundAmount(b.getDepositAmount());
        b.setRefundStatus(Booking.REFUND_WAITING_ACCOUNT);
        b.setRefundRequestedAt(at);
      } else if (refundable) {
        if (refundTo == null) {
          throw new IllegalArgumentException("Nhập tài khoản ngân hàng để nhận hoàn " + AppConstants.REFUND_PERCENT + "% tiền sân.");
        }
        b.setRefundAmount(refundFor(b.getDepositAmount()));
        b.setRefundAccount(refundTo.bankCode(), refundTo.accountNo(), refundTo.accountName());
        b.setRefundStatus(Booking.REFUND_REQUESTED);
        b.setRefundRequestedAt(at);
        b.setRefundDueAt(at.plusHours(AppConstants.REFUND_DEADLINE_HOURS));
      }
    }
    b.setDepositForfeited(!owner && b.depositPaid());
    b.setStatus("CANCELLED");
    b.setActiveSlotKey(null);
    Booking saved = bookings.saveAndFlush(b);
    freed(b, actor.getId());
    if (owner) {
      notify(
          b,
          "Chủ sân đã hủy đơn #"
              + b.getId()
              + " ("
              + describe(b)
              + ")."
              + (b.depositPaid()
                  ? " Bạn được hoàn " + money(b.getDepositAmount()) + ": mở đơn và nhập tài khoản nhận hoàn tiền, chủ sân sẽ chuyển trong vòng "
                      + AppConstants.REFUND_DEADLINE_HOURS + " giờ."
                  : ""));
    }
    return saved;
  }

  /**
   * Báo cáo theo ngày chơi. Doanh thu ghi nhận = tiền thuê của đơn hoàn tất + cọc giữ lại khi
   * khách hủy. Cọc của đơn chưa chơi chỉ là tiền đang giữ, chưa tính doanh thu vì có thể phải
   * hoàn nếu chủ sân hủy; khi đơn hoàn tất, cọc nằm trong tiền thuê.
   */
  public record RevenueReport(
      BigDecimal revenue,
      BigDecimal rentals,
      BigDecimal forfeited,
      BigDecimal heldDeposits,
      int completedCount,
      int forfeitedCount,
      int heldCount,
      java.util.Map<String, BigDecimal> byCourt,
      BigDecimal walkInRentals,
      int walkInCount) {

    /** Tiền thuê từ khách đặt trên app (đơn hoàn tất, không gồm khách ngoài). */
    public BigDecimal onlineRentals() {
      return rentals.subtract(walkInRentals);
    }

    public BigDecimal received() {
      return revenue.add(heldDeposits);
    }
  }

  @Transactional(readOnly = true)
  public RevenueReport revenueReport(Long ownerId, LocalDate from, LocalDate to, Long courtId) {
    return revenueReport(ownerId,from,to,courtId,null,"");
  }

  @Transactional(readOnly=true)
  public RevenueReport revenueReport(Long ownerId, LocalDate from, LocalDate to, Long courtId,Long venueId,String status) {
    BigDecimal rentals = BigDecimal.ZERO;
    BigDecimal forfeited = BigDecimal.ZERO;
    BigDecimal held = BigDecimal.ZERO;
    int completed = 0;
    int forfeitedCount = 0;
    int heldCount = 0;
    java.util.Map<String, BigDecimal> byCourt = new java.util.LinkedHashMap<>();
    BigDecimal walkIns = BigDecimal.ZERO;
    int walkInCount = 0;
    for (Booking b : bookings.moneyForOwner(ownerId, from, to)) {
      if(venueId!=null && (b.getCourt().getVenue()==null || !b.getCourt().getVenue().getId().equals(venueId)))continue;
      if(status!=null && !status.isBlank() && !status.equals(b.getStatus()))continue;
      if (courtId != null && !b.getCourt().getId().equals(courtId)) {
        continue;
      }
      BigDecimal earned;
      if ("COMPLETED".equals(b.getStatus())) {
        earned = b.getAmount();
        rentals = rentals.add(earned);
        completed++;
        if (b.walkIn()) {
          walkIns = walkIns.add(earned);
          walkInCount++;
        }
      } else if ("CANCELLED".equals(b.getStatus())) {
        // chủ sân hủy thì phải hoàn toàn bộ, không tính
        if (!b.getDepositForfeited()) {
          continue;
        }
        // khách hủy: chủ sân giữ phần không phải hoàn; báo không nhận được tiền thì không có gì
        if (Booking.REFUND_NOT_RECEIVED.equals(b.getRefundStatus())) continue;
        earned = b.getRefundAmount() == null ? b.getDepositAmount() : b.getDepositAmount().subtract(b.getRefundAmount());
        forfeited = forfeited.add(earned);
        forfeitedCount++;
      } else {
        continue;
      }
      byCourt.merge(
          b.getCourt().getName() + " (#" + b.getCourt().getId() + ")", earned, BigDecimal::add);
    }
    // Cọc đang giữ tính trên mọi đơn chưa chơi, không theo khoảng ngày
    for (Booking b : bookings.heldDepositsForOwner(ownerId)) {
      if(venueId!=null && (b.getCourt().getVenue()==null || !b.getCourt().getVenue().getId().equals(venueId)))continue;
      if(status!=null && !status.isBlank() && !status.equals(b.getStatus()))continue;
      if(b.getPlayDate().isBefore(from) || b.getPlayDate().isAfter(to))continue;
      if (courtId == null || b.getCourt().getId().equals(courtId)) {
        held = held.add(b.getDepositAmount());
        heldCount++;
      }
    }
    return new RevenueReport(
        rentals.add(forfeited),
        rentals,
        forfeited,
        held,
        completed,
        forfeitedCount,
        heldCount,
        byCourt,
        walkIns,
        walkInCount);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void complete(Long id, Account owner) {
    List<Booking> members=lockedGroup(id);
    for(Booking member:members)completeOne(member.getId(),owner);
  }

  private void completeOne(Long id, Account owner) {
    Booking b = lockBooking(id);
    requireOwner(b.getCourt(), owner);
    if("COMPLETED".equals(b.getStatus()))return;
    if (!"CONFIRMED".equals(b.getStatus())) {
      throw new IllegalArgumentException("Chỉ hoàn tất đơn đã xác nhận thanh toán.");
    }
    if (now().isBefore(b.getPlayDate().atStartOfDay().plusHours(b.getStartHour() + 1))) {
      throw new IllegalArgumentException("Chỉ hoàn tất sau khi khung giờ kết thúc và đã thu tiền.");
    }
    b.setStatus("COMPLETED");
    bookings.saveAndFlush(b);
  }

  private static LocalDateTime start(Booking b) { return b.getPlayDate().atTime(b.getStartHour(), 0); }

  /**
   * Chủ sân báo khách không đến: sau khi khung giờ kết thúc, với đơn đã thanh toán của khách đặt trên app.
   * Đơn vẫn hoàn tất (tiền khách đã trả là của chủ sân) nhưng khách bị trừ điểm uy tín và nhận thông báo.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void markNoShow(Long id, Account owner) {
    List<Booking> members = lockedGroup(id);
    Booking first = null;
    for (Booking member : members) {
      Booking b = lockBooking(member.getId());
      requireOwner(b.getCourt(), owner);
      if (b.walkIn()) throw new IllegalArgumentException("Đơn khách ngoài không dùng điểm uy tín.");
      if (b.isNoShow()) { if (first == null) first = b; continue; }
      if (!"CONFIRMED".equals(b.getStatus()) && !"COMPLETED".equals(b.getStatus()))
        throw new IllegalArgumentException("Chỉ báo khách không đến với đơn đã thanh toán.");
      if (now().isBefore(start(b).plusHours(1)))
        throw new IllegalArgumentException("Chỉ báo khách không đến sau khi khung giờ kết thúc.");
      b.setStatus("COMPLETED");
      b.setNoShow(true);
      bookings.saveAndFlush(b);
      if (first == null) first = b;
    }
    if (first != null) notify(first, "Chủ sân báo bạn không đến sân đơn #" + first.getId() + " (" + describe(first)
        + "). Điểm uy tín của bạn bị trừ. Nếu có nhầm lẫn, hãy nhắn chủ sân hoặc liên hệ Sân Nhà.");
  }

  /**
   * Chủ sân giữ các giờ của sân cho kèo giao lưu: cùng khóa sân và kiểm tra như khi khách đặt,
   * rồi lưu thành lịch khóa gắn với kèo để khách khác không đặt trùng.
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void holdForMatch(PlayMatch match, Account owner) {
    Court c = lock(match.getCourt().getId());
    requireOwner(c, owner);
    LocalDate date = match.getPlayDate();
    for (int hour = match.getStartHour(); hour < match.getEndHour(); hour++) {
      bookings.findByActiveSlotKey(key(c.getId(), date, hour)).filter(this::holdExpired).ifPresent(b -> {
        for (Booking member : group(b)) if (holdExpired(member)) expireHold(member);
      });
      assertBookable(c, date, hour);
    }
    for (int hour = match.getStartHour(); hour < match.getEndHour(); hour++) {
      BlockedSlot b = new BlockedSlot();
      b.setCourt(c);
      b.setPlayDate(date);
      b.setStartHour(hour);
      b.setSlotKey(key(c.getId(), date, hour));
      b.setMatch(match);
      blocks.saveAndFlush(b);
    }
  }

  /** Các sân con của chủ sân, mới nhất trước. */
  @Transactional(readOnly = true)
  public List<Court> courtsOf(Account owner) {
    return courts.findByOwnerIdOrderByIdDesc(owner.getId());
  }

  /** Trả lại cho khách đặt các giờ kèo đang giữ (khi chủ sân đóng kèo). */
  @Transactional
  public void releaseMatch(PlayMatch match) {
    blocks.deleteAll(blocks.findByMatchId(match.getId()));
    blocks.flush();
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void toggleBlock(Long id, LocalDate date, int hour, Account owner) {
    Court c = lock(id);
    requireOwner(c, owner);
    if(c.isDeleted()||c.getOwner().isDeleted())throw new IllegalArgumentException("Sân con đã xóa, không thể thay đổi lịch.");
    futureSlot(c, date, hour);
    String slotKey = key(id, date, hour);
    Optional<BlockedSlot> old = blocks.findBySlotKey(slotKey);
    if (old.isPresent() && old.get().getMatch() != null) {
      throw new IllegalArgumentException("Giờ này đang giữ cho kèo giao lưu. Đóng kèo nếu muốn mở lại giờ này.");
    }
    if (old.isPresent()) {
      blocks.delete(old.get());
      return;
    }
    if (bookings.existsByActiveSlotKey(slotKey)) {
      throw new IllegalArgumentException("Không thể khóa khung giờ đã có đơn.");
    }
    BlockedSlot b = new BlockedSlot();
    b.setCourt(c);
    b.setPlayDate(date);
    b.setStartHour(hour);
    b.setSlotKey(slotKey);
    blocks.saveAndFlush(b);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Court saveCourt(Long id, CourtForm f, Account requestedOwner, List<MultipartFile> uploads) {
    Account owner=entityManager.find(Account.class,requestedOwner.getId(),jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    if (owner==null || !owner.canManageCourts()) {
      throw new AccessDeniedException("Chỉ chủ sân được quản lý sân.");
    }
    if (f.getOpenHour() >= f.getCloseHour()) {
      throw new IllegalArgumentException("Giờ đóng cửa phải sau giờ mở cửa.");
    }
    if (!AppConstants.AREAS.contains(f.getArea())) {
      throw new IllegalArgumentException("Chọn khu vực hợp lệ.");
    }
    boolean peak =
        f.getPeakStart() != null || f.getPeakEnd() != null || f.getPeakPrice() != null;
    if (peak) {
      if (f.getPeakStart() == null || f.getPeakEnd() == null || f.getPeakPrice() == null) {
        throw new IllegalArgumentException("Nhập đủ giờ bắt đầu, giờ kết thúc và giá cao điểm.");
      }
      if (f.getPeakStart() >= f.getPeakEnd()) {
        throw new IllegalArgumentException("Khung giá cao điểm không hợp lệ.");
      }
      if (f.getPeakStart() < f.getOpenHour() || f.getPeakEnd() > f.getCloseHour()) {
        throw new IllegalArgumentException("Khung giá cao điểm phải nằm trong giờ mở cửa.");
      }
    }
    Court c = id == null ? new Court() : lock(id);
    if(c.isDeleted())throw new IllegalArgumentException("Sân con đã xóa, không thể chỉnh sửa hoặc khôi phục qua form.");
    if(f.getCourtCount()<1 || f.getCourtCount()>100)throw new IllegalArgumentException("Số sân từ 1 đến 100.");
    Venue venue=c.getVenue();
    if(venue!=null && f.getVenueId()!=null && !venue.getId().equals(f.getVenueId()))
      throw new IllegalArgumentException("Không chuyển sân có lịch sử sang địa điểm khác.");
    if(venue==null && f.getVenueId()!=null) {
      venue=entityManager.find(Venue.class,f.getVenueId(),jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
      if(venue==null || !venue.getOwner().getId().equals(owner.getId()))throw new AccessDeniedException("Địa điểm không thuộc bạn.");
    }
    if(venue==null) {
      venue=new Venue();venue.setOwner(owner);
      String venueName=f.getVenueName()==null || f.getVenueName().isBlank()?f.getName():f.getVenueName();
      if(venueName==null || venueName.isBlank() || venueName.trim().length()>100)throw new IllegalArgumentException("Nhập tên địa điểm, tối đa 100 ký tự.");
      venue.setName(venueName.trim());
      venue.setAddress(f.getAddress().trim());venue.setArea(f.getArea());venue.setDescription(f.getDescription());
      entityManager.persist(venue);
    }
    c.setVenue(venue);
    if (id != null) {
      requireOwner(c, owner);
      boolean conflict =
          bookings.findByCourtOwnerIdOrderByCreatedAtDesc(owner.getId()).stream()
              .anyMatch(
                  b ->
                      b.getCourt().getId().equals(id)
                          && b.isActive()
                          && !b.getPlayDate().isBefore(today())
                          && (b.getStartHour() < f.getOpenHour()
                              || b.getStartHour() >= f.getCloseHour()));
      if (conflict) {
        throw new IllegalArgumentException(
            "Giờ mở cửa mới loại bỏ khung giờ có đơn. Hãy xử lý đơn trước.");
      }
    }
    String name=f.getName()==null?"":f.getName().trim();
    if(id==null) {
      long number=venue.allocateCourtNumber(courts.findByVenueIdOrderByIdAsc(venue.getId()));
      if(name.isBlank())name=venue.getName()+" - Sân "+number;
    }
    if(name.isBlank() || name.length()>120)throw new IllegalArgumentException("Tên sân từ 1 đến 120 ký tự.");
    c.setName(name);
    c.setSport(f.getSport());
    c.setArea(venue.getArea());
    c.setAddress(venue.getAddress());
    c.setDescription(f.getDescription());
    c.setAmenities(f.getAmenities());
    c.setPrice(f.getPrice());
    c.setOpenHour(f.getOpenHour());
    c.setCloseHour(f.getCloseHour());
    c.setActive(f.getActive());
    c.setOwner(owner);
    c.getPriceRules().clear();
    BigDecimal min = f.getPrice();
    if (peak) {
      PriceRule rule = new PriceRule();
      rule.setCourt(c);
      rule.setStartHour(f.getPeakStart());
      rule.setEndHour(f.getPeakEnd());
      rule.setPrice(f.getPeakPrice());
      c.getPriceRules().add(rule);
      min = min.min(f.getPeakPrice());
    }
    c.setMinPrice(min);
    Court saved = courts.saveAndFlush(c);
    addImages(saved, owner, uploads);
    if(id==null && f.getCourtCount()>1) {
      for(int i=2;i<=f.getCourtCount();i++) {
        CourtForm child=new CourtForm(saved);child.setName(null);child.setCourtCount(1);
        saveCourt(null,child,owner,List.of());
      }
    }
    return saved;
  }

  @Transactional(readOnly=true)
  public List<Court> siblings(Court court) {
    return (court.getVenue()==null?List.of(court):courts.findByVenueIdOrderByIdAsc(court.getVenue().getId())).stream().filter(c -> !c.isDeleted()).toList();
  }

  @Transactional(isolation=Isolation.READ_COMMITTED)
  public void deleteCourt(Long id,Account requestedOwner) {
    Court court=lock(id);
    Account owner=entityManager.find(Account.class,requestedOwner.getId());
    if(owner==null)throw new AccessDeniedException("Không có quyền quản lý sân.");
    entityManager.refresh(owner);
    requireOwner(court,owner);
    if(court.isDeleted())return;
    // The same court lock guards new single/group bookings. Re-read after locking.
    if(bookings.existsByCourtIdAndStatusIn(id,AppConstants.ACTIVE_STATUSES))
      throw new IllegalArgumentException("Không thể xóa sân con đang có đơn còn hiệu lực (giữ chỗ, chờ thanh toán hoặc đã xác nhận). Hãy xử lý các đơn trước.");
    court.softDelete(now(),owner.getId());
    courts.saveAndFlush(court);
  }

  @Transactional(readOnly=true)
  public org.springframework.data.domain.Page<Court> searchVenues(String q,String sport,String area,BigDecimal min,BigDecimal max,LocalDate date,int page) {
    List<Court> all=venues(courts.search(q,sport,area,min,max,org.springframework.data.domain.Pageable.unpaged()),date);
    int start=Math.min(all.size(),Math.max(0,page)*8);
    return new org.springframework.data.domain.PageImpl<>(all.subList(start,Math.min(start+8,all.size())),org.springframework.data.domain.PageRequest.of(Math.max(0,page),8),all.size());
  }

  /** Every venue taking bookings, as the court the home page shows for it (for the sitemap). */
  @Transactional(readOnly=true)
  public List<Court> publicVenues() {
    return venues(courts.search("","","",null,null,org.springframework.data.domain.Pageable.unpaged()),null);
  }

  /** One court per venue, the cheapest; with a date, only venues with a free hour that day. */
  private List<Court> venues(Iterable<Court> found,LocalDate date) {
    java.util.Map<String,Court> grouped=new java.util.LinkedHashMap<>();
    for(Court c:found) {
      if(date!=null && slots(c,date).stream().noneMatch(s -> "FREE".equals(s.state())))continue;
      String k=c.getVenue()==null?"court"+c.getId():"venue"+c.getVenue().getId();
      Court old=grouped.get(k);
      if(old==null || c.getMinPrice().compareTo(old.getMinPrice())<0)grouped.put(k,c);
    }
    return new ArrayList<>(grouped.values());
  }

  @Transactional
  public void addImages(Court court, Account owner, List<MultipartFile> uploads) {
    requireOwner(court, owner);
    if(court.isDeleted())throw new IllegalArgumentException("Không thể sửa ảnh sân con đã xóa.");
    if (uploads == null) {
      return;
    }
    int sort = (int) images.countByCourtId(court.getId());
    for (MultipartFile file : uploads) {
      if (file == null || file.isEmpty()) {
        continue;
      }
      if (sort >= AppConstants.MAX_IMAGES) {
        throw new IllegalArgumentException("Mỗi sân tối đa 8 ảnh.");
      }
      ImageStorageService.StoredImage stored = storage.save(file);
      storage.write(court.getId(), stored.storedName(), file);
      CourtImage img = new CourtImage();
      img.setCourt(court);
      img.setStoredName(stored.storedName());
      img.setContentType(stored.contentType());
      img.setSortOrder(sort++);
      images.save(img);
    }
  }

  @Transactional
  public void deleteImage(Long courtId, Long imageId, Account owner) {
    Court court = requireCourt(courtId);
    requireOwner(court, owner);
    if(court.isDeleted())throw new IllegalArgumentException("Ảnh sân con đã xóa được giữ cùng lịch sử.");
    CourtImage img =
        images
            .findByIdAndCourtId(imageId, courtId)
            .orElseThrow(() -> new NotFoundException("Không tìm thấy ảnh."));
    storage.delete(courtId, img.getStoredName());
    images.delete(img);
  }
}
