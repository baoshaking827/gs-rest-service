package com.example.restservice;

import java.io.InterruptedIOException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("ai")
public class AiChatService implements ChatService, PaperAnswerModel {

  private final ChatClient client;

  public AiChatService(@Value("${OPENAI_API_KEY}") String apiKey,
                       @Value("${OPENAI_MODEL}") String model,
                       @Value("${chat.base-url:https://api.openai.com/v1}") String baseUrl) {
    var options = OpenAiChatOptions.builder()
        .apiKey(apiKey).model(model).baseUrl(baseUrl)
        .timeout(Duration.ofSeconds(20)).maxRetries(0).build();
    var chatModel = OpenAiChatModel.builder().options(options).build();
    this.client = ChatClient.create(chatModel);
  }

  @Override
  public String reply(String message) {
    return complete(client.prompt(message));
  }

  @Override
  public String generate(String instructions, String evidence) {
    var options = OpenAiChatOptions.builder().temperature(0.0).maxCompletionTokens(384);
    return complete(client.prompt().options(options).system(instructions).user(evidence));
  }

  private String complete(ChatClient.ChatClientRequestSpec prompt) {
    String answer;
    try {
      answer = prompt.call().content();
    } catch (RuntimeException error) {
      for (Throwable cause = error; cause != null; cause = cause.getCause()) {
        if (cause instanceof InterruptedIOException || cause instanceof HttpTimeoutException) {
          throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "模型响应超时");
        }
      }
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型调用失败");
    }
    if (answer == null || answer.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型未返回文本");
    }
    return answer;
  }
}
