package com.example.restservice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:papers;MODE=MySQL")
@ActiveProfiles("test")
class PaperTests {
  @Autowired PaperService service;
  @Autowired PaperRepository repo;
  @Autowired PaperSearch search;
  @Autowired JdbcTemplate jdbc;
  private final String owner = java.util.UUID.randomUUID().toString();

  @BeforeEach
  void clearTestLibrary() throws Exception {
    try (var connection = jdbc.getDataSource().getConnection()) {
      assertEquals("jdbc:h2:mem:papers", connection.getMetaData().getURL());
    }
    jdbc.update("DELETE FROM paper");
    jdbc.update("INSERT INTO app_user (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
        owner, owner.replace("-", ""), "fixture", 0);
  }

  private byte[] pdf(boolean encrypted, String... lines) throws IOException {
    try (var doc = new PDDocument()) {
      for (String line : lines) {
        PDPage page = new PDPage();
        doc.addPage(page);
        if (line.isEmpty()) continue;
        try (var stream = new PDPageContentStream(doc, page)) {
          stream.beginText();
          stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
          stream.newLineAtOffset(32, 700);
          stream.showText(line);
          stream.endText();
        }
      }
      if (encrypted) doc.protect(new StandardProtectionPolicy("test", "sample", new AccessPermission()));
      var bytes = new ByteArrayOutputStream();
      doc.save(bytes);
      return bytes.toByteArray();
    }
  }

  private MockMultipartFile upload(String name, byte[] data) {
    return new MockMultipartFile("file", name, "application/pdf", data);
  }

  private int rows(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  @Test
  void keepsBlankPageAndRendersCorrectFilePage() throws Exception {
    byte[] data = pdf(false, "abstract", "", "Adaptive beamforming");
    var paper = service.upload(owner, upload("A.pdf", data)).paper();
    assertEquals(3, paper.pageCount());
    assertEquals(3, rows("paper_page"));
    var hit = search.search(owner, "beamforming", null).get(0);
    assertEquals(3, hit.page());
    assertEquals("Adaptive beamforming", hit.snippet());
    assertArrayEquals(data, service.original(owner, paper.id()));
    assertEquals(0x89, service.preview(owner, paper.id(), 3)[0] & 255);
    assertEquals(404, assertThrows(ResponseStatusException.class,
        () -> service.preview(owner, paper.id(), 4)).getStatusCode().value());
  }

  @Test
  void renamingTheSameFileDoesNotDuplicateItsIndex() throws Exception {
    byte[] bytes = pdf(false, "Radar radar radar");
    var first = service.upload(owner, upload("a.pdf", bytes));
    var second = service.upload(owner, upload("b.PDF", bytes));
    assertFalse(first.duplicate());
    assertTrue(second.duplicate());
    assertEquals(first.paper(), second.paper());
    assertEquals(1, rows("paper"));
    assertEquals(1, rows("paper_page"));
    assertEquals(1, rows("paper_term"));
  }

  @Test
  void concurrentImportsCommitOnlyOneIndex() throws Exception {
    var file = upload("parallel.pdf", pdf(false, "multicarrier OFDM"));
    var pool = Executors.newFixedThreadPool(2);
    try {
      var a = pool.submit(() -> service.upload(owner, file));
      var b = pool.submit(() -> service.upload(owner, file));
      assertNotEquals(a.get(10, TimeUnit.SECONDS).duplicate(), b.get(10, TimeUnit.SECONDS).duplicate());
      assertEquals(1, rows("paper"));
      assertEquals(2, rows("paper_term"));
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void rejectsEmptySpoofedCorruptEncryptedAndTextlessFiles() throws Exception {
    for (var file : List.of(upload("empty.pdf", new byte[0]), upload("wrong.txt", pdf(false, "x")),
        upload("spoof.pdf", "invalid".getBytes()), upload("broken.pdf", "%PDF-invalid".getBytes()),
        new MockMultipartFile("file", "a.pdf", "text/plain", pdf(false, "ok")),
        upload("encrypted.pdf", pdf(true, "hidden")), upload("blank.pdf", pdf(false, "")))) {
      assertEquals(400, assertThrows(ResponseStatusException.class,
          () -> service.upload(owner, file)).getStatusCode().value());
    }
    assertEquals(0, rows("paper"));
  }

  @Test
  void acceptsGenericMultipartTypesOnlyForActualPdfs() throws Exception {
    for (String type : new String[]{null, "application/octet-stream"}) {
      var valid = new MockMultipartFile("file", "model.pdf", type, pdf(false, "detector"));
      assertEquals(1, service.upload(owner, valid).paper().pageCount());
      var fake = new MockMultipartFile("file", "fake.pdf", type, new byte[]{1});
      assertThrows(ResponseStatusException.class, () -> service.upload(owner, fake));
    }
  }

  @Test
  void limitsBytesAndPages() throws Exception {
    assertEquals(413, assertThrows(ResponseStatusException.class,
        () -> service.upload(owner, upload("big.pdf", new byte[12 * 1024 * 1024 + 1]))).getStatusCode().value());
    byte[] many = pdf(false, java.util.Collections.nCopies(201, "").toArray(String[]::new));
    assertThrows(ResponseStatusException.class, () -> service.upload(owner, upload("many.pdf", many)));
  }

  @Test
  void ranksDistinctTermsAndSupportsPaperFilter() throws Exception {
    var a = service.upload(owner, upload("a.pdf", pdf(false, "Noise Noise Noise"))).paper();
    service.upload(owner, upload("b.pdf", pdf(false, "noise measured in white light", "white noise")));
    var hits = search.search(owner, "What is WHITE noise?", null);
    assertEquals(3, hits.size());
    assertEquals("white noise", hits.get(0).snippet());
    assertEquals(2, hits.get(0).matches());
    assertEquals(1, search.search(owner, "noise", a.id()).size());
    assertTrue(search.search(owner, "antenna", null).isEmpty());
  }

  @Test
  void findsChinesePairsAndDoesNotCrossPages() {
    var paper = new PaperRepository.Paper("a".repeat(64), "通信.pdf", 2, 1);
    String a = "信号功率", b = "噪声强度";
    repo.save(owner, paper, new byte[]{1}, List.of(new PaperRepository.Page(1, a, PaperSearch.terms(a)),
        new PaperRepository.Page(2, b, PaperSearch.terms(b))));
    assertEquals(2, search.search(owner, "如何测量噪声？", null).get(0).page());
    assertTrue(search.search(owner, "率噪", null).isEmpty());
  }

  @Test
  void rejectsMissingPaperAndUnusableQueries() {
    for (String q : List.of(" ", "???", "the", "x".repeat(301))) {
      assertThrows(ResponseStatusException.class, () -> search.search(owner, q, null));
    }
    assertEquals(404, assertThrows(ResponseStatusException.class,
        () -> search.search(owner, "radar", "bad-id")).getStatusCode().value());
  }

  @Test
  void failedPostingRollsBackAllThreeTables() {
    var paper = new PaperRepository.Paper("b".repeat(64), "test.pdf", 2, 1);
    var first = new PaperRepository.Page(1, "good", Set.of("good"));
    var broken = new PaperRepository.Page(2, "bad", Set.of("x".repeat(257)));
    assertThrows(DataIntegrityViolationException.class,
        () -> repo.save(owner, paper, new byte[]{1}, List.of(first, broken)));
    assertEquals(0, rows("paper"));
    assertEquals(0, rows("paper_page"));
    assertEquals(0, rows("paper_term"));
  }
}
