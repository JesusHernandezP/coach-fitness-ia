package com.fitnesscoach.knowledge;

import com.fitnesscoach.user.User;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Entity
@Table(
    name = "knowledge_documents",
    indexes = {
      @Index(name = "idx_knowledge_status_active", columnList = "status, active"),
      @Index(name = "idx_knowledge_sha256", columnList = "sha256")
    })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgeDocument {
  @Id private UUID id;

  @Column(name = "original_filename", nullable = false, length = 255)
  private String originalFilename;

  @Column(nullable = false, length = 64, unique = true)
  private String sha256;

  @Column(nullable = false)
  @Builder.Default
  @Enumerated(EnumType.STRING)
  private KnowledgeDocumentStatus status = KnowledgeDocumentStatus.UPLOADED;

  @Column(nullable = false)
  @Builder.Default
  private Integer version = 1;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "created_by", nullable = false)
  private User createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "page_count")
  private Integer pageCount;

  @Column(name = "ocr_page_count")
  private Integer ocrPageCount;

  @Column(name = "ocr_used", nullable = false)
  @Builder.Default
  private boolean ocrUsed = false;

  @Column(name = "chunk_count")
  private Integer chunkCount;

  @Column(name = "error_code", length = 100)
  private String errorCode;

  @Column(name = "error_message", length = 1000)
  private String errorMessage;

  @Column(nullable = false)
  @Builder.Default
  private boolean active = false;

  @PrePersist
  void onCreate() {
    if (id == null) id = UUID.randomUUID();
    Instant now = Instant.now();
    if (createdAt == null) createdAt = now;
    updatedAt = now;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now();
  }

  public void archive() {
    status = KnowledgeDocumentStatus.ARCHIVED;
    active = false;
  }
}
