package com.fitnesscoach.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class KnowledgeService {

  private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
  private static final String INVALID_PDF_MESSAGE = "El archivo debe ser un PDF valido";

  private final PythonRagClient client;
  private final RagProperties properties;
  private final KnowledgeDocumentRepository documents;

  public KnowledgeService(
      PythonRagClient client, RagProperties properties, KnowledgeDocumentRepository documents) {
    this.client = client;
    this.properties = properties;
    this.documents = documents;
  }

  public KnowledgeStatusResponse status() {
    if (!properties.enabled()) {
      return new KnowledgeStatusResponse(false, false);
    }
    return new KnowledgeStatusResponse(true, client.ready());
  }

  public KnowledgeDocumentResponse upload(Long userId, MultipartFile file) {
    requireEnabled();
    validatePdf(file);
    return client.upload(userId, file);
  }

  @Transactional
  public List<KnowledgeDocumentResponse> list(Long userId) {
    requireEnabled();
    List<KnowledgeDocumentResponse> remoteDocuments = client.listDocuments(userId);
    syncRemoteDocuments(remoteDocuments);
    return remoteDocuments;
  }

  @Transactional(readOnly = true)
  public RagAnswerResponse filterPublishedAnswer(RagAnswerResponse response) {
    if (response == null || response.citations().isEmpty()) {
      return response;
    }
    Set<UUID> publishedIds =
        new LinkedHashSet<>(
            documents.findByStatusAndActiveTrue(KnowledgeDocumentStatus.READY).stream()
                .map(KnowledgeDocument::getId)
                .toList());
    List<CitationResponse> publishedCitations =
        response.citations().stream()
            .filter(citation -> publishedIds.contains(citation.documentId()))
            .toList();
    if (!publishedCitations.isEmpty()) {
      return new RagAnswerResponse(
          response.answer(),
          response.groundingStatus(),
          publishedCitations,
          response.traceId(),
          response.latencyMs(),
          response.promptVersion(),
          response.model(),
          response.ragEngine(),
          response.retrievalMode(),
          response.retrievedChunkCount());
    }
    return new RagAnswerResponse(
        null,
        GroundingStatus.NO_EVIDENCE,
        List.of(),
        response.traceId(),
        response.latencyMs(),
        response.promptVersion(),
        response.model(),
        response.ragEngine(),
        response.retrievalMode(),
        response.retrievedChunkCount());
  }

  @Transactional
  public RagAnswerResponse syncAndFilterPublishedAnswer(Long userId, RagAnswerResponse response) {
    requireEnabled();
    syncRemoteDocuments(client.listDocuments(userId));
    return filterPublishedAnswer(response);
  }

  private void syncRemoteDocuments(List<KnowledgeDocumentResponse> remoteDocuments) {
    if (remoteDocuments == null || remoteDocuments.isEmpty()) {
      return;
    }
    List<UUID> ids = remoteDocuments.stream().map(KnowledgeDocumentResponse::id).toList();
    var localById =
        documents.findByIdIn(ids).stream()
            .collect(Collectors.toMap(KnowledgeDocument::getId, Function.identity()));
    for (KnowledgeDocumentResponse remote : remoteDocuments) {
      KnowledgeDocument local = localById.get(remote.id());
      if (local == null || local.getStatus() == KnowledgeDocumentStatus.ARCHIVED) {
        continue;
      }
      applyRemoteState(local, remote);
    }
  }

  private void applyRemoteState(KnowledgeDocument local, KnowledgeDocumentResponse remote) {
    KnowledgeDocumentStatus remoteStatus = parseStatus(remote.status());
    if (remoteStatus == null) {
      return;
    }
    local.setPageCount(remote.pageCount());
    local.setOcrPageCount(remote.ocrPageCount());
    local.setChunkCount(remote.chunkCount());
    if (remoteStatus == KnowledgeDocumentStatus.FAILED) {
      local.setStatus(KnowledgeDocumentStatus.FAILED);
      local.setActive(false);
      return;
    }
    if (remoteStatus == KnowledgeDocumentStatus.PROCESSING
        && local.getStatus() == KnowledgeDocumentStatus.UPLOADED) {
      local.setStatus(KnowledgeDocumentStatus.PROCESSING);
      return;
    }
    if (remoteStatus == KnowledgeDocumentStatus.READY
        && local.getStatus() != KnowledgeDocumentStatus.ARCHIVED) {
      local.setStatus(KnowledgeDocumentStatus.READY);
    }
  }

  private KnowledgeDocumentStatus parseStatus(String status) {
    try {
      return KnowledgeDocumentStatus.valueOf(status);
    } catch (IllegalArgumentException | NullPointerException ignored) {
      return null;
    }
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
    String name = StringUtils.cleanPath(Objects.requireNonNullElse(file.getOriginalFilename(), ""));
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

  private KnowledgeException invalidPdf() {
    return new KnowledgeException(HttpStatus.BAD_REQUEST, "INVALID_PDF", INVALID_PDF_MESSAGE);
  }
}
