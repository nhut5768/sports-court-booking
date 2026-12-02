package vn.uth.court;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
@Service
public class OtpRateService {
 private final OtpRateRepository rates;
 private final Clock clock;
 public OtpRateService(OtpRateRepository rates,Clock clock){this.rates=rates;this.clock=clock;}
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void acquire(String key, int limit) {
  // Fixed buckets bound storage and serialize requests across application instances.
  int bucket;
  try { byte[] hash=MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
   bucket=((hash[0]&255)*256+(hash[1]&255))%1024;
  } catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException();}
  String id=Integer.toString(bucket);
  var rate=rates.lock(id);
  if(rate==null)throw new IllegalArgumentException("Dịch vụ OTP chưa sẵn sàng. Vui lòng thử lại sau.");
  if(!clock.instant().isBefore(rate.windowStart.plusSeconds(3600))){rate.windowStart=clock.instant();rate.requests=0;}
  if(rate.requests>=limit)throw new IllegalArgumentException("Đã đạt giới hạn gửi mã. Vui lòng thử lại sau một giờ.");
  rate.requests++;
 }
}
