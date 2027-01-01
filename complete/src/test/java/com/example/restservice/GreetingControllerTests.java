package com.example.restservice;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
public class GreetingControllerTests {

  private final RestTestClient restTestClient;

  @Autowired
  GreetingControllerTests(MockMvc mvc) {
    restTestClient = RestTestClient.bindTo(mvc).build();
  }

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
