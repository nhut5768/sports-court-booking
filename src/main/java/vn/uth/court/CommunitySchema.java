package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/*
 * Bảng của Cộng đồng Sân Nhà. CommunityService đọc/ghi bằng SQL; các lớp này khai báo cùng cấu trúc với
 * V36__community.sql để Hibernate kiểm tra (validate) trên MySQL và tạo bảng giống hệt khi chạy H2 (demo, kiểm thử),
 * kể cả xóa dây chuyền: xóa bài thì xóa ảnh, lượt thích, bình luận, báo cáo; xóa bình luận thì xóa các câu trả lời.
 */

@Entity
@Table(name = "community_posts")
class CommunityPostRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "author_id", nullable = false) Account author;
  @Column(nullable = false, length = 100) String title;
  @Column(nullable = false, length = 1000) String body;
  @Column(nullable = false, length = 40) String sport;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "court_id") Court court;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "played_booking_id") Booking playedBooking;
  @Column(nullable = false, length = 10) String status;
  @Column(length = 20) String hiddenReason;
  @Column(nullable = false) LocalDateTime createdAt;
}

@Entity
@Table(name = "community_post_media", uniqueConstraints = @UniqueConstraint(name = "uq_community_media_name", columnNames = "stored_name"))
class CommunityPostMediaRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "post_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE) CommunityPostRow post;
  @Column(nullable = false, length = 80) String storedName;
  @Column(nullable = false, length = 40) String contentType;
  @Column(nullable = false) boolean video;
  @Column(nullable = false) int sortOrder;
}

@Entity
@Table(name = "community_post_likes", uniqueConstraints = @UniqueConstraint(name = "uq_community_like", columnNames = {"post_id", "account_id"}))
class CommunityPostLikeRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "post_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE) CommunityPostRow post;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "account_id", nullable = false) Account account;
  @Column(nullable = false) LocalDateTime createdAt;
}

@Entity
@Table(name = "community_comments")
class CommunityCommentRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "post_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE) CommunityPostRow post;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "parent_id")
  @OnDelete(action = OnDeleteAction.CASCADE) CommunityCommentRow parent;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "author_id", nullable = false) Account author;
  @Column(nullable = false, length = 500) String body;
  @Column(nullable = false, length = 10) String status;
  @Column(nullable = false) LocalDateTime createdAt;
}

@Entity
@Table(name = "community_reports", uniqueConstraints = {
    @UniqueConstraint(name = "uq_community_report_post", columnNames = {"post_id", "reporter_id"}),
    @UniqueConstraint(name = "uq_community_report_comment", columnNames = {"comment_id", "reporter_id"})})
class CommunityReportRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "post_id")
  @OnDelete(action = OnDeleteAction.CASCADE) CommunityPostRow post;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "comment_id")
  @OnDelete(action = OnDeleteAction.CASCADE) CommunityCommentRow comment;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "reporter_id", nullable = false) Account reporter;
  @Column(nullable = false) LocalDateTime createdAt;
}
