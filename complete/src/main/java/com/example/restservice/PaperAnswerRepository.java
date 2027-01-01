package com.example.restservice;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class PaperAnswerRepository {
  public record Citation(String paperId, String fileName, int page, String excerpt) {}
  public record Entry(String question, String keywords, String mode, String answer,
                      Citation citation, long createdAt) {}

  private final JdbcTemplate jdbc;

  public PaperAnswerRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // Lock only after inference. A concurrent delete either wins here or cascades after commit.
  @Transactional
  public Entry save(String owner, String question, String keywords, String mode, String answer,
                    String paperId, int page, String excerpt) {
    var sources = jdbc.query("""
        SELECT p.file_name, g.content FROM paper p
        JOIN paper_page g ON g.owner_id = p.owner_id AND g.paper_id = p.id
        WHERE p.owner_id = ? AND p.id = ? AND g.page_no = ? FOR UPDATE
        """, (rs, i) -> new PaperRepository.Source(paperId, rs.getString(1), page, rs.getString(2)),
        owner, paperId, page);
    if (sources.isEmpty() || excerpt.isBlank() || !sources.get(0).content().contains(excerpt)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "原页已删除或引文无法核对，请刷新论文库。");
    }
    var citation = new Citation(paperId, sources.get(0).fileName(), page, excerpt);
    long now = System.currentTimeMillis();
    jdbc.update("""
        INSERT INTO paper_answer
          (owner_id, paper_id, page_no, question, keywords, answer, excerpt, answer_mode, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, owner, paperId, page, question, keywords, answer, excerpt, mode, now);
    return new Entry(question, keywords, mode, answer, citation, now);
  }

  public List<Entry> recent(String owner, String paperId) {
    String sql = """
        SELECT a.question, a.keywords, a.answer_mode, a.answer, a.paper_id,
               p.file_name, a.page_no, a.excerpt, a.created_at
        FROM paper_answer a JOIN paper p ON a.owner_id = p.owner_id AND a.paper_id = p.id
        WHERE a.owner_id = ?
        """ + (paperId == null ? "" : " AND a.paper_id = ?") + " ORDER BY a.id DESC LIMIT 20";
    return jdbc.query(sql, (rs, i) -> new Entry(rs.getString(1), rs.getString(2), rs.getString(3),
        rs.getString(4), new Citation(rs.getString(5), rs.getString(6), rs.getInt(7), rs.getString(8)),
        rs.getLong(9)), paperId == null ? new Object[]{owner} : new Object[]{owner, paperId});
  }
}
