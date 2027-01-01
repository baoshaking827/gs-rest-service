package com.example.restservice;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

// Give each existing regression test an independent owner, without turning off any web filters.
abstract class SignedInTests {
  @LocalServerPort int port;
  RestTestClient guest;
  @Autowired JdbcTemplate jdbc;
  @Autowired LoginTokens tokens;
  RestTestClient client;
  String owner;

  @BeforeEach
  void signIn() {
    guest = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    owner = UUID.randomUUID().toString();
    client = reader(owner);
  }

  RestTestClient reader(String id) {
    String name = id.replace("-", "");
    jdbc.update("INSERT INTO app_user (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
        id, name, "test-fixture-no-password", System.currentTimeMillis());
    String login = tokens.issue(new AccountService.Account(id, name));
    return csrf(guest.mutate().defaultCookie(LoginTokens.COOKIE, login).build());
  }

  static RestTestClient csrf(RestTestClient client) {
    var result = client.get().uri("/api/auth/csrf").exchange().expectStatus().isOk()
        .expectBody(JsonNode.class).returnResult();
    return client.mutate()
        .defaultCookie("READER_CSRF", result.getResponseCookies().getFirst("READER_CSRF").getValue())
        .defaultHeader("X-CSRF-TOKEN", result.getResponseBody().get("token").stringValue()).build();
  }
}
