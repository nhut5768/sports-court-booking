package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** One verification file of an owner: a side of the citizen ID card or the business licence. */
@Entity
@Table(name = "owner_documents", uniqueConstraints = @UniqueConstraint(columnNames = {"owner_id", "kind"}))
public class OwnerDocument {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  @Column(name = "owner_id", nullable = false, updatable = false) private Long ownerId;
  @Column(nullable = false, length = 20, updatable = false) private String kind;
  @Column(nullable = false, length = 40) private String contentType;
  @Column(length = 120) private String originalName;
  @Column(nullable = false) private int sizeBytes;
  @Lob @Basic(fetch = FetchType.LAZY) @Column(nullable = false, columnDefinition = "LONGBLOB") private byte[] content;
  @Column(nullable = false) private LocalDateTime uploadedAt;

  protected OwnerDocument() {}

  OwnerDocument(Long ownerId, String kind) {
    this.ownerId = ownerId;
    this.kind = kind;
  }

  void replace(String contentType, String originalName, byte[] content, LocalDateTime at) {
    this.contentType = contentType;
    this.originalName = originalName;
    this.content = content;
    this.sizeBytes = content.length;
    this.uploadedAt = at;
  }

  public Long getId() { return id; }
  public Long getOwnerId() { return ownerId; }
  public String getKind() { return kind; }
  public String getContentType() { return contentType; }
  public String getOriginalName() { return originalName; }
  public int getSizeBytes() { return sizeBytes; }
  public byte[] getContent() { return content; }
  public LocalDateTime getUploadedAt() { return uploadedAt; }
  public boolean isPdf() { return "application/pdf".equals(contentType); }
}
