package com.example.restservice;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ChatController {

  public record ChatRequest(String message) {}
  public record ChatResponse(String answer) {}

  private final ChatService chatService;

  public ChatController(ChatService chatService) {
    this.chatService = chatService;
  }

  @PostMapping("/api/chat")
  public ChatResponse chat(@RequestBody ChatRequest request) {
    String message = request.message();
    if (message == null || message.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message 不能为空");
    }
    return new ChatResponse(chatService.reply(message.strip()));
  }
}
