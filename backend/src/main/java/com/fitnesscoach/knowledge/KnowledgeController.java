package com.fitnesscoach.knowledge;

import com.fitnesscoach.user.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/knowledge")
@Tag(name = "Knowledge", description = "Fuentes documentales privadas del coach")
@SecurityRequirement(name = "bearerAuth")
public class KnowledgeController {

  private final KnowledgeService knowledgeService;

  public KnowledgeController(KnowledgeService knowledgeService) {
    this.knowledgeService = knowledgeService;
  }

  @GetMapping("/status")
  @Operation(summary = "Consultar disponibilidad del grounding documental")
  public KnowledgeStatusResponse status() {
    return knowledgeService.status();
  }

  @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Subir una fuente PDF privada")
  public KnowledgeDocumentResponse upload(
      @AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
    return knowledgeService.upload(user.getId(), file);
  }

  @GetMapping("/documents")
  @Operation(summary = "Listar fuentes PDF privadas")
  public List<KnowledgeDocumentResponse> list(@AuthenticationPrincipal User user) {
    return knowledgeService.list(user.getId());
  }
}
