package vn.uth.court;

/** Dedicated H2 fixtures for human-chat/SSE browser acceptance; no provider configuration. */
public class ChatNotificationPreview {
 public static void main(String[] args){
  var app=new org.springframework.boot.SpringApplication(CourtApplication.class);
  app.setAdditionalProfiles("demo");app.setDefaultProperties(java.util.Map.of("app.demo.seed","false","app.hold-job.enabled","false","spring.datasource.url","jdbc:h2:mem:chat-notification-qa;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","server.address","127.0.0.1","server.port","18095"));
  var ctx=app.run(args);var accounts=ctx.getBean(AccountRepository.class);var encoder=ctx.getBean(org.springframework.security.crypto.password.PasswordEncoder.class);
  for(String kind:java.util.List.of("owner","customer","outsider")){
   var a=new Account();a.setName("QA "+kind);a.setEmail("qa-"+kind+"@messages.invalid");a.setPassword(encoder.encode("LocalMessages123!"));a.setRole(kind.equals("owner")?"OWNER":"CUSTOMER");a.setEmailVerified(true);a.setPhone("090000000"+(java.util.List.of("owner","customer","outsider").indexOf(kind)+1));if(a.isOwner())TestOwnerTerms.accept(a);accounts.saveAndFlush(a);
   if(a.isOwner()){var c=new Court();c.setOwner(a);c.setName("Sân QA nhắn tin");c.setSport("Cầu lông");c.setArea("Bình Thạnh");c.setAddress("Dữ liệu QA H2");c.setPrice(java.math.BigDecimal.valueOf(100000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);ctx.getBean(CourtRepository.class).saveAndFlush(c);}
  }
  System.out.println("HUMAN_CHAT_QA_READY http://127.0.0.1:18095; H2 isolated; no production or AI calls");
 }
}
