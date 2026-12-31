package com.example.restservice;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiChatServiceTests {

  @Test
  void shouldSendPromptAndReadReplyFromLocalServer() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var request = new AtomicReference<String>();
    server.createContext("/v1/chat/completions", exchange -> {
      request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      byte[] response = """
          {"id":"chatcmpl-local","object":"chat.completion","created":1700000000,
           "model":"local-test","choices":[{"index":0,"finish_reason":"stop",
           "message":{"role":"assistant","content":"本地模拟回答"}}],
           "usage":{"prompt_tokens":1,"completion_tokens":2,"total_tokens":3}}
          """.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, response.length);
      try (var out = exchange.getResponseBody()) {
        out.write(response);
      }
    });
    server.start();
    try {
      String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
      var service = new AiChatService("local-test-only", "local-test", url);
      assertEquals("本地模拟回答", service.reply("Hello Spring"));
      assertTrue(request.get().contains("Hello Spring"));
      String evidence = "{\"question\":\"{untrusted}\",\"passages\":[]}";
      assertEquals("本地模拟回答", service.generate("system rules", evidence));
      var payload = JsonMapper.builder().build().readTree(request.get());
      assertEquals(0.0, payload.get("temperature").doubleValue());
      assertEquals(384, payload.get("max_completion_tokens").intValue());
      var messages = payload.get("messages");
      assertEquals(2, messages.size());
      assertEquals("system", messages.get(0).get("role").stringValue());
      assertEquals("system rules", messages.get(0).get("content").stringValue());
      assertEquals("user", messages.get(1).get("role").stringValue());
      assertEquals(evidence, messages.get(1).get("content").stringValue());
    } finally {
      server.stop(0);
    }
  }
}
