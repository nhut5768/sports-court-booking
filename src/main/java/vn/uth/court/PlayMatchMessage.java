package vn.uth.court;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Group chat line of a match, visible only to the host and accepted players. */
@Entity
@Table(name = "play_match_messages")
public class PlayMatchMessage {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "match_id") private PlayMatch match;
  @ManyToOne(optional = false, fetch = FetchType.EAGER) private Account sender;
  @Column(nullable = false, length = 1000) private String content;
  @Column(nullable = false) private LocalDateTime sentAt;

  public Long getId() { return id; }
  public PlayMatch getMatch() { return match; }
  public void setMatch(PlayMatch v) { match = v; }
  public Account getSender() { return sender; }
  public void setSender(Account v) { sender = v; }
  public String getContent() { return content; }
  public void setContent(String v) { content = v; }
  public LocalDateTime getSentAt() { return sentAt; }
  public void setSentAt(LocalDateTime v) { sentAt = v; }
}
