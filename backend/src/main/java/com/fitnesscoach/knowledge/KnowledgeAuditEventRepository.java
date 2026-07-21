package com.fitnesscoach.knowledge;

import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeAuditEventRepository extends JpaRepository<KnowledgeAuditEvent, Long> {}
