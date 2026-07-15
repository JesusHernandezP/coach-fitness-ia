package com.fitnesscoach.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class KnowledgeService {

  private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
  private static final String INVALID_PDF_MESSAGE = "El archivo debe ser un PDF valido";

  private final PythonRagClient client;
  private final RagProperties properties;

  public KnowledgeService(PythonRagClient client, RagProperties properties) {
    this.client = client;
    this.properties = properties;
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

  public List<KnowledgeDocumentResponse> list(Long userId) {
    requireEnabled();
    return client.listDocuments(userId);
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
