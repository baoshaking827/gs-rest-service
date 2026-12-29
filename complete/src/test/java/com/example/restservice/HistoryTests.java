package com.example.restservice;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureRestTestClient
@Transactional
class HistoryTests {
  @Autowired RestTestClient client;
  @Autowired JdbcTemplate jdbc;

  private UUID send(String message, UUID id) {
    return client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(new ChatController.ChatRequest(message, id))
        .exchange().expectStatus().isOk()
        .expectBody(ChatController.ChatResponse.class).returnResult().getResponseBody().conversationId();
  }

  @Test
  void separatesConversationsAndKeepsOriginalTitle() {
    UUID first = send("  什么是索引？  ", null);
    UUID other = send("另一篇论文", null);
    assertNotEquals(other, first);
    assertEquals(first, send("解释一下联合索引", first));
    client.get().uri("/api/conversations/" + first + "/turns")
        .exchange().expectStatus().isOk().expectBody()
        .jsonPath("$.length()").isEqualTo(2)
        .jsonPath("$[0].question").isEqualTo("解释一下联合索引")
        .jsonPath("$[1].answer").isEqualTo("收到：什么是索引？");
    client.get().uri("/api/conversations")
        .exchange().expectStatus().isOk().expectBody()
        .jsonPath("$[?(@.id == '" + first + "')].title").value(
            v -> assertEquals(java.util.List.of("什么是索引？"), v));
  }

  @Test
  void cursorDoesNotRepeatNewerTurns() {
    UUID id = send("第一轮", null);
    send("第二轮", id);
    String url = "/api/conversations/" + id + "/turns?limit=1";
    var page = client.get().uri(url).exchange().expectStatus().isOk()
        .expectBody(ConversationRepository.Turn[].class).returnResult().getResponseBody();
    assertEquals(1, page.length);
    assertEquals("第二轮", page[0].question());
    send("第三轮", id);
    client.get().uri(url + "&before=" + page[0].id()).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$[0].question").isEqualTo("第一轮");
  }

  @Test
  void deletingOneConversationCascadesAndDoesNotRecreateIt() {
    UUID id = send("删除我", null);
    UUID kept = send("保留我", null);
    String url = "/api/conversations/" + id;
    client.delete().uri(url).exchange().expectStatus().isNoContent();
    assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM chat_turn WHERE conversation_id = ?",
        Integer.class, id.toString()));
    client.get().uri(url + "/turns").exchange().expectStatus().isNotFound();
    client.delete().uri(url).exchange().expectStatus().isNotFound();
    client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(new ChatController.ChatRequest("不能复活", id)).exchange().expectStatus().isNotFound();
    client.get().uri("/api/conversations/" + kept + "/turns").exchange().expectStatus().isOk()
        .expectBody().jsonPath("$[0].question").isEqualTo("保留我");
  }

  @Test
  void rejectsUnboundedRequests() {
    for (String params : new String[]{"limit=0","limit=101","offset=-1"}) {
      client.get().uri("/api/conversations?" + params).exchange().expectStatus().isBadRequest();
    }
    client.get().uri("/api/conversations/" + UUID.randomUUID() + "/turns?before=-1")
        .exchange().expectStatus().isBadRequest();
    client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(new ChatController.ChatRequest("a".repeat(4001), null)).exchange().expectStatus().isBadRequest();
  }
}
