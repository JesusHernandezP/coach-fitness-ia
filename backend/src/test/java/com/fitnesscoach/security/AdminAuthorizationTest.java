package com.fitnesscoach.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitnesscoach.config.SecurityConfig;
import com.fitnesscoach.user.UserDetailsServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AdminAuthorizationTest.AdminAuthorizationProbeController.class)
@Import({SecurityConfig.class, JwtAuthFilter.class, AdminAuthorizationTest.AdminAuthorizationTestConfiguration.class})
class AdminAuthorizationTest {

  @Autowired private MockMvc mockMvc;

  @MockBean private JwtService jwtService;
  @MockBean private UserDetailsServiceImpl userDetailsService;

  @Test
  void adminEndpointsRejectAnonymousRequests() throws Exception {
    mockMvc.perform(get("/api/v1/admin/ping")).andExpect(status().isUnauthorized());
  }

  @Test
  void adminEndpointsRejectAuthenticatedNonAdmins() throws Exception {
    mockMvc
        .perform(get("/api/v1/admin/ping").with(user("user@example.com").roles("USER")))
        .andExpect(status().isForbidden());
  }

  @Test
  void adminEndpointsAllowAdmins() throws Exception {
    mockMvc
        .perform(get("/api/v1/admin/ping").with(user("admin@example.com").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string("admin-ok"));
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
    ResponseEntity<String> ping() {
      return ResponseEntity.ok("admin-ok");
    }
  }
}
