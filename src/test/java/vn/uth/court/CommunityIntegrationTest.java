package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Cộng đồng: đăng bài có ảnh/video, nhãn "Đã chơi tại", thích, bình luận và trả lời, chia sẻ, báo cáo tự ẩn, kiểm duyệt, quyền và xóa tài khoản. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.datasource.url=jdbc:h2:mem:community;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class CommunityIntegrationTest {
 @Autowired MockMvc mvc; @Autowired org.springframework.jdbc.core.JdbcTemplate db;
 @Autowired AccountRepository accounts; @Autowired CourtRepository courts; @Autowired BookingService booking;
 @Autowired BookingRepository bookings; @Autowired NotificationRepository notifications;
 @Autowired CommunityService community; @Autowired AccountPurgeService purge; @Autowired AccountFileCleanup cleanup; @Autowired ImageStorageService storage;
 Account owner,otherOwner,admin,p1,p2,p3,p4;Court court,otherCourt;

 static final byte[] PNG={(byte)0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A,0,0,0,13,1,2,3,4};
 static final byte[] JPG={(byte)0xFF,(byte)0xD8,(byte)0xFF,(byte)0xE0,0,16,'J','F','I','F',0,1};
 static final byte[] MP4={0,0,0,24,'f','t','y','p','i','s','o','m',0,0,2,0,'i','s','o','m','m','p','4','1',0,0,0,8,'f','r','e','e'};

 Account account(String role,String key,String name){
  var a=new Account();a.setName(name);a.setEmail(key+"@community.test");a.setRole(role);a.setPassword("unused");a.setEmailVerified(true);
  a.setPhone("09"+String.format("%08d",accounts.count()+21));TestOwnerTerms.accept(a);return accounts.saveAndFlush(a);
 }
 Court court(Account o,String name){
  var c=new Court();c.setOwner(o);c.setName(name);c.setSport("Cầu lông");c.setArea("Thủ Đức");c.setAddress("12 Võ Văn Ngân");c.setPrice(BigDecimal.valueOf(150000));c.setMinPrice(c.getPrice());c.setOpenHour(6);c.setCloseHour(23);c.setActive(true);
  return courts.saveAndFlush(c);
 }
 RequestPostProcessor as(Account a){return user(a.getEmail()).roles(a.getRole());}
 String page(String url,RequestPostProcessor... auth)throws Exception{
  var request=get(url);for(var a:auth)request.with(a);
  return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
 }
 /** Đơn đã chơi xong hôm qua của khách. */
 Booking played(Account customer,Court c,int hour){
  var b=booking.book(c.getId(),booking.today().plusDays(1),hour,customer);
  b.setPlayDate(booking.today().minusDays(1));b.setStatus("COMPLETED");return bookings.saveAndFlush(b);
 }
 static MockMultipartFile file(String name,String type,byte[] bytes){return new MockMultipartFile("media",name,type,bytes);}
 Long share(Account a,String title,MockMultipartFile... files){
  return community.create(a,new CommunityService.Draft(title,"Nội dung "+title,"Cầu lông",null,null),List.of(files));
 }
 List<String> notes(Account a){return notifications.recentFor(a.getId()).stream().map(n->n.getMessage()+" -> "+n.getLink()).toList();}
 long count(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}

 @BeforeEach void setup(){
  for(String table:List.of("community_reports","community_post_likes","community_comments","community_post_media","community_posts","account_file_cleanup",
    "play_match_messages","play_match_members","blocked_slots","play_matches","assistant_booking_quotes","admin_audit","email_otp","notifications","reviews","bookings","price_rules","court_images","courts","venues","accounts"))db.update("delete from "+table);
  owner=account("OWNER","owner","Chủ Sân");owner.setBankCode("VCB");owner.setBankAccountNo("1234567890");owner.setBankAccountName("QA OWNER");accounts.saveAndFlush(owner);
  otherOwner=account("OWNER","other","Chủ Khác");admin=account("ADMIN","admin","Quản Trị");
  p1=account("CUSTOMER","p1","Trần Thị Bình");p2=account("CUSTOMER","p2","Lê Minh Châu");p3=account("CUSTOMER","p3","Phạm Gia Dũng");p4=account("CUSTOMER","p4","Võ Hải Đăng");
  court=court(owner,"Sân 1");otherCourt=court(otherOwner,"Sân Khác");
 }

 @Test void customerSharesAPlayedMatchWithPhotosAndEveryoneCanReadIt()throws Exception{
  var b=played(p1,court,18);
  // Lời mời chia sẻ trên đơn đã chơi xong.
  assertThat(page("/bookings/"+b.getId(),as(p1))).contains("Chia sẻ lên Cộng đồng").contains("/community/new?booking="+b.getId());
  assertThat(page("/community/new?booking="+b.getId(),as(p1))).contains("Sân 1").contains("selected");
  var location=mvc.perform(multipart("/community").file(file("a.png","image/png",PNG)).file(file("b.jpg","image/jpeg",JPG))
     .param("title","Trận cầu tối qua").param("body","Sân thoáng, đèn sáng.\nSẽ quay lại!").param("sport","Bóng đá").param("booking",b.getId().toString())
     .with(as(p1)).with(csrf()))
   .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  assertThat(location).matches("/community/\\d+");
  long id=Long.parseLong(location.substring("/community/".length()));
  var post=community.get(id,null);
  // Gắn trận thật: môn lấy theo sân, không theo ô chọn môn.
  assertThat(post.sport()).isEqualTo("Cầu lông");assertThat(post.courtId()).isEqualTo(court.getId());assertThat(post.played()).isTrue();
  assertThat(post.media()).hasSize(2).allSatisfy(m->assertThat(m.video()).isFalse());
  // Khách chưa đăng nhập xem được bảng tin, trang bài (có ảnh xem trước khi chia sẻ) và ảnh.
  assertThat(page("/community")).contains("Trận cầu tối qua").contains("Đã chơi tại Sân 1").contains("Đặt sân này").contains("Đăng nhập để đăng bài");
  var detail=page("/community/"+id);
  assertThat(detail).contains("Trận cầu tối qua").contains("Sẽ quay lại!").contains("og:image").contains("/media/posts/"+id+"/")
    .contains("facebook.com/sharer").contains("zalo.me/share").contains("Đăng nhập</a> để thích");
  mvc.perform(get(post.media().get(0).url())).andExpect(status().isOk()).andExpect(content().contentType("image/png"))
    .andExpect(header().string("X-Content-Type-Options","nosniff"));
  mvc.perform(get("/media/posts/"+id+"/"+UUID.randomUUID()+".png")).andExpect(status().isNotFound());
  // Lọc theo môn.
  assertThat(mvc.perform(get("/community").param("sport","Tennis")).andReturn().getResponse().getContentAsString()).doesNotContain("Trận cầu tối qua");
  assertThat(mvc.perform(get("/community").param("sport","Cầu lông")).andReturn().getResponse().getContentAsString()).contains("Trận cầu tối qua");
 }

 @Test void onlyYourOwnPlayedMatchOrYourOwnCourtCanBeAttached()throws Exception{
  var other=played(p2,court,18);
  assertThatThrownBy(()->community.create(p1,new CommunityService.Draft("Tiêu đề","Nội dung","Cầu lông",other.getId(),null),List.of()))
    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("đơn đã chơi xong của chính bạn");
  var notPlayed=booking.book(court.getId(),booking.today().plusDays(2),9,p1);
  assertThatThrownBy(()->community.create(p1,new CommunityService.Draft("Tiêu đề","Nội dung","Cầu lông",notPlayed.getId(),null),List.of()))
    .isInstanceOf(IllegalArgumentException.class);
  // Chủ sân gắn được sân của mình, không gắn được sân người khác; khách không gắn sân trực tiếp.
  Long mine=community.create(owner,new CommunityService.Draft("Sân mới lót thảm","Mời mọi người ghé","",null,court.getId()),List.of());
  assertThat(community.get(mine,null).courtId()).isEqualTo(court.getId());assertThat(community.get(mine,null).ownerPost()).isTrue();
  assertThat(community.get(mine,null).played()).isFalse();
  assertThatThrownBy(()->community.create(owner,new CommunityService.Draft("Tiêu đề","Nội dung","",null,otherCourt.getId()),List.of()))
    .isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->community.create(p1,new CommunityService.Draft("Tiêu đề","Nội dung","",null,court.getId()),List.of()))
    .isInstanceOf(IllegalArgumentException.class);
  // Lỗi khi đăng qua form: quay lại form, giữ chữ đã gõ.
  mvc.perform(multipart("/community").param("title","Giữ lại tiêu đề").param("body","").param("sport","Cầu lông").with(as(p1)).with(csrf()))
    .andExpect(redirectedUrl("/community/new")).andExpect(flash().attribute("draftTitle","Giữ lại tiêu đề"))
    .andExpect(flash().attribute("error","Phần giới thiệu không được để trống."));
  assertThat(count("select count(*) from community_posts where author_id=?",p1.getId())).isZero();
 }

 @Test void mediaRulesAcceptOneShortVideoOrFourPhotos()throws Exception{
  Long video=share(p1,"Pha cầu đẹp",file("clip.mp4","video/mp4",MP4));
  var media=community.get(video,null).media();
  assertThat(media).singleElement().satisfies(m->{assertThat(m.video()).isTrue();assertThat(m.contentType()).isEqualTo("video/mp4");assertThat(m.storedName()).endsWith(".mp4");});
  // Video tua được (Range).
  mvc.perform(get(media.get(0).url()).header("Range","bytes=0-7")).andExpect(status().isPartialContent()).andExpect(content().contentType("video/mp4"));
  assertThat(page("/community")).contains("data-feed-video");
  assertThatThrownBy(()->share(p1,"Ảnh và video",file("clip.mp4","video/mp4",MP4),file("a.png","image/png",PNG)))
    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("không kèm cả hai");
  assertThatThrownBy(()->share(p1,"Năm ảnh",file("1.png","image/png",PNG),file("2.png","image/png",PNG),file("3.png","image/png",PNG),file("4.png","image/png",PNG),file("5.png","image/png",PNG)))
    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tối đa 4 ảnh");
  assertThatThrownBy(()->share(p1,"Tệp lạ",file("virus.png","image/png","<script>".getBytes())))
    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Chỉ nhận ảnh");
  var big=new byte[(int)ImageStorageService.MAX_VIDEO_BYTES+1];System.arraycopy(MP4,0,big,0,MP4.length);
  assertThatThrownBy(()->share(p1,"Video dài",file("long.mp4","video/mp4",big)))
    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("20 MB");
  Long four=share(p1,"Bốn ảnh",file("1.png","image/png",PNG),file("2.jpg","image/jpeg",JPG),file("3.png","image/png",PNG),file("4.png","image/png",PNG));
  assertThat(community.get(four,null).media()).hasSize(4);
  assertThat(count("select count(*) from community_posts where author_id=?",p1.getId())).isEqualTo(2);
 }

 @Test void likesToggleWithoutReloadAndNotifyTheAuthor()throws Exception{
  Long id=share(p1,"Mẹo cho người mới");
  // Chưa đăng nhập: không thích được, bị đưa sang đăng nhập.
  mvc.perform(post("/community/"+id+"/like").with(csrf()).accept(MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/login"));
  mvc.perform(post("/community/"+id+"/like").with(csrf()).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
  mvc.perform(post("/community/"+id+"/like").with(as(p2))).andExpect(status().isForbidden());
  mvc.perform(post("/community/"+id+"/like").with(as(p2)).with(csrf()).accept("application/json"))
    .andExpect(status().isOk()).andExpect(jsonPath("$.liked").value(true)).andExpect(jsonPath("$.likes").value(1));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).isEqualTo("Lê Minh Châu đã thích bài \"Mẹo cho người mới\". -> /community/"+id));
  assertThat(community.get(id,p2).liked()).isTrue();assertThat(community.get(id,p3).liked()).isFalse();
  // Bấm lại là bỏ thích; không có JavaScript thì quay về trang bài.
  mvc.perform(post("/community/"+id+"/like").with(as(p2)).with(csrf())).andExpect(status().isSeeOther()).andExpect(redirectedUrl("/community/"+id));
  assertThat(community.get(id,null).likes()).isZero();
  // Tự thích bài mình: không tự báo cho mình; quản trị viên không thích bài.
  community.toggleLike(id,p1);
  assertThat(notes(p1)).hasSize(1);
  assertThatThrownBy(()->community.toggleLike(id,admin)).isInstanceOf(AccessDeniedException.class);
  // Mốc 10 lượt thích.
  for(int i=0;i<9;i++)community.toggleLike(id,account("CUSTOMER","fan"+i,"Fan "+i));
  assertThat(community.get(id,null).likes()).isEqualTo(10);
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).startsWith("Bài \"Mẹo cho người mới\" đã có 10 lượt thích."));
  // Nổi bật tuần.
  Long quiet=share(p2,"Bài ít thích");
  assertThat(community.feed("hot","",null,0).posts()).extracting(CommunityService.Post::id).startsWith(id,quiet);
  assertThat(community.weekTop("",null)).extracting(CommunityService.Post::id).containsExactly(id);
  assertThat(page("/community")).contains("Nổi bật tuần này");
 }

 @Test void commentsHaveOneLevelOfRepliesAndNotifyThePeopleInvolved()throws Exception{
  Long id=share(p1,"Review sân");
  var location=mvc.perform(post("/community/"+id+"/comments").param("body","Sân này đèn hơi tối").with(as(p2)).with(csrf()))
    .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
  assertThat(location).matches("/community/"+id+"#comment-\\d+");
  long c2=Long.parseLong(location.substring(location.indexOf("#comment-")+9));
  assertThat(notes(p1)).anySatisfy(n->assertThat(n).isEqualTo("Lê Minh Châu bình luận bài \"Review sân\": Sân này đèn hơi tối -> /community/"+id+"#comment-"+c2));
  long r3=community.comment(id,c2,"Mình thấy vẫn ổn",p3);
  assertThat(notes(p2)).anySatisfy(n->assertThat(n).startsWith("Phạm Gia Dũng trả lời bình luận của bạn: Mình thấy vẫn ổn"));
  // Trả lời một câu trả lời: vẫn nằm dưới bình luận gốc.
  long r4=community.comment(id,r3,"Đồng ý",p4);
  var thread=community.comments(id);
  assertThat(thread).singleElement().satisfies(c->{assertThat(c.id()).isEqualTo(c2);assertThat(c.replies()).extracting(CommunityService.Comment::id).containsExactly(r3,r4);});
  assertThat(community.get(id,null).comments()).isEqualTo(3);
  var detail=page("/community/"+id,as(p2));
  assertThat(detail).contains("Sân này đèn hơi tối").contains("Mình thấy vẫn ổn").contains("comment-"+r4).contains("Trả lời");
  // Bình luận trống hoặc quá dài bị từ chối.
  assertThatThrownBy(()->community.comment(id,null,"   ",p2)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->community.comment(id,null,"x".repeat(501),p2)).isInstanceOf(IllegalArgumentException.class);
  // Người khác không xóa được; người đăng bài xóa bình luận kèm các câu trả lời.
  assertThatThrownBy(()->community.deleteComment(c2,p4)).isInstanceOf(AccessDeniedException.class);
  mvc.perform(post("/community/comments/"+c2+"/delete").with(as(p1)).with(csrf())).andExpect(redirectedUrl("/community/"+id+"#comments"));
  assertThat(community.comments(id)).isEmpty();assertThat(count("select count(*) from community_comments where post_id=?",id)).isZero();
 }

 @Test void threeReportsHideAPostUntilAnAdminRestoresIt()throws Exception{
  Long id=share(p1,"Bài quảng cáo");
  assertThatThrownBy(()->community.reportPost(id,p1)).isInstanceOf(IllegalArgumentException.class);
  mvc.perform(post("/community/"+id+"/report").with(as(p2)).with(csrf())).andExpect(redirectedUrl("/community/"+id));
  assertThat(community.reportPost(id,p2)).isFalse(); // báo cáo trùng không tính
  community.reportPost(id,p3);
  assertThat(community.get(id,null).visible()).isTrue();
  community.reportPost(id,p4);
  // Đã ẩn: không còn trên bảng tin, người khác không mở được, người đăng vẫn thấy nhãn "Đang ẩn".
  assertThat(page("/community")).doesNotContain("Bài quảng cáo");
  mvc.perform(get("/community/"+id)).andExpect(status().isNotFound());
  assertThat(page("/community/"+id,as(p1))).contains("Đang ẩn");
  assertThatThrownBy(()->community.toggleLike(id,p1)).isInstanceOf(IllegalArgumentException.class);
  // Trang kiểm duyệt chỉ cho quản trị viên.
  mvc.perform(get("/admin/community").with(as(p1))).andExpect(status().isForbidden());
  assertThat(page("/admin/community",as(admin))).contains("Bài quảng cáo").contains("Cho hiện lại");
  mvc.perform(post("/admin/community/post/"+id).param("action","show").with(as(admin)).with(csrf())).andExpect(redirectedUrl("/admin/community"));
  assertThat(community.get(id,null).visible()).isTrue();
  assertThat(count("select count(*) from community_reports where post_id=?",id)).isZero();
  // Bình luận cũng tự ẩn sau 3 báo cáo.
  long c=community.comment(id,null,"Bình luận spam",p2);
  for(var a:List.of(p1,p3,p4))community.reportComment(c,a);
  assertThat(community.comments(id)).isEmpty();
  assertThat(page("/admin/community",as(admin))).contains("Bình luận spam");
 }

 @Test void whoCanPostDeleteAndHowMuch()throws Exception{
  // Khách đang bắt buộc xác thực email mà chưa xác thực thì chỉ xem; khách cũ (không bắt buộc) đăng bình thường.
  p4.setEmailVerified(false);p4.setEmailVerificationRequired(true);accounts.saveAndFlush(p4);
  var legacy=accounts.findById(p3.getId()).orElseThrow();legacy.setEmailVerified(false);accounts.saveAndFlush(legacy);
  assertThat(community.canPost(legacy)).isTrue();
  assertThat(community.canPost(p4)).isFalse();
  // Bộ lọc tài khoản sẵn có đưa họ sang trang xác thực email trước.
  mvc.perform(get("/community/new").with(as(p4))).andExpect(redirectedUrl("/email/verify"));
  mvc.perform(multipart("/community").param("title","Tiêu đề").param("body","Nội dung").param("sport","Cầu lông").with(as(p4)).with(csrf()))
    .andExpect(redirectedUrl("/email/verify"));
  assertThat(count("select count(*) from community_posts where author_id=?",p4.getId())).isZero();
  assertThatThrownBy(()->share(admin,"Quản trị đăng bài")).isInstanceOf(AccessDeniedException.class);
  mvc.perform(get("/community/new").accept(MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/login"));
  // Tối đa 5 bài mỗi 24 giờ.
  for(int i=1;i<=5;i++)share(p2,"Bài "+i);
  assertThatThrownBy(()->share(p2,"Bài 6")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tối đa 5 bài");
  // Tiêu đề quá dài bị từ chối.
  assertThatThrownBy(()->share(p3,"x".repeat(101))).isInstanceOf(IllegalArgumentException.class);
  // Chỉ người đăng hoặc quản trị viên xóa bài; ảnh được đưa vào hàng dọn tệp.
  Long id=share(p3,"Bài có ảnh",file("a.png","image/png",PNG));
  community.comment(id,null,"Đẹp quá",p2);community.toggleLike(id,p2);community.reportPost(id,p2);
  mvc.perform(post("/community/"+id+"/delete").with(as(p2)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/community/"+id+"/delete").with(as(p3)).with(csrf())).andExpect(redirectedUrl("/community"));
  assertThat(count("select count(*) from community_posts where id=?",id)).isZero();
  assertThat(count("select count(*) from community_post_likes where post_id=?",id)+count("select count(*) from community_comments where post_id=?",id)
    +count("select count(*) from community_reports where post_id=?",id)+count("select count(*) from community_post_media where post_id=?",id)).isZero();
  var name=db.queryForObject("select object_key from account_file_cleanup where object_key like ?",String.class,"posts/"+id+"/%").split("/")[2];
  cleanup.clean();
  assertThatThrownBy(()->storage.resolvePostMedia(id,name)).isInstanceOf(NotFoundException.class);
  assertThat(count("select count(*) from account_file_cleanup")).isZero();
  Long other=share(p1,"Bài của Bình");
  community.deletePost(other,admin);
  assertThat(count("select count(*) from community_posts where id=?",other)).isZero();
 }

 @Test void ownerWorkspaceMenuLinksToCommunity()throws Exception{
  String workspace=page("/owner",as(owner));
  assertThat(workspace).contains("aria-label=\"Sân và kèo\"").contains("href=\"/community\" title=\"Cộng đồng\"");
 }

 @Test void deletingAnAccountRemovesItsPostsCommentsLikesAndReports(){
  Long mine=share(p3,"Bài của Dũng",file("a.png","image/png",PNG));
  Long theirs=share(p1,"Bài của Bình");
  long onMine=community.comment(mine,null,"Bình luận trên bài Dũng",p2);
  long byP3=community.comment(theirs,null,"Dũng bình luận",p3);
  long replyToP3=community.comment(theirs,byP3,"Trả lời Dũng",p2);
  long kept=community.comment(theirs,null,"Bình luận giữ lại",p2);
  community.toggleLike(theirs,p3);community.toggleLike(mine,p2);
  community.reportPost(theirs,p3);community.reportComment(kept,p3);
  var preview=purge.preview(p3.getId());
  assertThat(preview.get("community_posts")).isEqualTo(1);
  assertThat(preview.get("community_comments")).isEqualTo(3); // bình luận của Dũng, bình luận trên bài Dũng, câu trả lời Dũng
  purge.delete(accounts.findById(p3.getId()).orElseThrow(),admin.getId());
  assertThat(count("select count(*) from community_posts where author_id=?",p3.getId())).isZero();
  assertThat(count("select count(*) from community_comments where id in (?,?,?)",onMine,byP3,replyToP3)).isZero();
  assertThat(count("select count(*) from community_comments where id=?",kept)).isEqualTo(1);
  assertThat(count("select count(*) from community_post_likes")).isZero();
  assertThat(count("select count(*) from community_reports")).isZero();
  assertThat(community.get(theirs,null).comments()).isEqualTo(1);
  cleanup.clean();
  assertThat(count("select count(*) from account_file_cleanup")).isZero();
 }
}
