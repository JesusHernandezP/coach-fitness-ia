package com.fitnesscoach.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fitnesscoach.user.Role;
import com.fitnesscoach.user.User;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

  private static final String SECRET = "01234567890123456789012345678901";

  private JwtService jwtService;
  private SecretKey signingKey;

  @BeforeEach
  void setUp() throws Exception {
    jwtService = new JwtService();
    signingKey = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    Field secretField = JwtService.class.getDeclaredField("secret");
    secretField.setAccessible(true);
    secretField.set(jwtService, SECRET);
  }

  @Test
  void generateTokenIncludesRoleClaim() {
    User user = User.builder().email("admin@example.com").role(Role.ADMIN).build();

    String token = jwtService.generateToken(user);

    String role =
        Jwts.parser()
            .verifyWith(signingKey)
            .build()
            .parseSignedClaims(token)
            .getPayload()
            .get("role", String.class);

    assertThat(role).isEqualTo("ADMIN");
  }
}
