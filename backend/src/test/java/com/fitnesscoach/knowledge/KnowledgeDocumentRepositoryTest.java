package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fitnesscoach.user.User;
import com.fitnesscoach.user.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest(
    properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
class KnowledgeDocumentRepositoryTest {
  @Autowired KnowledgeDocumentRepository repository;
  @Autowired UserRepository users;

  @Test
  void filtersOnlyActiveReadyDocuments() {
    User owner = owner();
    repository.save(doc("ready", KnowledgeDocumentStatus.READY, true, owner));
    repository.save(doc("processing", KnowledgeDocumentStatus.PROCESSING, true, owner));
    repository.save(doc("archived", KnowledgeDocumentStatus.ARCHIVED, false, owner));
    assertThat(repository.findByStatusAndActiveTrue(KnowledgeDocumentStatus.READY)).hasSize(1);
  }

  @Test
  void findsDuplicateBySha256() {
    User owner = owner();
    repository.save(doc("one", KnowledgeDocumentStatus.UPLOADED, false, owner));
    assertThat(repository.existsBySha256("duplicate-hash")).isTrue();
    assertThat(repository.findBySha256("duplicate-hash")).isPresent();
  }

  @Test
  void rejectsDuplicateSha256Values() {
    User owner = owner();
    repository.saveAndFlush(doc("one", KnowledgeDocumentStatus.UPLOADED, false, owner));

    assertThatThrownBy(
            () ->
                repository.saveAndFlush(
                    KnowledgeDocument.builder()
                        .id(UUID.randomUUID())
                        .originalFilename("two.pdf")
                        .sha256("duplicate-hash")
                        .status(KnowledgeDocumentStatus.UPLOADED)
                        .active(false)
                        .createdBy(owner)
                        .build()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void archiveBehaviorRemovesDocumentFromActiveReadyResults() {
    User owner = owner();
    KnowledgeDocument document =
        repository.save(doc("archive", KnowledgeDocumentStatus.READY, true, owner));
    document.archive();
    repository.save(document);
    assertThat(repository.findByStatusAndActiveTrue(KnowledgeDocumentStatus.READY)).isEmpty();
  }

  private User owner() {
    return users.save(
        User.builder().email(UUID.randomUUID() + "@test.local").password("x").build());
  }

  private KnowledgeDocument doc(
      String name, KnowledgeDocumentStatus status, boolean active, User owner) {
    return KnowledgeDocument.builder()
        .id(UUID.randomUUID())
        .originalFilename(name + ".pdf")
        .sha256(name.equals("one") ? "duplicate-hash" : name)
        .status(status)
        .active(active)
        .createdBy(owner)
        .build();
  }
}
