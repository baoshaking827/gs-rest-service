package com.example.restservice;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureRestTestClient
public class GreetingControllerTests {

  @Autowired
  private RestTestClient restTestClient;

  @Test
  public void noParamGreetingShouldReturnDefaultMessage() throws Exception {

    this.restTestClient.get().uri("/greeting")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.content").isEqualTo("Hello, World!");
  }

  @Test
  public void paramGreetingShouldReturnTailoredMessage() throws Exception {

    this.restTestClient.get()
        .uri(uri -> uri.path("/greeting").queryParam("name", "Spring Community").build())
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.content").isEqualTo("Hello, Spring Community!");
  }

  @Test
  void blankNameShouldUseDefault() {
    restTestClient.get()
        .uri(uri -> uri.path("/greeting").queryParam("name", "   ").build())
        .exchange()
        .expectStatus().isOk()
        .expectBody().jsonPath("$.content").isEqualTo("Hello, World!");
  }

  @Test
  void nameShouldBeStripped() {
    restTestClient.get()
        .uri(uri -> uri.path("/greeting").queryParam("name", "  Ada  ").build())
        .exchange()
        .expectStatus().isOk()
        .expectBody().jsonPath("$.content").isEqualTo("Hello, Ada!");
  }
}
