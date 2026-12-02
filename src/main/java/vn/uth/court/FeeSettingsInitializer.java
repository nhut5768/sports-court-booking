package vn.uth.court;
import org.springframework.stereotype.Component;
import org.springframework.boot.*;
import org.springframework.transaction.annotation.Transactional;
@Component
class FeeSettingsInitializer implements ApplicationRunner {
 private final FeeSettingsRepository settings;
 private final AdminControlRepository control;
 FeeSettingsInitializer(FeeSettingsRepository settings,AdminControlRepository control){this.settings=settings;this.control=control;}
 @Override @Transactional public void run(ApplicationArguments args){
  if(!control.existsById(1L))control.save(new AdminControl(1L));
  if(!settings.existsById(1L))settings.save(new FeeSettings());
 }
}
