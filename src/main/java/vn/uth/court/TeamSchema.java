package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/*
 * Bảng của ghép đội, lấp sân bị hủy và độ uy tín. Các dịch vụ đọc/ghi bằng SQL; các lớp này khai báo cùng cấu trúc với
 * V37__ghep_doi_lap_san_uy_tin.sql để Hibernate kiểm tra (validate) trên MySQL và tạo bảng giống hệt khi chạy H2 (demo, kiểm thử).
 */

@Entity
@Table(name = "slot_watches", uniqueConstraints = @UniqueConstraint(name = "uk_slot_watch", columnNames = {"account_id", "court_id", "play_date", "start_hour"}),
    indexes = @Index(name = "ix_slot_watch_slot", columnList = "court_id,play_date,start_hour"))
class SlotWatchRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "account_id", nullable = false) Account account;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "court_id", nullable = false) Court court;
  @Column(nullable = false) LocalDate playDate;
  @Column(nullable = false) int startHour;
  @Column(nullable = false) LocalDateTime createdAt;
  LocalDateTime notifiedAt;
}

@Entity
@Table(name = "freed_slots", indexes = @Index(name = "ix_freed_slot_time", columnList = "freed_at"))
class FreedSlotRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  /** Tham chiếu logic, không có khóa ngoại: đây chỉ là nhật ký, xóa sân không bị chặn bởi bảng này. */
  @Column(name = "court_id", nullable = false) Long courtId;
  @Column(nullable = false) LocalDate playDate;
  @Column(nullable = false) int startHour;
  @Column(nullable = false) LocalDateTime freedAt;
  @Column(nullable = false) int notified;
}

@Entity
@Table(name = "player_profiles", uniqueConstraints = @UniqueConstraint(name = "uk_player_profile_account", columnNames = "account_id"))
class PlayerProfileRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @OneToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "account_id", nullable = false) Account account;
  @Column(nullable = false, length = 200) String sports;
  @Column(nullable = false, length = 20) String level;
  @Column(length = 60) String area;
  @Column(nullable = false, length = 60) String times;
  @Column(length = 300) String bio;
  @Column(nullable = false) boolean openToMatch;
  @Column(nullable = false) boolean slotAlerts;
  @Column(nullable = false) LocalDateTime updatedAt;
}

@Entity
@Table(name = "team_requests", indexes = @Index(name = "ix_team_request_open", columnList = "status,sport,play_date"))
class TeamRequestRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "author_id", nullable = false) Account author;
  @Column(nullable = false, length = 10) String kind;
  @Column(nullable = false, length = 40) String sport;
  @Column(nullable = false, length = 20) String level;
  @Column(length = 60) String area;
  @Column(nullable = false) LocalDate playDate;
  @Column(nullable = false, length = 20) String timeSlot;
  @Column(nullable = false) int players;
  @Column(length = 300) String note;
  @Column(nullable = false, length = 10) String status;
  @Column(nullable = false) LocalDateTime createdAt;
}

@Entity
@Table(name = "team_invites", uniqueConstraints = @UniqueConstraint(name = "uk_team_invite", columnNames = {"request_id", "from_id", "to_id"}))
class TeamInviteRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "request_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE) TeamRequestRow request;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "from_id", nullable = false) Account from;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "to_id", nullable = false) Account to;
  @Column(nullable = false, length = 10) String status;
  @Column(length = 200) String message;
  @Column(name = "team_players") Integer teamPlayers;
  @Column(nullable = false) LocalDateTime createdAt;
  LocalDateTime decidedAt;
}

@Entity
@Table(name = "player_ratings", uniqueConstraints = {
    @UniqueConstraint(name = "uk_player_rating_match", columnNames = {"match_id", "rater_id", "rated_id"}),
    @UniqueConstraint(name = "uk_player_rating_invite", columnNames = {"invite_id", "rater_id", "rated_id"})},
    indexes = @Index(name = "ix_player_rating_rated", columnList = "rated_id"))
class PlayerRatingRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "rater_id", nullable = false) Account rater;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "rated_id", nullable = false) Account rated;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "match_id") PlayMatch match;
  @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "invite_id")
  @OnDelete(action = OnDeleteAction.CASCADE) TeamInviteRow invite;
  @Column(nullable = false) boolean positive;
  @Column(nullable = false) LocalDateTime createdAt;
}

/** Tin nhắn trong nhóm ghép đội (V39__nhom_ghep_doi_chat_dat_san.sql). */
@Entity
@Table(name = "team_messages", indexes = @Index(name = "ix_team_message", columnList = "request_id,id"))
class TeamMessageRow {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "request_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE) TeamRequestRow request;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "sender_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE) Account sender;
  @Column(nullable = false, length = 1000) String content;
  @Column(nullable = false) LocalDateTime createdAt;
}
