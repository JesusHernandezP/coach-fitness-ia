package com.fitnesscoach.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"APP_DOCS_ENABLED=true"})
@AutoConfigureMockMvc
class OpenApiDocsIntegrationTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void apiDocsExposeKnowledgeAndGroundedChatContracts() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths['/api/v1/knowledge/status']").exists())
        .andExpect(jsonPath("$.paths['/api/v1/knowledge/documents']").exists())
        .andExpect(jsonPath("$.components.schemas.MessageResponse").exists());
  }
}
