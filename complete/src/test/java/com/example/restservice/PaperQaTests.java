package com.example.restservice;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.datasource.url=jdbc:h2:mem:qa;MODE=MySQL")
@ActiveProfiles("test")
class PaperQaTests extends SignedInTests {
  private static final String A = "a".repeat(64);
  private static final String B = "b".repeat(64);
  private static final String TEXT = "The antenna gain is 12 dB.";
  @Autowired PaperSearch search;
  @Autowired PaperRepository papers;
  @Autowired PaperAnswerRepository history;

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
    papers.save(owner, new PaperRepository.Paper(id, id.charAt(0) + ".pdf", pages.size(), 1), new byte[]{1}, pages);
  }

  private PaperQaService with(PaperAnswerModel model) {
    return new PaperQaService(search, history, Optional.of(model));
  }

  private PaperQaService.Result ask(PaperQaService qa) {
    return qa.ask(owner, new PaperQaService.Question("天线增益是多少？", "antenna gain", null, true));
  }

  @Test
  void defaultPostExtractsAnExactQuoteAndHistoryCanReopenIt() {
    client.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body("""
            {"question":"antenna gain"}
            """).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.entry.mode").isEqualTo("extract")
        .jsonPath("$.entry.answer").isEqualTo(TEXT)
        .jsonPath("$.entry.citation.page").isEqualTo(2)
        .jsonPath("$.entry.citation.excerpt").isEqualTo(TEXT);
    client.get().uri("/api/papers/answers?paperId=" + A).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$[0].citation.fileName").isEqualTo("a.pdf");
    assertTrue(history.recent(owner, B).isEmpty());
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
    assertEquals(result.entry(), history.recent(owner, A).get(0));
  }

  @Test
  void clipsUnrelatedSentencesWithoutChangingSearchHitsOrSplittingDecimals() {
    String text = "Nothing relevant. The measured power is 2.5 dBm. Table 1. More unrelated text.";
    insert("c".repeat(64), text);
    assertEquals(text, search.search(owner, "measured power", null).get(0).snippet());
    var qa = with((system, data) -> {
      assertFalse(data.contains("Table") || data.contains("Nothing"));
      return "{\"source\":1,\"answer\":\"2.5 dBm\"}";
    });
    var result = qa.ask(owner, new PaperQaService.Question("测得的功率是多少？", "measured power", null, true));
    assertEquals("The measured power is 2.5 dBm.", result.entry().citation().excerpt());
  }

  @Test
  void contextIsBoundedAndDoesNotMixPapersEvenOnTiedScores() {
    papers.delete(owner, A);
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
      assertEquals("insufficient", qa.ask(owner, new PaperQaService.Question(q, null, null, true)).status());
    }
    assertEquals("insufficient", qa.ask(owner, new PaperQaService.Question("antenna gain", null, B, true)).status());
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void aModelCanDeclineWithoutCreatingHistory() {
    for (String response : List.of("{\"source\":0}", "{\"source\":1,\"answer\":\"文中没有直接说明。\"}")) {
      var result = ask(with((s, d) -> response));
      assertEquals("insufficient", result.status());
      assertNull(result.entry());
    }
    assertTrue(history.recent(owner, null).isEmpty());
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
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void timeoutIsNotReplacedByAnOfflineAnswer() {
    var qa = with((s, d) -> { throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "超时"); });
    assertEquals(504, assertThrows(ResponseStatusException.class, () -> ask(qa)).getStatusCode().value());
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void deleteDuringGenerationCannotRestoreAnAnswer() {
    var qa = with((s, d) -> {
      assertTrue(papers.delete(owner, A));
      return "{\"source\":1,\"answer\":\"12 dB\"}";
    });
    assertEquals(409, assertThrows(ResponseStatusException.class, () -> ask(qa)).getStatusCode().value());
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void quoteMustOccurOnThatPageBeforeCommit() {
    assertEquals(409, assertThrows(ResponseStatusException.class,
        () -> history.save(owner, "q", "", "extract", TEXT, A, 1, TEXT)).getStatusCode().value());
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void deleteCascadesOnlyForTheRequestedPaper() {
    history.save(owner, "a", "", "extract", TEXT, A, 2, TEXT);
    history.save(owner, "b", "", "extract", "amplifier", B, 1, "amplifier");
    client.delete().uri("/api/papers/" + A).exchange().expectStatus().isNoContent();
    client.delete().uri("/api/papers/" + A).exchange().expectStatus().isNotFound();
    assertTrue(papers.bytes(owner, A).isEmpty());
    for (String table : List.of("paper_page", "paper_term", "paper_answer")) {
      assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE paper_id=?", Integer.class, A));
    }
    assertTrue(search.search(owner, "antenna", null).isEmpty());
    assertEquals("b", history.recent(owner, null).get(0).question());
  }

  @Test
  void missingModelAndInvalidRequestsReturnActionableErrors() {
    for (String question : List.of("", "  ", "x".repeat(301), "the")) {
      client.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
          .body(new PaperQaService.Question(question, "", null, false)).exchange().expectStatus().isBadRequest();
    }
    client.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", "x".repeat(301), A, false)).exchange().expectStatus().isBadRequest();
    client.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", "", "missing", false)).exchange().expectStatus().isNotFound();
    client.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", "", A, true)).exchange().expectStatus().isEqualTo(503);
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void previewAndGenerationUseTheSameEvidenceWithoutPreviewSideEffects() {
    var q = new PaperQaService.Question("天线增益", "antenna gain", A, true);
    var qa = with((s, d) -> fail("must not call a model during preview"));
    var preview = qa.preview(owner, q);
    assertEquals(2, preview.passages().size());
    assertEquals(TEXT.length() + "Another antenna gain is 34 dB.".length(), preview.characters());
    assertEquals(2, preview.passages().get(0).page());
    assertTrue(history.recent(owner, null).isEmpty());
    var run = with((s, d) -> {
      var data = JsonMapper.builder().build().readTree(d).get("passages");
      assertEquals(2, data.size());
      for (int i = 0; i < data.size(); i++) {
        assertEquals(preview.passages().get(i).excerpt(), data.get(i).get("text").stringValue());
      }
      return "{\"source\":2,\"answer\":\"34 分贝\"}";
    }).ask(owner, q);
    assertEquals(preview.passages().get(1), run.entry().citation());
  }

  @Test
  void previewEndpointIsReadOnlyAndReturnsEmptyArrayForMissingEvidence() {
    client.post().uri("/api/papers/evidence").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", null, B, true)).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.passages").isEmpty().jsonPath("$.characters").isEqualTo(0);
    client.post().uri("/api/papers/evidence").contentType(MediaType.APPLICATION_JSON)
        .body(new PaperQaService.Question("antenna", null, A, true)).exchange().expectStatus().isOk()
        .expectBody().jsonPath("$.passages[0].excerpt").isEqualTo(TEXT);
    assertTrue(history.recent(owner, null).isEmpty());
  }

  @Test
  void unknownMeasurementIsRejectedBeforeGeneration() {
    var qa = with((s, d) -> fail("incompatible units should skip generation"));
    var q = new PaperQaService.Question("天线重量是多少千克？", "antenna gain", A, true);
    assertTrue(qa.preview(owner, q).passages().isEmpty());
    assertEquals("insufficient", qa.ask(owner, q).status());
    assertTrue(history.recent(owner, A).isEmpty());
  }

  @Test
  void doNotSaveUnsupportedMeasurementsOrNaturalLanguageRefusals() {
    var bad = with((s, d) -> "{\"source\":1,\"answer\":\"12 毫秒\"}");
    assertEquals(502, assertThrows(ResponseStatusException.class, () -> ask(bad)).getStatusCode().value());
    var noAnswer = with((s, d) -> "{\"source\":1,\"answer\":\"型号未在文中提及。\"}");
    assertEquals("insufficient", ask(noAnswer).status());
    assertTrue(history.recent(owner, A).isEmpty());
  }

  @Test
  void malformedRequestsNeverCoerceStringsOrNumbersIntoModelConsent() {
    for (String body : List.of("{", "{\"question\":\"antenna\",\"useModel\":1}",
        "{\"question\":\"antenna\",\"useModel\":\"true\"}")) {
      client.post().uri("/api/papers/ask").contentType(MediaType.APPLICATION_JSON)
          .body(body).exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.message").isNotEmpty();
    }
    client.get().uri("/api/papers/" + A + "/pages/wrong").exchange()
        .expectStatus().isBadRequest().expectBody().jsonPath("$.message").isNotEmpty();
    assertTrue(history.recent(owner, A).isEmpty());
  }

  @Test
  void comparisonsCanIncludeANeighboringValueBeyondTheOldWindow() {
    String id = "d".repeat(64);
    String first = "The receiver latency is 17 ms.";
    String second = "For a more complex waveform with additional equalization stages operating under load, "
        + "the observed latency is 39 ms.";
    insert(id, "Introduction. ".repeat(14) + first + " " + second + " Unrelated. ".repeat(10));
    var before = search.search(owner, "receiver latency", id).get(0);
    assertFalse(before.snippet().contains("39 ms"));
    var qa = with((s, d) -> fail("no inference during preview"));
    var query = new PaperQaService.Question("两种条件下时延分别是多少？", "receiver latency", id, true);
    var preview = qa.preview(owner, query);
    assertEquals(first + " " + second, preview.passages().get(0).excerpt());
    assertTrue(preview.characters() <= 220);
    var single = new PaperQaService.Question("接收器的时延？", "receiver latency", id, false);
    assertEquals(first, qa.preview(owner, single).passages().get(0).excerpt());
    assertEquals(before, search.search(owner, "receiver latency", id).get(0));
  }

  @Test
  void comparisonNeverCrossesFilePagesOrChoosesBetweenDuplicateSentences() {
    String id = "d".repeat(64);
    String line = "Sensor gain is 7 dB.";
    insert(id, line + " " + line + " The other gain is 18 dB.", "The other sensor reads 16 dB.");
    var hit = search.search(owner, "sensor gain", id).get(0);
    assertEquals(line, search.extendRight(owner, hit, line, 220));
    assertEquals("missing", search.extendRight(owner, hit, "missing", 220));
    var q = new PaperQaService.Question("增益各为多少？", "antenna gain", A, false);
    assertEquals(TEXT, with((s, d) -> fail()).preview(owner, q).passages().get(0).excerpt());
  }

  @Test
  void pageTextReturnsOnlyTheRequestedPageAndIsNotCached() {
    String endpoint = "/api/papers/" + A + "/pages/2/text";
    client.get().uri(endpoint).exchange().expectStatus().isOk().expectHeader()
        .valueEquals("Cache-Control", "no-store").expectBody().jsonPath("$.text").isEqualTo(TEXT);
    papers.delete(owner, A);
    client.get().uri(endpoint).exchange().expectStatus().isNotFound();
  }

  @Test
  void historyShowsOnlyTheLatestTwentyInReverseOrder() {
    for (int i = 0; i < 22; i++) history.save(owner, "q" + i, "", "extract", TEXT, A, 2, TEXT);
    var rows = history.recent(owner, null);
    assertEquals(20, rows.size());
    assertEquals("q21", rows.get(0).question());
    assertEquals("q2", rows.get(19).question());
  }
}
