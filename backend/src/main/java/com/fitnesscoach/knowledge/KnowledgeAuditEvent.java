package com.fitnesscoach.knowledge;

import com.fitnesscoach.user.User;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity
@Table(
    name = "knowledge_audit_events",
    indexes = @Index(name = "idx_knowledge_audit_resource", columnList = "resource_id"))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgeAuditEvent {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "actor_id", nullable = false)
  private User actor;

  @Column(nullable = false, length = 50)
  private String action;

  @Column(name = "resource_id", nullable = false)
  private UUID resourceId;

  @Column(nullable = false, length = 20)
  private String result;

  @Column(columnDefinition = "jsonb")
  private String metadata;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void onCreate() {
    if (createdAt == null) createdAt = Instant.now();
  }
}
