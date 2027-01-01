package com.example.restservice;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

import static com.example.restservice.SignedInTests.csrf;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthenticationTests {
  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  private RestTestClient guest;
  private final String name = "reader_" + UUID.randomUUID().toString().substring(0, 8);
  private final String password = "  研读 " + UUID.randomUUID() + "  ";

  @BeforeEach
  void connect() {
    guest = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
  }

  private RestTestClient.ResponseSpec submit(String endpoint, String username, String secret) {
    return csrf(guest).post().uri("/api/auth/" + endpoint).contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("username", username, "password", secret)).exchange();
  }

  private String signIn(String action, String username, String secret) {
    var result = submit(action, username, secret).expectStatus().isEqualTo(action.equals("register") ? 201 : 200)
        .expectBody().jsonPath("$.username").isEqualTo(name)
        .jsonPath("$.password").doesNotExist().jsonPath("$.token").doesNotExist().returnResult();
    String set = result.getResponseHeaders().get(HttpHeaders.SET_COOKIE).stream()
        .filter(c -> c.startsWith(LoginTokens.COOKIE + "=")).findFirst().orElseThrow();
    assertTrue(set.contains("HttpOnly") && set.contains("SameSite=Strict") && set.contains("Path=/api"));
    return result.getResponseCookies().getFirst(LoginTokens.COOKIE).getValue();
  }

  private RestTestClient signed(String value) {
    return guest.mutate().defaultCookie(LoginTokens.COOKIE, value).build();
  }

  @Test
  void anAuthenticatedReadDoesNotClearTheBrowsersCsrfCookie() {
    var session = csrf(signed(signIn("register", name, password)));
    var headers = session.get().uri("/api/chat/mode").exchange().expectStatus().isOk()
        .returnResult().getResponseHeaders();
    assertTrue(headers.getOrEmpty(HttpHeaders.SET_COOKIE).stream().noneMatch(c -> c.startsWith("READER_CSRF=")));
    session.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("message", "hi")).exchange().expectStatus().isOk();
  }

  @Test
  void onlyPublicRoutesAreAccessibleToGuests() {
    guest.get().uri("/greeting").exchange().expectStatus().isOk();
    for (String url : new String[]{"/api/auth/me", "/api/chat/mode", "/api/conversations", "/api/papers",
        "/api/papers/search?q=signal", "/api/papers/answers", "/api/papers/a/pdf",
        "/api/papers/a/pages/1", "/api/papers/a/pages/1/text"}) {
      guest.get().uri(url).exchange().expectStatus().isUnauthorized();
    }
    csrf(guest).post().uri("/api/chat").body(Map.of("message", "hello")).exchange().expectStatus().isUnauthorized();
  }

  @Test
  void registerNormalizesNameAndPersistsOnlyAnAdaptiveHash() {
    String token = signIn("register", " " + name.toUpperCase(java.util.Locale.ROOT) + " ", password);
    signed(token).get().uri("/api/auth/me").exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.username").isEqualTo(name);
    String hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username=?", String.class, name);
    assertNotEquals(password, hash);
    assertTrue(encoder.matches(password, hash));
    assertFalse(encoder.matches(password.strip(), hash));
  }

  @Test
  void nameCollisionCannotReplacePasswordAndLoginErrorsAreUniform() {
    signIn("register", name, password);
    submit("register", name.toUpperCase(java.util.Locale.ROOT), password + "x")
        .expectStatus().isEqualTo(409);
    for (String candidate : new String[]{name, "absent_user"}) {
      submit("login", candidate, password + "x").expectStatus().isUnauthorized()
          .expectBody().jsonPath("$.message").isEqualTo("用户名或密码不正确。");
    }
    signIn("login", name, password);
  }

  @Test
  void invalidNamesAndNonTextInputsDoNotCreateUsers() {
    for (String invalid : new String[]{"", "ab", "bad name", "x".repeat(33), "foo@bar"}) {
      submit("register", invalid, password).expectStatus().isBadRequest();
    }
    for (String body : new String[]{"{", "null", "{}", "{\"username\":1234,\"password\":\"abcdefghijklmno\"}",
        "{\"username\":\"invalid_data\",\"password\":123456789012345}"}) {
      csrf(guest).post().uri("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
          .body(body).exchange().expectStatus().isBadRequest();
    }
  }

  @Test
  void limitsAreInCodePointsAndUtf8BytesWithoutTruncation() {
    for (String invalid : new String[]{" ", " ".repeat(17), "a".repeat(14), "课".repeat(25),
        "😀".repeat(10), "x".repeat(73), "x".repeat(15) + "\0"}) {
      submit("register", name, invalid).expectStatus().isBadRequest();
    }
    signIn("register", name, "课".repeat(24));
    submit("login", name, "课".repeat(24) + "x").expectStatus().isUnauthorized();
    signIn("login", name, "课".repeat(24));
  }

  @Test
  void csrfAlsoProtectsRegistrationLoginAndAuthenticatedWrites() {
    for (String action : new String[]{"register", "login"}) {
      guest.post().uri("/api/auth/" + action).contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("username", name, "password", password)).exchange().expectStatus().isForbidden();
    }
    var login = signed(signIn("register", name, password));
    login.post().uri("/api/chat").body(Map.of("message", "hello")).exchange().expectStatus().isForbidden();
    login.post().uri("/api/papers").exchange().expectStatus().isForbidden();
    login.post().uri("/api/auth/logout").exchange().expectStatus().isForbidden();
    login.delete().uri("/api/conversations/" + UUID.randomUUID()).exchange().expectStatus().isForbidden();
    login.get().uri("/api/auth/me").exchange().expectStatus().isOk();
  }

  @Test
  void logoutRevokesJustOneLoginEvenIfTheCookieWasRetained() {
    var first = signed(signIn("register", name, password));
    var second = signed(signIn("login", name, password));
    csrf(first).post().uri("/api/auth/logout").exchange().expectStatus().isNoContent();
    first.get().uri("/api/auth/me").exchange().expectStatus().isUnauthorized();
    second.get().uri("/api/auth/me").exchange().expectStatus().isOk();
  }

  @Test
  void invalidOrExpiredLoginCannotBeUsedButCanBeReplaced() {
    var login = signed(signIn("register", name, password));
    jdbc.update("UPDATE account_login SET expires_at = 0 WHERE owner_id = (SELECT id FROM app_user WHERE username=?)",
        name);
    login.get().uri("/api/auth/me").exchange().expectStatus().isUnauthorized();
    var stale = signed("expired");
    stale.get().uri("/api/papers").exchange().expectStatus().isUnauthorized();
    csrf(stale).post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("username", name, "password", password)).exchange().expectStatus().isOk();
  }
}
