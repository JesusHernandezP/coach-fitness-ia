package com.fitnesscoach.knowledge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnesscoach.knowledge.dto.AdminKnowledgeDocumentResponse;
import com.fitnesscoach.user.User;
import jakarta.persistence.EntityNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class AdminKnowledgeService {

  private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
  private static final String INVALID_PDF_MESSAGE = "El archivo debe ser un PDF valido";
  private static final String UPLOAD_FAILED_CODE = "DOCUMENT_UPLOAD_FAILED";
  private static final String RETRY_FAILED_CODE = "DOCUMENT_RETRY_FAILED";
  private static final String TRANSITION_FAILED_CODE = "ILLEGAL_DOCUMENT_TRANSITION";

  private final PythonRagClient client;
  private final KnowledgeDocumentRepository documents;
  private final KnowledgeAuditEventRepository auditEvents;
  private final RagProperties properties;
  private final ObjectMapper objectMapper;

  public AdminKnowledgeService(
      PythonRagClient client,
      KnowledgeDocumentRepository documents,
      KnowledgeAuditEventRepository auditEvents,
      RagProperties properties,
      ObjectMapper objectMapper) {
    this.client = client;
    this.documents = documents;
    this.auditEvents = auditEvents;
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  public AdminKnowledgeDocumentResponse upload(User actor, MultipartFile file) {
    requireEnabled();
    validatePdf(file);
    String sha256 = sha256(file);
    if (documents.existsBySha256(sha256)) {
      throw new KnowledgeException(
          HttpStatus.CONFLICT,
          "DUPLICATE_DOCUMENT",
          "Ya existe un documento con el mismo contenido");
    }

    KnowledgeDocument document =
        documents.save(
            KnowledgeDocument.builder()
                .originalFilename(cleanName(file))
                .sha256(sha256)
                .createdBy(actor)
                .status(KnowledgeDocumentStatus.UPLOADED)
                .active(false)
                .build());

    try {
      client.upload(document.getId(), actor.getId(), file);
      audit(
          actor, "UPLOAD", document, "SUCCESS", Map.of("fileName", document.getOriginalFilename()));
      return map(document);
    } catch (KnowledgeException | RagUnavailableException exception) {
      markFailed(document, UPLOAD_FAILED_CODE, "No se pudo sincronizar el documento");
      audit(actor, "UPLOAD", document, "FAILED", Map.of("errorCode", UPLOAD_FAILED_CODE));
      throw new KnowledgeException(
          HttpStatus.SERVICE_UNAVAILABLE,
          UPLOAD_FAILED_CODE,
          "El documento no se pudo procesar en este momento");
    }
  }

  @Transactional(readOnly = true)
  public List<AdminKnowledgeDocumentResponse> list() {
    requireEnabled();
    return documents.findAll(Sort.by(Sort.Direction.DESC, "updatedAt")).stream()
        .map(this::map)
        .toList();
  }

  @Transactional(readOnly = true)
  public AdminKnowledgeDocumentResponse detail(UUID id) {
    requireEnabled();
    return map(findDocument(id));
  }

  public AdminKnowledgeDocumentResponse activate(User actor, UUID id) {
    requireEnabled();
    KnowledgeDocument document = findDocument(id);
    if (document.getStatus() != KnowledgeDocumentStatus.READY) {
      audit(actor, "ACTIVATE", document, "FAILED", transitionMetadata(document));
      throw illegalTransition("Solo los documentos READY pueden activarse");
    }
    document.setActive(true);
    document.setErrorCode(null);
    document.setErrorMessage(null);
    audit(actor, "ACTIVATE", document, "SUCCESS", Map.of("status", document.getStatus().name()));
    return map(documents.save(document));
  }

  public AdminKnowledgeDocumentResponse archive(User actor, UUID id) {
    requireEnabled();
    KnowledgeDocument document = findDocument(id);
    if (document.getStatus() == KnowledgeDocumentStatus.ARCHIVED) {
      audit(actor, "ARCHIVE", document, "FAILED", transitionMetadata(document));
      throw illegalTransition("El documento ya esta archivado");
    }
    document.archive();
    document.setErrorCode(null);
    document.setErrorMessage(null);
    audit(actor, "ARCHIVE", document, "SUCCESS", Map.of("status", document.getStatus().name()));
    return map(documents.save(document));
  }

  public AdminKnowledgeDocumentResponse retry(User actor, UUID id) {
    requireEnabled();
    KnowledgeDocument document = findDocument(id);
    if (document.getStatus() != KnowledgeDocumentStatus.FAILED) {
      audit(actor, "RETRY", document, "FAILED", transitionMetadata(document));
      throw illegalTransition("Solo los documentos FAILED pueden reenviarse");
    }
    document.setStatus(KnowledgeDocumentStatus.UPLOADED);
    document.setErrorCode(null);
    document.setErrorMessage(null);
    try {
      client.retry(document.getId(), actor.getId());
      audit(actor, "RETRY", document, "SUCCESS", Map.of("status", document.getStatus().name()));
      return map(documents.save(document));
    } catch (KnowledgeException | RagUnavailableException exception) {
      markFailed(document, RETRY_FAILED_CODE, "No se pudo reenviar el documento");
      audit(actor, "RETRY", document, "FAILED", Map.of("errorCode", RETRY_FAILED_CODE));
      throw new KnowledgeException(
          HttpStatus.SERVICE_UNAVAILABLE,
          RETRY_FAILED_CODE,
          "El documento no se pudo reprocesar en este momento");
    }
  }

  private KnowledgeDocument findDocument(UUID id) {
    return documents
        .findById(id)
        .orElseThrow(() -> new EntityNotFoundException("Documento no encontrado"));
  }

  private void requireEnabled() {
    if (!properties.enabled()) {
      throw new KnowledgeException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "KNOWLEDGE_DISABLED",
          "El grounding documental no esta habilitado");
    }
  }

  private void validatePdf(MultipartFile file) {
    if (file == null) {
      throw invalidPdf();
    }
    if (file.getSize() > properties.maxFileSize().toBytes()) {
      throw new KnowledgeException(
          HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "El PDF supera 15 MB");
    }
    String name = cleanName(file);
    if (file.isEmpty()
        || !MediaType.APPLICATION_PDF_VALUE.equals(file.getContentType())
        || !name.toLowerCase(Locale.ROOT).endsWith(".pdf")
        || name.contains("..")
        || name.chars().anyMatch(Character::isISOControl)) {
      throw invalidPdf();
    }
    try (InputStream input = file.getInputStream()) {
      if (!Arrays.equals(input.readNBytes(PDF_SIGNATURE.length), PDF_SIGNATURE)) {
        throw invalidPdf();
      }
    } catch (IOException exception) {
      throw new KnowledgeException(
          HttpStatus.BAD_REQUEST, "INVALID_PDF", "No se pudo leer el PDF", exception);
    }
  }

  private String cleanName(MultipartFile file) {
    return StringUtils.cleanPath(Objects.requireNonNullElse(file.getOriginalFilename(), ""));
  }

  private String sha256(MultipartFile file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.getBytes()));
    } catch (NoSuchAlgorithmException | IOException exception) {
      throw new KnowledgeException(
          HttpStatus.BAD_REQUEST, "FILE_READ_ERROR", "No se pudo leer el PDF", exception);
    }
  }

  private KnowledgeException invalidPdf() {
    return new KnowledgeException(HttpStatus.BAD_REQUEST, "INVALID_PDF", INVALID_PDF_MESSAGE);
  }

  private KnowledgeException illegalTransition(String message) {
    return new KnowledgeException(HttpStatus.CONFLICT, TRANSITION_FAILED_CODE, message);
  }

  private void markFailed(KnowledgeDocument document, String errorCode, String errorMessage) {
    document.setStatus(KnowledgeDocumentStatus.FAILED);
    document.setActive(false);
    document.setErrorCode(errorCode);
    document.setErrorMessage(errorMessage);
    documents.save(document);
  }

  private void audit(
      User actor,
      String action,
      KnowledgeDocument document,
      String result,
      Map<String, ?> metadata) {
    auditEvents.save(
        KnowledgeAuditEvent.builder()
            .actor(actor)
            .action(action)
            .resourceId(document.getId())
            .result(result)
            .metadata(writeMetadata(metadata))
            .build());
  }

  private Map<String, String> transitionMetadata(KnowledgeDocument document) {
    return Map.of("currentStatus", document.getStatus().name());
  }

  private String writeMetadata(Map<String, ?> metadata) {
    try {
      return objectMapper.writeValueAsString(metadata);
    } catch (JsonProcessingException exception) {
      return "{}";
    }
  }

  private AdminKnowledgeDocumentResponse map(KnowledgeDocument document) {
    return new AdminKnowledgeDocumentResponse(
        document.getId(),
        document.getOriginalFilename(),
        document.getStatus().name(),
        document.getVersion(),
        document.isActive(),
        document.getPageCount(),
        document.getOcrPageCount(),
        document.isOcrUsed(),
        document.getChunkCount(),
        document.getErrorCode(),
        document.getErrorMessage(),
        document.getCreatedAt(),
        document.getUpdatedAt());
  }
}
