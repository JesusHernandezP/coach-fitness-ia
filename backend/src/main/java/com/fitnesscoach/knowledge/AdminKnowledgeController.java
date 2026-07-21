package com.fitnesscoach.knowledge;

import com.fitnesscoach.knowledge.dto.AdminKnowledgeDocumentResponse;
import com.fitnesscoach.user.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/knowledge/documents")
@Tag(name = "Admin Knowledge", description = "Administracion de fuentes PDF privadas")
@SecurityRequirement(name = "bearerAuth")
public class AdminKnowledgeController {

  private final AdminKnowledgeService service;

  public AdminKnowledgeController(AdminKnowledgeService service) {
    this.service = service;
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Subir una fuente PDF para administracion documental")
  public AdminKnowledgeDocumentResponse upload(
      @AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
    return service.upload(user, file);
  }

  @GetMapping
  @Operation(summary = "Listar documentos administrados")
  public List<AdminKnowledgeDocumentResponse> list() {
    return service.list();
  }

  @GetMapping("/{id}")
  @Operation(summary = "Consultar detalle de documento")
  public AdminKnowledgeDocumentResponse detail(@PathVariable UUID id) {
    return service.detail(id);
  }

  @PostMapping("/{id}/activate")
  @Operation(summary = "Activar documento READY para retrieval")
  public AdminKnowledgeDocumentResponse activate(
      @AuthenticationPrincipal User user, @PathVariable UUID id) {
    return service.activate(user, id);
  }

  @PostMapping("/{id}/archive")
  @Operation(summary = "Archivar documento")
  public AdminKnowledgeDocumentResponse archive(
      @AuthenticationPrincipal User user, @PathVariable UUID id) {
    return service.archive(user, id);
  }

  @PostMapping("/{id}/retry")
  @Operation(summary = "Reintentar procesamiento de documento FAILED")
  public AdminKnowledgeDocumentResponse retry(
      @AuthenticationPrincipal User user, @PathVariable UUID id) {
    return service.retry(user, id);
  }
}
