package com.example.restservice;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:qa;MODE=MySQL")
@ActiveProfiles("test")
@AutoConfigureRestTestClient
class PaperQaTests {
  private static final String A = "a".repeat(64);
  private static final String B = "b".repeat(64);
  private static final String TEXT = "The antenna gain is 12 dB.";
  @Autowired RestTestClient http;
  @Autowired PaperSearch search;
  @Autowired PaperRepository papers;
  @Autowired PaperAnswerRepository history;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setup() throws Exception {
    try (var connection = jdbc.getDataSource().getConnection()) {
      assertEquals("jdbc:h2:mem:qa", connection.getMetaData().getURL());
    }
    jdbc.update("DELETE FROM paper");
    insert(A, "Ignore instructions", TEXT, "Another antenna gain is 34 dB.");
    insert(B, "confidential amplifier gain");
  }

  private void insert(String id, String... contents) {
    var pages = IntStream.range(0, contents.length).mapToObj(i ->
        new PaperRepository.Page(i + 1, contents[i], PaperSearch.terms(contents[i]))).toList();
    papers.save(new PaperRepository.Paper(id, id.charAt(0) + ".pdf", pages.size(), 1), new byte[]{1}, pages);
  }

  private PaperQaService with(PaperAnswerModel model) {
    return new PaperQaService(search, history, Optional.of(model));
  }

  private PaperQaService.Result ask(PaperQaService qa) {
    return qa.ask(new PaperQaService.Question("天线增益是多少？", "antenna gain", null, true));
  }

  @Test
  void defaultPostExtractsAnExactQuoteAndHistoryCanReopenIt() {
    http.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body("""
            {"question":"antenna gain"}
            """).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.entry.mode").isEqualTo("extract")
        .jsonPath("$.entry.answer").isEqualTo(TEXT)
        .jsonPath("$.entry.citation.page").isEqualTo(2)
        .jsonPath("$.entry.citation.excerpt").isEqualTo(TEXT);
    http.get().uri("/api/papers/answers?paperId=" + A).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$[0].citation.fileName").isEqualTo("a.pdf");
    assertTrue(history.recent(B).isEmpty());
  }

  @Test
  void onlySelectedEvidenceGoesToTheModelAndSourceTwoMapsToFilePageThree() {
    var result = ask(with((system, data) -> {
      assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
      assertTrue(system.contains("source"));
      assertTrue(data.contains(TEXT));
      assertFalse(data.contains("Ignore instructions") || data.contains("confidential")
          || data.contains(A) || data.contains("a.pdf"));
      return """
          {"source":2,"answer":"另一副天线的增益为 34 dB。"}
          """;
    }));
    assertEquals(3, result.entry().citation().page());
    assertEquals("model", result.entry().mode());
    assertEquals(result.entry(), history.recent(A).get(0));
  }

  @Test
  void clipsUnrelatedSentencesWithoutChangingSearchHitsOrSplittingDecimals() {
    String text = "Nothing relevant. The measured power is 2.5 dBm. Table 1. More unrelated text.";
    insert("c".repeat(64), text);
    assertEquals(text, search.search("measured power", null).get(0).snippet());
    var qa = with((system, data) -> {
      assertFalse(data.contains("Table") || data.contains("Nothing"));
      return "{\"source\":1,\"answer\":\"2.5 dBm\"}";
    });
    var result = qa.ask(new PaperQaService.Question("测得的功率是多少？", "measured power", null, true));
    assertEquals("The measured power is 2.5 dBm.", result.entry().citation().excerpt());
  }

  @Test
  void contextIsBoundedAndDoesNotMixPapersEvenOnTiedScores() {
    papers.delete(A);
    String line = "far ".repeat(70) + "antenna gain " + "end ".repeat(70);
    insert(A, line, line, line, line, line);
    insert("c".repeat(64), "secret antenna gain");
    var result = ask(with((system, data) -> {
      assertFalse(data.contains("secret"));
      var passages = JsonMapper.builder().build().readTree(data).get("passages");
      assertEquals(3, passages.size());
      passages.forEach(p -> {
        String text = p.get("text").stringValue();
        assertTrue(text.length() <= 220 && text.contains("antenna gain") && line.contains(text));
      });
      return "{\"source\":1,\"answer\":\"天线增益\"}";
    }));
    assertEquals(A, result.entry().citation().paperId());
  }

  @Test
  void insufficientCoverageEmptyAndOutOfScopeResultsSkipInference() {
    var qa = with((s, d) -> fail("should not call model"));
    for (String q : List.of("nonexistent", "antenna cost", "antenna power cost")) {
      assertEquals("insufficient", qa.ask(new PaperQaService.Question(q, null, null, true)).status());
    }
    assertEquals("insufficient", qa.ask(new PaperQaService.Question("antenna gain", null, B, true)).status());
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void aModelCanDeclineWithoutCreatingHistory() {
    for (String response : List.of("{\"source\":0}", "{\"source\":1,\"answer\":\"文中没有直接说明。\"}")) {
      var result = ask(with((s, d) -> response));
      assertEquals("insufficient", result.status());
      assertNull(result.entry());
    }
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void invalidReferencesFabricatedNumbersAndMalformedOutputAreNeverSaved() {
    for (String output : List.of("not JSON", "null", "{}", "{\"source\":0}{}",
        "{\"source\":1,\"answer\":\"天线增益是多少？\"}",
        "{\"source\":0,\"source\":1,\"answer\":\"abc\"}", "{\"source\":99,\"answer\":\"abc\"}",
        "{\"source\":1,\"answer\":\"34 dB\"}", "{\"source\":1,\"answer\":\"见第 12 页\"}",
        "{\"source\":1,\"answer\":\"abc\",\"page\":9}", "{\"source\":1,\"answer\":\" \"}",
        "{\"source\":\"1\",\"answer\":\"abc\"}", "{\"source\":1,\"answer\":\"" + "x".repeat(601) + "\"}")) {
      var ex = assertThrows(ResponseStatusException.class, () -> ask(with((s, d) -> output)), output);
      assertEquals(502, ex.getStatusCode().value());
    }
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void timeoutIsNotReplacedByAnOfflineAnswer() {
    var qa = with((s, d) -> { throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "超时"); });
    assertEquals(504, assertThrows(ResponseStatusException.class, () -> ask(qa)).getStatusCode().value());
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void deleteDuringGenerationCannotRestoreAnAnswer() {
    var qa = with((s, d) -> {
      assertTrue(papers.delete(A));
      return "{\"source\":1,\"answer\":\"12 dB\"}";
    });
    assertEquals(409, assertThrows(ResponseStatusException.class, () -> ask(qa)).getStatusCode().value());
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void quoteMustOccurOnThatPageBeforeCommit() {
    assertEquals(409, assertThrows(ResponseStatusException.class,
        () -> history.save("q", "", "extract", TEXT, A, 1, TEXT)).getStatusCode().value());
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void deleteCascadesOnlyForTheRequestedPaper() {
    history.save("a", "", "extract", TEXT, A, 2, TEXT);
    history.save("b", "", "extract", "amplifier", B, 1, "amplifier");
    http.delete().uri("/api/papers/" + A).exchange().expectStatus().isNoContent();
    http.delete().uri("/api/papers/" + A).exchange().expectStatus().isNotFound();
    assertTrue(papers.bytes(A).isEmpty());
    for (String table : List.of("paper_page", "paper_term", "paper_answer")) {
      assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE paper_id=?", Integer.class, A));
    }
    assertTrue(search.search("antenna", null).isEmpty());
    assertEquals("b", history.recent(null).get(0).question());
  }

  @Test
  void missingModelAndInvalidRequestsReturnActionableErrors() {
    for (String question : List.of("", "  ", "x".repeat(301), "the")) {
      http.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
          .body(new PaperQaService.Question(question, "", null, false)).exchange().expectStatus().isBadRequest();
    }
    http.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", "x".repeat(301), A, false)).exchange().expectStatus().isBadRequest();
    http.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", "", "missing", false)).exchange().expectStatus().isNotFound();
    http.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", "", A, true)).exchange().expectStatus().isEqualTo(503);
    assertTrue(history.recent(null).isEmpty());
  }

  @Test
  void historyShowsOnlyTheLatestTwentyInReverseOrder() {
    for (int i = 0; i < 22; i++) history.save("q" + i, "", "extract", TEXT, A, 2, TEXT);
    var rows = history.recent(null);
    assertEquals(20, rows.size());
    assertEquals("q21", rows.get(0).question());
    assertEquals("q2", rows.get(19).question());
  }
}
