package com.example.restservice;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class OwnershipTests extends SignedInTests {
  private static final String PDF = "d".repeat(64);
  private static final String TEXT = "The receiver measures 42 dB.";
  private static final String PAPERS = "/api/papers";
  private final String other = UUID.randomUUID().toString();

  @Autowired ConversationRepository conversations;
  @Autowired PaperRepository papers;
  @Autowired PaperAnswerRepository answers;
  @MockitoBean PaperAnswerModel model;

  private void insert(String reader, String name) {
    papers.save(reader, new PaperRepository.Paper(PDF, name, 1, 1), new byte[]{1},
        List.of(new PaperRepository.Page(1, TEXT, PaperSearch.terms(TEXT))));
  }

  private void empty(RestTestClient http, String path) {
    http.get().uri(path).exchange().expectStatus().isOk().expectBody().jsonPath("$.length()").isEqualTo(0);
  }

  @Test
  void otherAccountCannotReadAppendOrDeleteATurn() {
    var b = reader(other);
    UUID id = conversations.saveTurn(owner, null, "问题", "回答");
    String base = "/api/conversations/" + id;
    empty(b, "/api/conversations?ownerId=" + owner);
    b.get().uri(base + "/turns").exchange().expectStatus().isNotFound();
    b.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("message", "另一条", "conversationId", id, "ownerId", owner))
        .exchange().expectStatus().isNotFound();
    b.delete().uri(base).exchange().expectStatus().isNotFound();
    assertThrows(ConversationNotFoundException.class, () -> conversations.saveTurn(other, id, "a", "b"));
    assertTrue(conversations.turns(other, id, Long.MAX_VALUE, 20).isEmpty());
    client.get().uri(base + "/turns").exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].question").isEqualTo("问题");
  }

  @Test
  void failedTurnRollsBackTheNewConversation() {
    assertThrows(DataIntegrityViolationException.class, () -> conversations.saveTurn(owner, null, "问题", null));
    assertTrue(conversations.recent(owner, 20, 0).isEmpty());
  }

  @Test
  void aPrivatePaperIsAbsentFromEveryReaderAndWritePath() {
    var b = reader(other);
    insert(owner, "自用.pdf");
    answers.save(owner, "甲", "", "extract", TEXT, PDF, 1, TEXT);
    empty(b, PAPERS);
    empty(b, PAPERS + "/answers");
    empty(b, PAPERS + "/answers?paperId=" + PDF);
    empty(b, PAPERS + "/search?q=receiver");
    for (String path : List.of("/search?q=receiver&paperId=" + PDF, "/" + PDF + "/pdf",
        "/" + PDF + "/pages/1", "/" + PDF + "/pages/1/text")) {
      b.get().uri(PAPERS + path).exchange().expectStatus().isNotFound();
    }
    for (String action : List.of("/evidence", "/ask")) {
      b.post().uri(PAPERS + action).contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("question", "receiver", "paperId", PDF, "ownerId", owner, "useModel", true))
          .exchange().expectStatus().isNotFound();
    }
    b.post().uri(PAPERS + "/ask").contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("question", "receiver", "useModel", true)).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.status").isEqualTo("insufficient");
    b.delete().uri(PAPERS + "/" + PDF).exchange().expectStatus().isNotFound();
    assertThrows(ResponseStatusException.class, () -> answers.save(other, "乙", "", "extract", TEXT, PDF, 1, TEXT));
    assertEquals(1, answers.recent(owner, null).size());
    verifyNoInteractions(model);
  }

  @Test
  void sameDigestHasIndependentNamesSearchResultsAndCascades() {
    var b = reader(other);
    insert(owner, "甲.pdf");
    insert(other, "乙.pdf");
    answers.save(owner, "甲的问题", "", "extract", TEXT, PDF, 1, TEXT);
    answers.save(other, "乙的问题", "", "extract", TEXT, PDF, 1, TEXT);
    b.get().uri(PAPERS + "/search?q=receiver").exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].fileName").isEqualTo("乙.pdf");
    client.get().uri(PAPERS + "/answers").exchange().expectStatus().isOk().expectBody()
        .jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].citation.fileName").isEqualTo("甲.pdf");
    client.delete().uri(PAPERS + "/" + PDF).exchange().expectStatus().isNoContent();
    empty(client, PAPERS + "/answers");
    empty(client, PAPERS + "/search?q=receiver");
    assertEquals("乙的问题", answers.recent(other, PDF).get(0).question());
    assertEquals(TEXT, papers.pageText(other, PDF, 1).orElseThrow());
    assertEquals(1, papers.candidates(other, PaperSearch.terms("receiver"), null).size());
    insert(owner, "新文件名.pdf");
    empty(client, PAPERS + "/answers");
    assertEquals("乙.pdf", papers.find(other, PDF).orElseThrow().fileName());
  }

  @Test
  void databaseRejectsAnAnswerForAnotherReadersPage() {
    reader(other);
    insert(owner, "甲.pdf");
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
        INSERT INTO paper_answer
          (owner_id, paper_id, page_no, question, keywords, answer, excerpt, answer_mode, created_at)
        VALUES (?, ?, 1, 'q', '', 'a', 'e', 'extract', 1)
        """, other, PDF));
  }
}
