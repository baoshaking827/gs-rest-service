package com.example.restservice;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ChatControllerTests extends SignedInTests {

  @Test
  void shouldEchoChineseMessage() {
    client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(new ChatController.ChatRequest("你好", null))
        .exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.answer").isEqualTo("收到：你好");
  }

  @Test
  void shouldRejectBlankMessage() {
    client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(new ChatController.ChatRequest("   ", null))
        .exchange().expectStatus().isBadRequest();
  }

  @Test
  void shouldRejectMissingMessage() {
    client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body("{}")
        .exchange().expectStatus().isBadRequest();
  }
}
