package com.example.restservice;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ChatController {

  public record ChatRequest(String message, UUID conversationId) {}
  public record ChatResponse(String answer, UUID conversationId) {}
  public record ChatMode(boolean ai) {}

  private final ChatService chatService;
  private final ConversationRepository history;
  private final ChatMode mode;

  public ChatController(ChatService chatService, ConversationRepository history, Environment env) {
    this.chatService = chatService;
    this.history = history;
    this.mode = new ChatMode(env.acceptsProfiles(Profiles.of("ai")));
  }

  @GetMapping("/api/chat/mode")
  public ChatMode mode() {
    return mode;
  }

  @PostMapping("/api/chat")
  public ChatResponse chat(Principal user, @RequestBody ChatRequest request) {
    String message = request.message();
    if (message == null || message.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message 不能为空");
    }
    if (message.length() > 4000) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message 最多 4000 个字符");
    }
    if (request.conversationId() != null) {
      requireConversation(user.getName(), request.conversationId());
    }
    String question = message.strip();
    String answer = chatService.reply(question);
    UUID id = history.saveTurn(user.getName(), request.conversationId(), question, answer);
    return new ChatResponse(answer, id);
  }

  @GetMapping("/api/conversations")
  public List<ConversationRepository.Conversation> recent(Principal user,
      @RequestParam(defaultValue = "20") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    validateLimit(limit);
    if (offset < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    return history.recent(user.getName(), limit, offset);
  }

  @GetMapping("/api/conversations/{id}/turns")
  public List<ConversationRepository.Turn> turns(Principal user, @PathVariable UUID id,
      @RequestParam(required = false) Long before,
      @RequestParam(defaultValue = "20") int limit) {
    validateLimit(limit);
    if (before != null && before < 1) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    requireConversation(user.getName(), id);
    return history.turns(user.getName(), id, before == null ? Long.MAX_VALUE : before, limit);
  }

  @DeleteMapping("/api/conversations/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(Principal user, @PathVariable UUID id) {
    if (!history.delete(user.getName(), id)) {
      throw new ConversationNotFoundException();
    }
  }

  private void requireConversation(String owner, UUID id) {
    if (!history.exists(owner, id)) {
      throw new ConversationNotFoundException();
    }
  }

  private void validateLimit(int limit) {
    if (limit < 1 || limit > 100) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit 必须在 1 到 100 之间");
    }
  }
}
