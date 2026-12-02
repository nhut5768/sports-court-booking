package vn.uth.court;
import org.springframework.stereotype.Component;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
@Component
class OtpRateInitializer implements ApplicationRunner {
 private final OtpRateRepository rates;
 OtpRateInitializer(OtpRateRepository rates){this.rates=rates;}
 @Override @Transactional public void run(ApplicationArguments args){
  if(rates.count()==0)for(int i=0;i<1024;i++){var r=new OtpRate();r.id=Integer.toString(i);r.windowStart=Instant.EPOCH;rates.save(r);}
 }
}
