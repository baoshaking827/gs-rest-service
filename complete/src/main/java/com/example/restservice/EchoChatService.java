package com.example.restservice;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("!ai")
public class EchoChatService implements ChatService {

  @Override
  public String reply(String message) {
    return "收到：" + message;
  }
}
