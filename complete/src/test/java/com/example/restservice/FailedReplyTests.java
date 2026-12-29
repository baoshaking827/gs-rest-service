package com.example.restservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureRestTestClient
class FailedReplyTests {
  @Autowired RestTestClient client;
  @Autowired JdbcTemplate jdbc;
  @MockitoBean ChatService service;

  @Test
  void timeoutLeavesNoEmptyConversation() {
    var before = jdbc.queryForObject("SELECT COUNT(*) FROM chat_conversation", Long.class);
    when(service.reply("超时")).thenThrow(new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT));
    client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(new ChatController.ChatRequest("超时", null)).exchange().expectStatus().isEqualTo(504);
    assertEquals(before, jdbc.queryForObject("SELECT COUNT(*) FROM chat_conversation", Long.class));
  }
}
