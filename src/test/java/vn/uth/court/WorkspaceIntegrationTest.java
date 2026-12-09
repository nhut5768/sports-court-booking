package vn.uth.court;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:workspace;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@AutoConfigureMockMvc @ActiveProfiles("demo") @Transactional
class WorkspaceIntegrationTest {
 @Autowired AccountRepository accounts;@Autowired CourtRepository courts;@Autowired BookingRepository bookings;
 @Autowired WorkspaceService workspace;@Autowired MockMvc mvc;@Autowired FeeChargeRepository fees;
 @Autowired VenueRepository venues;
 Account owner,other,customer,admin;Court mine,foreign;LocalDate today;
 Account account(String role,String name){var a=new Account();a.setEmail(name+"@workspace.test");a.setName(name);a.setRole(role);a.setPassword("unchanged");TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);}
 Court court(Account a,String name){var v=new Venue();v.setOwner(a);v.setName(name);v.setAddress("Test address");v.setArea("Thủ Đức");venues.saveAndFlush(v);var c=new Court();c.setVenue(v);c.setOwner(a);c.setName(name);c.setArea("Thủ Đức");c.setSport("Cầu lông");c.setAddress("Test address");c.setOpenHour(6);c.setCloseHour(23);c.setPrice(BigDecimal.valueOf(100000));c.setMinPrice(c.getPrice());c.setActive(true);return courts.saveAndFlush(c);}
 Booking booking(Court c,String state,int hour,long amount){var b=new Booking();b.setCourt(c);b.setCustomer(customer);b.setStatus(state);b.setPlayDate(today);b.setStartHour(hour);b.setAmount(BigDecimal.valueOf(amount));b.setCreatedAt(LocalDateTime.now(AppConstants.ZONE));return bookings.saveAndFlush(b);}
 void fee(Account a,long amount){var c=new FeeCharge();c.ownerId=a.getId();c.kind="MONTHLY";c.periodKey=YearMonth.from(today).toString();c.monthKey=c.periodKey;c.amount=BigDecimal.valueOf(amount);c.status="PAID";c.createdAt=LocalDateTime.now(AppConstants.ZONE);fees.saveAndFlush(c);}
 @BeforeEach void setup(){today=LocalDate.now(AppConstants.ZONE);owner=account("OWNER","MY_OWNER");other=account("OWNER","FOREIGN_OWNER");customer=account("CUSTOMER","TEST_CUSTOMER");admin=account("ADMIN","TEST_ADMIN");mine=court(owner,"MY_COURT");foreign=court(other,"FOREIGN_SECRET_COURT");booking(mine,"COMPLETED",8,180000);booking(mine,"DEPOSIT_SENT",19,200000);booking(foreign,"COMPLETED",8,990000);fee(owner,5000);fee(other,99000);}
 @Test void ownerAggregatesAndQueuesCannotIncludeForeignData(){
  var d=workspace.owner(owner.getEmail(),today,today,null,null,"");
  assertThat(d.todayCount()).isEqualTo(2);assertThat(d.pendingCount()).isEqualTo(1);assertThat(d.slotCount()).isEqualTo(2);assertThat(d.activeCount()).isEqualTo(1);assertThat(d.chart()).hasSize(1);assertThat(d.chart().getFirst().value()).isEqualByComparingTo("180000");assertThat(d.feePaid()).isEqualByComparingTo("5000");
  assertThat(d.pending()).allSatisfy(b->assertThat(b.getCourt().getOwner().getId()).isEqualTo(owner.getId()));
  var filtered=workspace.owner(owner.getEmail(),today,today,mine.getId(),null,"DEPOSIT_SENT");assertThat(filtered.slotCount()).isEqualTo(1);
  assertThatThrownBy(()->workspace.owner(customer.getEmail(),today,today,null,null,"")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
 }
 @Test void adminChartHasSystemScopeButOwnerCannotAccessIt(){
  var chart=workspace.feeChart(admin.getEmail(),YearMonth.from(today).toString(),YearMonth.from(today).toString());assertThat(chart).hasSize(1);assertThat(chart.getFirst().value()).isEqualByComparingTo("104000");
  assertThat(workspace.admin(admin.getEmail()).bookings()).isEqualTo(3);
  assertThatThrownBy(()->workspace.feeChart(owner.getEmail(),"2026-01","2026-11")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  assertThatThrownBy(()->workspace.feeChart(admin.getEmail(),"2026-11","2026-01")).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void everyOwnerPanelIsRenderedWithScopedNavigation()throws Exception{
  for(String view:java.util.List.of("overview","courts","calendar","bookings","revenue")){
   var r=mvc.perform(get("/owner").param("view",view).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk()).andReturn();
   assertThat(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("workspace-nav","MY_COURT").doesNotContain("FOREIGN_SECRET_COURT");
  }
  mvc.perform(get("/owner").param("view","calendar").param("courtId",foreign.getId().toString()).with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  mvc.perform(get("/admin").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
  mvc.perform(get("/admin").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk()).andExpect(model().attributeExists("overview"));
 }
 @Test void depositAlertLinksListEveryReportedDepositWhateverItsPlayDate()throws Exception{
  // The alert counts every DEPOSIT_SENT booking, so its links must list all of them, including past and far-future play dates.
  var past=booking(mine,"DEPOSIT_SENT",9,90000);past.setPlayDate(today.minusDays(45));bookings.saveAndFlush(past);
  var future=booking(mine,"DEPOSIT_SENT",10,90000);future.setPlayDate(today.plusDays(60));bookings.saveAndFlush(future);
  long reported=bookings.countByCourtOwnerIdAndStatus(owner.getId(),"DEPOSIT_SENT");
  String overview=mvc.perform(get("/owner").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  assertThat(overview).contains(reported+" đơn báo đã chuyển khoản");
  var links=java.util.regex.Pattern.compile("<a class=\"deposit-alert\"\\s+href=\"([^\"]+)\"|href=\"([^\"]+)\">Xem tất cả đơn chờ xác nhận").matcher(overview).results().map(m->(m.group(1)!=null?m.group(1):m.group(2)).replace("&amp;","&").replaceFirst("#.*$","")).toList();
  assertThat(links).hasSize(2);
  for(String link:links){
   var uri=org.springframework.web.util.UriComponentsBuilder.fromUriString(link).build();
   var request=get(uri.getPath()).with(user(owner.getEmail()).roles("OWNER"));uri.getQueryParams().forEach((k,v)->request.param(k,v.toArray(String[]::new)));
   String page=mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
   String table=page.substring(page.indexOf("id=\"owner-bookings\""));
   for(var b:bookings.findAll())if(b.getCourt().getOwner().getId().equals(owner.getId())&&"DEPOSIT_SENT".equals(b.getStatus()))assertThat(table).as(link+" lists #"+b.getId()).contains("Đơn #"+b.getId());
  }
 }
 @Test void failedBookingRetainsOnlyStillAvailableHourSelections()throws Exception{
  var r=mvc.perform(post("/bookings").with(user(customer.getEmail()).roles("CUSTOMER")).with(csrf()).param("courtId",mine.getId().toString()).param("date",today.plusDays(1).toString()).param("hours","17","18").param("requestToken","invalid"))
   .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("selectedHours",java.util.List.of(17,18))).andReturn();
  mvc.perform(get("/courts/"+mine.getId()).param("date",today.plusDays(1).toString()).flashAttrs(r.getFlashMap()).with(user(customer.getEmail()).roles("CUSTOMER"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("checked=\"checked\"")));
 }
}
