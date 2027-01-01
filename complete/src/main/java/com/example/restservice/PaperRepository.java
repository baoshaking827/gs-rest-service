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

  public List<Paper> list(String owner) {
    return jdbc.query("""
        SELECT id, file_name, page_count, imported_at FROM paper
        WHERE owner_id = ? ORDER BY imported_at DESC, id
        """, (rs, i) -> new Paper(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getLong(4)), owner);
  }

  public Optional<Paper> find(String owner, String id) {
    return jdbc.query("SELECT file_name, page_count, imported_at FROM paper WHERE owner_id = ? AND id = ?",
        (rs, i) -> new Paper(id, rs.getString(1), rs.getInt(2), rs.getLong(3)), owner, id).stream().findFirst();
  }

  public Optional<String> pageText(String owner, String id, int page) {
    return jdbc.query("SELECT content FROM paper_page WHERE owner_id = ? AND paper_id = ? AND page_no = ?",
        (rs, i) -> rs.getString(1), owner, id, page).stream().findFirst();
  }

  public Optional<byte[]> bytes(String owner, String id) {
    return jdbc.query("SELECT pdf FROM paper WHERE owner_id = ? AND id = ?",
        (rs, i) -> rs.getBytes(1), owner, id).stream().findFirst();
  }

  @Transactional
  public void save(String owner, Paper paper, byte[] data, List<Page> pages) {
    jdbc.update("""
        INSERT INTO paper (owner_id, id, file_name, page_count, imported_at, pdf)
        VALUES (?, ?, ?, ?, ?, ?)
        """, owner, paper.id(), paper.fileName(), paper.pageCount(), paper.importedAt(), data);
    jdbc.batchUpdate("INSERT INTO paper_page (owner_id, paper_id, page_no, content) VALUES (?, ?, ?, ?)",
        pages, 50, (ps, page) -> {
          ps.setString(1, owner);
          ps.setString(2, paper.id());
          ps.setInt(3, page.number());
          ps.setString(4, page.content());
        });
    for (Page page : pages) {
      if (!page.terms().isEmpty()) {
        jdbc.batchUpdate("INSERT INTO paper_term (owner_id, term, paper_id, page_no) VALUES (?, ?, ?, ?)",
            page.terms(), 500, (ps, term) -> {
              ps.setString(1, owner);
              ps.setBytes(2, term.getBytes(StandardCharsets.UTF_8));
              ps.setString(3, paper.id());
              ps.setInt(4, page.number());
            });
      }
    }
  }

  public boolean delete(String owner, String id) {
    return jdbc.update("DELETE FROM paper WHERE owner_id = ? AND id = ?", owner, id) == 1;
  }

  public List<Source> candidates(String owner, Set<String> terms, String paperId) {
    List<Object> args = new ArrayList<>();
    args.add(owner);
    terms.forEach(term -> args.add(term.getBytes(StandardCharsets.UTF_8)));
    String slots = String.join(",", Collections.nCopies(terms.size(), "?"));
    String filter = paperId == null ? "" : " AND paper_id = ?";
    if (paperId != null) args.add(paperId);
    // Two accounts may own the same PDF. Keep owner_id through all joins, even in whole-library search.
    String sql = """
        SELECT p.id, p.file_name, g.page_no, g.content
        FROM (SELECT DISTINCT owner_id, paper_id, page_no FROM paper_term
              WHERE owner_id = ? AND term IN (%s)%s) hits
        JOIN paper_page g ON g.owner_id = hits.owner_id AND g.paper_id = hits.paper_id AND g.page_no = hits.page_no
        JOIN paper p ON p.owner_id = g.owner_id AND p.id = g.paper_id
        """.formatted(slots, filter);
    return jdbc.query(sql, (rs, i) ->
        new Source(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4)), args.toArray());
  }
}
