package com.example.restservice;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PaperRepository {
  public record Paper(String id, String fileName, int pageCount, long importedAt) {}
  public record Page(int number, String content, Set<String> terms) {}
  public record Source(String id, String fileName, int page, String content) {}

  private final JdbcTemplate jdbc;

  public PaperRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Paper> list() {
    return jdbc.query("SELECT id, file_name, page_count, imported_at FROM paper ORDER BY imported_at DESC, id",
        (rs, i) -> new Paper(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getLong(4)));
  }

  public Optional<Paper> find(String id) {
    return jdbc.query("SELECT file_name, page_count, imported_at FROM paper WHERE id = ?",
        (rs, i) -> new Paper(id, rs.getString(1), rs.getInt(2), rs.getLong(3)), id).stream().findFirst();
  }

  public Optional<String> pageText(String id, int page) {
    return jdbc.query("SELECT content FROM paper_page WHERE paper_id = ? AND page_no = ?",
        (rs, i) -> rs.getString(1), id, page).stream().findFirst();
  }

  public Optional<byte[]> bytes(String id) {
    return jdbc.query("SELECT pdf FROM paper WHERE id = ?",
        (rs, i) -> rs.getBytes(1), id).stream().findFirst();
  }

  @Transactional
  public void save(Paper paper, byte[] data, List<Page> pages) {
    jdbc.update("INSERT INTO paper (id, file_name, page_count, imported_at, pdf) VALUES (?, ?, ?, ?, ?)",
        paper.id(), paper.fileName(), paper.pageCount(), paper.importedAt(), data);
    jdbc.batchUpdate("INSERT INTO paper_page (paper_id, page_no, content) VALUES (?, ?, ?)",
        pages, 50, (ps, page) -> {
          ps.setString(1, paper.id());
          ps.setInt(2, page.number());
          ps.setString(3, page.content());
        });
    for (Page page : pages) {
      if (!page.terms().isEmpty()) {
        jdbc.batchUpdate("INSERT INTO paper_term (term, paper_id, page_no) VALUES (?, ?, ?)",
            page.terms(), 500, (ps, term) -> {
              ps.setBytes(1, term.getBytes(StandardCharsets.UTF_8));
              ps.setString(2, paper.id());
              ps.setInt(3, page.number());
            });
      }
    }
  }

  public boolean delete(String id) {
    return jdbc.update("DELETE FROM paper WHERE id = ?", id) == 1;
  }

  public List<Source> candidates(Set<String> terms, String paperId) {
    List<Object> args = new ArrayList<>();
    terms.forEach(term -> args.add(term.getBytes(StandardCharsets.UTF_8)));
    String slots = String.join(",", Collections.nCopies(terms.size(), "?"));
    String filter = paperId == null ? "" : " AND paper_id = ?";
    if (paperId != null) args.add(paperId);
    String sql = """
        SELECT p.id, p.file_name, g.page_no, g.content
        FROM (SELECT DISTINCT paper_id, page_no FROM paper_term WHERE term IN (%s)%s) hits
        JOIN paper_page g ON g.paper_id = hits.paper_id AND g.page_no = hits.page_no
        JOIN paper p ON p.id = g.paper_id
        """.formatted(slots, filter);
    return jdbc.query(sql, (rs, i) ->
        new Source(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4)), args.toArray());
  }
}
