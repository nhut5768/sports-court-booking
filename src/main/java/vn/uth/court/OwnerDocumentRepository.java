package vn.uth.court;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OwnerDocumentRepository extends JpaRepository<OwnerDocument, Long> {
  Optional<OwnerDocument> findByOwnerIdAndKind(Long ownerId, String kind);

  /** What the owner has submitted, without loading file contents. */
  @Query("select new vn.uth.court.OwnerDocumentService$Summary(d.kind,d.contentType,d.originalName,d.sizeBytes,d.uploadedAt) from OwnerDocument d where d.ownerId=:owner")
  List<OwnerDocumentService.Summary> summaries(@Param("owner") Long ownerId);
}
