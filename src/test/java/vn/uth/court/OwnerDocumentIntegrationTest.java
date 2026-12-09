package vn.uth.court;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:ownerdocuments;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class OwnerDocumentIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired AccountRepository accounts;
  @Autowired AdminAuditRepository audit;
  @Autowired AdminControlRepository control;
  @Autowired FeeEventRepository feeEvents;
  @Autowired FeeChargeItemRepository feeItems;
  @Autowired FeeChargeRepository feeCharges;
  @Autowired OwnerDocumentRepository documentRows;
  @Autowired OwnerDocumentService documents;
  @Autowired OwnerApprovalService approval;
  Account admin, owner, other;

  Account account(String email, String role) {
    var a = new Account(); a.setName(role + " " + email); a.setEmail(email); a.setRole(role); a.setPassword("unused");
    TestOwnerTerms.accept(a); return accounts.saveAndFlush(a);
  }

  @BeforeEach void setup() {
    feeEvents.deleteAll(); feeItems.deleteAll(); feeCharges.deleteAll(); audit.deleteAll(); documentRows.deleteAll(); accounts.deleteAll();
    if (!control.existsById(1L)) control.saveAndFlush(new AdminControl(1L));
    admin = account("admin-docs@test.vn", "ADMIN");
    owner = new Account(); owner.setName("Chủ sân mới"); owner.setEmail("owner-docs@test.vn"); owner.setRole("OWNER"); owner.setPassword("unused");
    TestOwnerTerms.accept(owner); owner.setOwnerApprovalRequired(true); owner.setOwnerApprovalStatus("PENDING"); owner.setEmailVerified(true);
    owner = accounts.saveAndFlush(owner);
    other = account("other-owner-docs@test.vn", "OWNER");
  }

  org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder signup(MockMultipartFile... files) {
    var r = multipart("/register/owner");
    for (var f : files) r.file(f);
    return r.param("name", "Đăng ký mới").param("email", "signup-docs@test.vn").param("phone", "0907766554")
        .param("password", "TestPassword123").param("ownerTermsAccepted", "true").param("ownerTermsVersion", OwnerTerms.VERSION);
  }

  @Test void registrationNeedsBothIdSidesAndTheLicence() throws Exception {
    mvc.perform(signup(TestOwnerDocuments.front(), TestOwnerDocuments.back()).with(csrf()))
        .andExpect(status().isOk()).andExpect(model().attributeHasErrors("form"))
        .andExpect(content().string(containsString("Chưa chọn tệp Giấy phép kinh doanh")));
    var pdfAsId = new MockMultipartFile("idFront", "cccd.pdf", "application/pdf", TestOwnerDocuments.PDF);
    mvc.perform(signup(pdfAsId, TestOwnerDocuments.back(), TestOwnerDocuments.license()).with(csrf()))
        .andExpect(status().isOk()).andExpect(content().string(containsString("CCCD mặt trước cần là ảnh chụp")));
    var fakeImage = new MockMultipartFile("idBack", "cccd.png", "image/png", "<script>".getBytes());
    mvc.perform(signup(TestOwnerDocuments.front(), fakeImage, TestOwnerDocuments.license()).with(csrf()))
        .andExpect(status().isOk()).andExpect(model().attributeHasErrors("form"));
    assertThat(accounts.findByEmail("signup-docs@test.vn")).isEmpty();

    mvc.perform(signup(TestOwnerDocuments.front(), TestOwnerDocuments.back(), TestOwnerDocuments.license()).with(csrf()))
        .andExpect(redirectedUrl("/login?owner_registered"));
    var created = accounts.findByEmail("signup-docs@test.vn").orElseThrow();
    assertThat(documents.summaries(created.getId())).containsOnlyKeys(OwnerDocumentService.KINDS.keySet());
    assertThat(documents.summaries(created.getId()).get(OwnerDocumentService.LICENSE).originalName()).isEqualTo("giay-phep.pdf");
  }

  @Test void onlyAdminsAndTheOwnerCanOpenTheFiles() throws Exception {
    documents.saveAll(owner, TestOwnerDocuments.files());
    String path = "/admin/owners/" + owner.getId() + "/documents/ID_FRONT";
    mvc.perform(get(path).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk())
        .andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control", "private, no-store"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(content().bytes(TestOwnerDocuments.PNG));
    mvc.perform(get("/admin/owners/" + owner.getId() + "/documents/BUSINESS_LICENSE").with(user(admin.getEmail()).roles("ADMIN")))
        .andExpect(content().contentType("application/pdf")).andExpect(header().string("Content-Security-Policy", containsString("sandbox")));
    mvc.perform(get("/owner/application/documents/ID_BACK").with(user(owner.getEmail()).roles("OWNER"))).andExpect(status().isOk());
    assertThatThrownBy(() -> documents.read(other.getEmail(), owner.getId(), OwnerDocumentService.ID_FRONT))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    mvc.perform(get(path).with(user(other.getEmail()).roles("OWNER"))).andExpect(status().isForbidden());
    mvc.perform(get(path)).andExpect(r -> assertThat(r.getResponse().getStatus()).isIn(302, 401));
  }

  @Test void adminCannotApproveUntilEveryFileIsIn() throws Exception {
    documents.replace(owner.getEmail(), OwnerDocumentService.ID_FRONT, TestOwnerDocuments.front());
    assertThatThrownBy(() -> approval.decide(admin.getEmail(), owner.getId(), "APPROVED", ""))
        .hasMessageContaining("CCCD mặt sau").hasMessageContaining("Giấy phép kinh doanh");
    mvc.perform(get("/admin/owners/" + owner.getId()).with(user(admin.getEmail()).roles("ADMIN")))
        .andExpect(content().string(containsString("Chủ sân chưa nộp đủ giấy tờ")));
    documents.replace(owner.getEmail(), OwnerDocumentService.ID_BACK, TestOwnerDocuments.back());
    documents.replace(owner.getEmail(), OwnerDocumentService.LICENSE, TestOwnerDocuments.license());
    approval.decide(admin.getEmail(), owner.getId(), "APPROVED", "");
    assertThat(accounts.findById(owner.getId()).orElseThrow().getOwnerApprovalStatus()).isEqualTo("APPROVED");
    assertThatThrownBy(() -> documents.replace(owner.getEmail(), OwnerDocumentService.ID_FRONT, TestOwnerDocuments.front()))
        .hasMessageContaining("đã được duyệt");
  }

  @Test void rejectedOwnerFixesAFileAndResubmits() throws Exception {
    documents.saveAll(owner, TestOwnerDocuments.files());
    approval.decide(admin.getEmail(), owner.getId(), "REJECTED", "Ảnh CCCD mặt sau bị mờ");
    var session = user(owner.getEmail()).roles("OWNER");
    mvc.perform(get("/owner/application").with(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Ảnh CCCD mặt sau bị mờ")))
        .andExpect(content().string(containsString("Gửi lại hồ sơ")));
    mvc.perform(multipart("/owner/application/documents").file(new MockMultipartFile("file", "moi.png", "image/png", TestOwnerDocuments.PNG))
        .param("kind", "ID_BACK").with(session).with(csrf()))
        .andExpect(redirectedUrl("/owner/application")).andExpect(flash().attribute("success", "Đã cập nhật CCCD mặt sau."));
    assertThat(documents.summaries(owner.getId()).get("ID_BACK").originalName()).isEqualTo("moi.png");
    mvc.perform(post("/owner/application/resubmit").with(session).with(csrf())).andExpect(redirectedUrl("/owner/application"));
    var saved = accounts.findById(owner.getId()).orElseThrow();
    assertThat(saved.getOwnerApprovalStatus()).isEqualTo("PENDING");
    assertThat(saved.getOwnerReviewedBy()).isNull();
    assertThat(approval.list(admin.getEmail(), "PENDING", 0).getContent()).extracting(OwnerApprovalService.Profile::id).contains(owner.getId());
  }

  @Test void legacyOwnersAreNotAskedForFiles() {
    assertThat(other.isOwnerApprovalRequired()).isFalse();
    assertThat(approval.detail(admin.getEmail(), other.getId()).documentsRequired()).isFalse();
    assertThatThrownBy(() -> documents.replace(other.getEmail(), OwnerDocumentService.ID_FRONT, TestOwnerDocuments.front()))
        .hasMessageContaining("không cần nộp lại");
  }

  @Test void fileNamesAreCleaned() {
    assertThat(OwnerDocumentService.safeName("C:\\Users\\a\\cccd \"x\".png")).isEqualTo("cccd x.png");
    assertThat(OwnerDocumentService.safeName("  ")).isNull();
    assertThat(OwnerDocumentService.safeName(null)).isNull();
  }
}
