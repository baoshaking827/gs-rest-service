package com.example.restservice;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ConversationRepository {

  public record Conversation(UUID id, String title, long updatedAt) {}
  public record Turn(long id, String question, String answer, long createdAt) {}

  private final JdbcTemplate jdbc;

  public ConversationRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public boolean exists(UUID id) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM chat_conversation WHERE id = ?",
        Integer.class, id.toString()) > 0;
  }

  // Only hold a transaction while writing. The model call can take many seconds.
  @Transactional
  public UUID saveTurn(UUID conversationId, String question, String answer) {
    long now = System.currentTimeMillis();
    if (conversationId == null) {
      conversationId = UUID.randomUUID();
      int length = Math.min(40, question.codePointCount(0, question.length()));
      String title = question.substring(0, question.offsetByCodePoints(0, length));
      jdbc.update("INSERT INTO chat_conversation (id, title, updated_at) VALUES (?, ?, ?)",
          conversationId.toString(), title, now);
    } else {
      // A conversation deleted during a model call must not silently reappear.
      if (jdbc.queryForList("SELECT id FROM chat_conversation WHERE id = ? FOR UPDATE",
          String.class, conversationId.toString()).isEmpty()) {
        throw new ConversationNotFoundException();
      }
      jdbc.update("UPDATE chat_conversation SET updated_at = ? WHERE id = ?",
          now, conversationId.toString());
    }
    jdbc.update("""
        INSERT INTO chat_turn (conversation_id, question, answer, created_at)
        VALUES (?, ?, ?, ?)
        """, conversationId.toString(), question, answer, now);
    return conversationId;
  }

  public List<Conversation> recent(int limit, int offset) {
    return jdbc.query("""
        SELECT id, title, updated_at FROM chat_conversation
        ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?
        """, (rs, n) -> new Conversation(UUID.fromString(rs.getString("id")),
        rs.getString("title"), rs.getLong("updated_at")), limit, offset);
  }

  public List<Turn> turns(UUID id, long before, int limit) {
    return jdbc.query("""
        SELECT id, question, answer, created_at FROM chat_turn
        WHERE conversation_id = ? AND id < ? ORDER BY id DESC LIMIT ?
        """, (rs, n) -> new Turn(rs.getLong("id"), rs.getString("question"),
        rs.getString("answer"), rs.getLong("created_at")), id.toString(), before, limit);
  }

  public boolean delete(UUID id) {
    return jdbc.update("DELETE FROM chat_conversation WHERE id = ?", id.toString()) > 0;
  }
}
