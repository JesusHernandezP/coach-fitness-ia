package com.fitnesscoach.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitnesscoach.BackendApplication;
import com.fitnesscoach.user.Role;
import com.fitnesscoach.user.User;
import com.fitnesscoach.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(
    classes = BackendApplication.class,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:admin-auth;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "spring.jpa.hibernate.ddl-auto=create-drop",
      "spring.flyway.enabled=false",
      "app.jwt.secret=12345678901234567890123456789012",
      "app.cors.allowed-origins=http://localhost:4200",
      "RAG_ENABLED=false"
    })
@AutoConfigureMockMvc
@Import(AdminAuthorizationTest.AdminAuthorizationTestConfiguration.class)
class AdminAuthorizationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtService jwtService;
  @Autowired private UserRepository userRepository;

  @BeforeEach
  void setUp() {
    userRepository.deleteAll();
  }

  @Test
  void adminEndpointsRejectAnonymousRequests() throws Exception {
    mockMvc.perform(get("/api/v1/admin/ping")).andExpect(status().isUnauthorized());
  }

  @Test
  void adminEndpointsRejectAuthenticatedNonAdminsWithHomogeneousErrorPayload() throws Exception {
    User user = saveUser("user@example.com", Role.USER);
    String token = jwtService.generateToken(user);

    mockMvc
        .perform(get("/api/v1/admin/ping").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.timestamp").isString())
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.error").value("Forbidden"))
        .andExpect(jsonPath("$.message").value("No autorizado"))
        .andExpect(jsonPath("$.path").value("/api/v1/admin/ping"));
  }

  @Test
  void adminEndpointsAllowAdminsThroughRealJwtAuthenticationFlow() throws Exception {
    User admin = saveUser("admin@example.com", Role.ADMIN);
    String token = jwtService.generateToken(admin);

    mockMvc
        .perform(get("/api/v1/admin/ping").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("admin-ok"));
  }

  private User saveUser(String email, Role role) {
    return userRepository.save(
        User.builder().email(email).password("{noop}password").role(role).build());
  }

  @TestConfiguration
  static class AdminAuthorizationTestConfiguration {

    @Bean
    AdminAuthorizationProbeController adminAuthorizationProbeController() {
      return new AdminAuthorizationProbeController();
    }
  }

  @RestController
  @RequestMapping("/api/v1/admin")
  static class AdminAuthorizationProbeController {

    @GetMapping("/ping")
    ResponseEntity<ProbeResponse> ping() {
      return ResponseEntity.ok(new ProbeResponse("admin-ok"));
    }
  }

  record ProbeResponse(String message) {}
}
