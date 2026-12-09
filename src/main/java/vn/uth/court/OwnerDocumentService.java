package vn.uth.court;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Verification files of new owners: both sides of the citizen ID card (CCCD) and the business licence.
 * They hold personal data, so they live in their own table and only an admin or the owner can read them.
 */
@Service
public class OwnerDocumentService {
  public static final String ID_FRONT = "ID_FRONT", ID_BACK = "ID_BACK", LICENSE = "BUSINESS_LICENSE";
  /** In display order. */
  public static final Map<String, String> KINDS = kinds();
  static final long MAX_BYTES = 4L * 1024 * 1024;

  public record Summary(String kind, String contentType, String originalName, int sizeBytes, LocalDateTime uploadedAt) {
    public String label() { return KINDS.getOrDefault(kind, kind); }
    public boolean pdf() { return "application/pdf".equals(contentType); }
  }

  /** A file to serve. */
  public record File(String contentType, byte[] content, String downloadName) {
    @Override
    public boolean equals(Object o) {
      return o instanceof File f && java.util.Objects.equals(contentType, f.contentType)
          && java.util.Arrays.equals(content, f.content) && java.util.Objects.equals(downloadName, f.downloadName);
    }

    @Override
    public int hashCode() {
      return 31 * java.util.Objects.hash(contentType, downloadName) + java.util.Arrays.hashCode(content);
    }

    @Override
    public String toString() {
      return "File[" + contentType + ", " + (content == null ? 0 : content.length) + " bytes, " + downloadName + "]";
    }
  }

  private final OwnerDocumentRepository documents;
  private final AccountRepository accounts;

  public OwnerDocumentService(OwnerDocumentRepository documents, AccountRepository accounts) {
    this.documents = documents;
    this.accounts = accounts;
  }

  private static Map<String, String> kinds() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put(ID_FRONT, "CCCD mặt trước");
    m.put(ID_BACK, "CCCD mặt sau");
    m.put(LICENSE, "Giấy phép kinh doanh");
    return java.util.Collections.unmodifiableMap(m);
  }

  /** Checks one upload without saving it; the message names the document. */
  static String validate(String kind, MultipartFile file) {
    String label = KINDS.get(kind);
    if (label == null) throw new IllegalArgumentException("Loại giấy tờ không hợp lệ.");
    if (file == null || file.isEmpty()) throw new IllegalArgumentException("Chưa chọn tệp " + label + ".");
    if (file.getSize() > MAX_BYTES) throw new IllegalArgumentException(label + " vượt quá 4 MB. Hãy chụp lại hoặc nén ảnh.");
    String type = detect(file);
    if (type == null || (!LICENSE.equals(kind) && "application/pdf".equals(type)))
      throw new IllegalArgumentException(LICENSE.equals(kind)
          ? label + " cần là ảnh JPEG, PNG, WEBP hoặc tệp PDF."
          : label + " cần là ảnh chụp JPEG, PNG hoặc WEBP.");
    return type;
  }

  private static String detect(MultipartFile file) {
    byte[] h;
    try (InputStream in = file.getInputStream()) {
      h = in.readNBytes(12);
    } catch (IOException e) {
      throw new IllegalArgumentException("Không đọc được tệp tải lên.");
    }
    if (h.length >= 3 && h[0] == (byte) 0xFF && h[1] == (byte) 0xD8 && h[2] == (byte) 0xFF) return "image/jpeg";
    if (h.length >= 8 && h[0] == (byte) 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "image/png";
    if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "image/webp";
    if (h.length >= 5 && h[0] == '%' && h[1] == 'P' && h[2] == 'D' && h[3] == 'F' && h[4] == '-') return "application/pdf";
    return null;
  }

  /** Validates every file before anything is written, so a bad file never leaves a half-saved set. */
  @Transactional
  public void saveAll(Account owner, Map<String, MultipartFile> files) {
    Map<String, String> types = new LinkedHashMap<>();
    for (String kind : KINDS.keySet()) types.put(kind, validate(kind, files.get(kind)));
    for (var e : types.entrySet()) store(owner.getId(), e.getKey(), e.getValue(), files.get(e.getKey()));
  }

  /** The owner replaces one file while the application is waiting or was rejected. */
  @Transactional
  public void replace(String email, String kind, MultipartFile file) {
    Account owner = accounts.findByEmail(email).filter(Account::isOwner)
        .orElseThrow(() -> new AccessDeniedException("Chỉ chủ sân được nộp giấy tờ."));
    if (!owner.isOwnerApprovalRequired() || "APPROVED".equals(owner.getOwnerApprovalStatus()))
      throw new IllegalArgumentException("Hồ sơ đã được duyệt, không cần nộp lại giấy tờ.");
    store(owner.getId(), kind, validate(kind, file), file);
  }

  private void store(Long ownerId, String kind, String type, MultipartFile file) {
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException e) {
      throw new IllegalArgumentException("Không đọc được tệp tải lên.");
    }
    OwnerDocument d = documents.findByOwnerIdAndKind(ownerId, kind).orElseGet(() -> new OwnerDocument(ownerId, kind));
    d.replace(type, safeName(file.getOriginalFilename()), bytes, LocalDateTime.now(AppConstants.ZONE));
    documents.save(d);
  }

  static String safeName(String name) {
    if (name == null) return null;
    String base = name.replace('\\', '/');
    base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>]", "").trim();
    return base.isEmpty() ? null : base.length() > 120 ? base.substring(base.length() - 120) : base;
  }

  /** Submitted files by kind, in display order (missing kinds absent). */
  @Transactional(readOnly = true)
  public Map<String, Summary> summaries(Long ownerId) {
    Map<String, Summary> found = documents.summaries(ownerId).stream().collect(Collectors.toMap(Summary::kind, Function.identity()));
    Map<String, Summary> ordered = new LinkedHashMap<>();
    for (String kind : KINDS.keySet()) if (found.containsKey(kind)) ordered.put(kind, found.get(kind));
    return ordered;
  }

  @Transactional(readOnly = true)
  public boolean complete(Long ownerId) {
    return summaries(ownerId).keySet().containsAll(KINDS.keySet());
  }

  @Transactional(readOnly = true)
  public List<String> missing(Long ownerId) {
    var have = summaries(ownerId).keySet();
    return KINDS.entrySet().stream().filter(e -> !have.contains(e.getKey())).map(Map.Entry::getValue).toList();
  }

  /** The file, for an admin or the owner it belongs to. */
  @Transactional(readOnly = true)
  public File read(String actorEmail, Long ownerId, String kind) {
    Account actor = accounts.findByEmail(actorEmail).orElseThrow(() -> new AccessDeniedException("Không có quyền xem giấy tờ."));
    boolean admin = actor.isAdmin() && !actor.isLocked();
    if (!admin && !actor.getId().equals(ownerId)) throw new AccessDeniedException("Không có quyền xem giấy tờ.");
    OwnerDocument d = documents.findByOwnerIdAndKind(ownerId, kind).orElseThrow(() -> new NotFoundException("Không tìm thấy giấy tờ."));
    String ext = switch (d.getContentType()) {
      case "application/pdf" -> "pdf";
      case "image/png" -> "png";
      case "image/webp" -> "webp";
      default -> "jpg";
    };
    return new File(d.getContentType(), d.getContent(), "chu-san-" + ownerId + "-" + kind.toLowerCase(java.util.Locale.ROOT) + "." + ext);
  }
}
