package vn.uth.court;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import javax.imageio.ImageIO;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Loopback H2 browser fixture only. Never included in the application artifact. */
public class OwnerVenuePreview {
  public static void main(String[] args) throws Exception {
    var app=new SpringApplication(CourtApplication.class);app.setAdditionalProfiles("demo");
    var ctx=app.run(args);var accounts=ctx.getBean(AccountRepository.class);var encoder=ctx.getBean(PasswordEncoder.class);
    Account owner=new Account();owner.setName("Chủ sân kiểm thử");owner.setEmail("owner@venue-qa.invalid");owner.setPhone("0900000001");owner.setRole("OWNER");owner.setPassword(encoder.encode("Demo@12345"));TestOwnerTerms.accept(owner);accounts.saveAndFlush(owner);
    Account guest=new Account();guest.setName("Khách kiểm thử");guest.setEmail("guest@venue-qa.invalid");guest.setPhone("0900000002");guest.setRole("CUSTOMER");guest.setPassword(encoder.encode("Demo@12345"));TestOwnerTerms.accept(guest);accounts.saveAndFlush(guest);
    var service=ctx.getBean(BookingService.class);var venues=ctx.getBean(VenueService.class);var courts=ctx.getBean(CourtRepository.class);
    var picture=new BufferedImage(640,400,BufferedImage.TYPE_INT_RGB);var g=picture.createGraphics();g.setColor(new Color(28,93,65));g.fillRect(0,0,640,400);g.setColor(new Color(137,182,112));g.fillRect(65,35,510,330);g.setColor(Color.WHITE);g.drawRect(85,55,470,290);g.drawLine(320,55,320,345);g.drawLine(85,200,555,200);g.drawRect(150,55,340,290);g.dispose();var bytes=new ByteArrayOutputStream();ImageIO.write(picture,"png",bytes);
    CourtForm f=new CourtForm();f.setVenueName("Cầu lông Bình Minh");f.setCourtCount(12);f.setSport("Cầu lông");f.setArea("Thủ Đức");f.setAddress("123 Đường số 2, Thủ Đức");f.setPrice(new BigDecimal("120000"));f.setPeakStart(18);f.setPeakEnd(21);f.setPeakPrice(new BigDecimal("180000"));
    Court first=service.saveCourt(null,f,owner,List.of(new MockMultipartFile("photos","qa-court.png","image/png",bytes.toByteArray())));
    Court second=courts.findByVenueIdOrderByIdAsc(first.getVenue().getId()).get(1);var edit=new CourtForm(service.loadDetails(second.getId()));edit.setName("Sân VIP cạnh cửa sổ");edit.setPrice(new BigDecimal("160000"));edit.setPeakPrice(new BigDecimal("240000"));service.saveCourt(second.getId(),edit,owner,List.of());
    var day=service.today().plusDays(1);service.toggleBlock(first.getId(),day,10,owner);service.book(first.getId(),day,11,guest);
    venues.create("Địa điểm mới · Quận 7","45 Nguyễn Văn Linh, Quận 7","Quận 7",owner);
    System.out.println("OWNER_VENUE_QA_READY");
  }
}
