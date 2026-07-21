package com.fitnesscoach.knowledge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, UUID> {
  List<KnowledgeDocument> findByStatusAndActiveTrue(KnowledgeDocumentStatus status);

  List<KnowledgeDocument> findByIdIn(List<UUID> ids);

  Optional<KnowledgeDocument> findBySha256(String sha256);

  boolean existsBySha256(String sha256);
}
