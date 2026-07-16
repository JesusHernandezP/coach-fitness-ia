package com.fitnesscoach.knowledge;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class KnowledgeDocumentRepositoryTest {
  @Test
  void archiveDeactivatesDocumentAndChangesStatus() {
    KnowledgeDocument document = KnowledgeDocument.builder().active(true).status(KnowledgeDocumentStatus.READY).build();
    document.archive();
    assertEquals(KnowledgeDocumentStatus.ARCHIVED, document.getStatus());
    assertFalse(document.isActive());
  }

  @Test
  void statusEnumContainsWorkflowStates() {
    assertArrayEquals(
        new KnowledgeDocumentStatus[] {
          KnowledgeDocumentStatus.UPLOADED,
          KnowledgeDocumentStatus.PROCESSING,
          KnowledgeDocumentStatus.READY,
          KnowledgeDocumentStatus.FAILED,
          KnowledgeDocumentStatus.ARCHIVED
        },
        KnowledgeDocumentStatus.values());
  }
}
