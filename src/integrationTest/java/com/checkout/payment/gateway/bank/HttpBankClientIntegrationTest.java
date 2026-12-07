package com.checkout.payment.gateway.bank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.checkout.payment.gateway.payment.CreatePaymentRequest;
import com.checkout.payment.gateway.payment.PaymentStatus;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class HttpBankClientIntegrationTest {
  private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();
  private static final AtomicInteger BANK_CALLS = new AtomicInteger();
  private static final AtomicReference<String> REQUEST_BODY = new AtomicReference<>();
  private static final AtomicReference<Duration> RESPONSE_DELAY =
      new AtomicReference<>(Duration.ZERO);
  private static final HttpServer BANK_SERVER = startBankServer();

  @Autowired BankClient bankClient;
  @Autowired ObjectMapper json;

  @DynamicPropertySource
  static void configureBankUrl(DynamicPropertyRegistry properties) {
    properties.add(
        "bank.payments-url",
        () -> "http://127.0.0.1:" + BANK_SERVER.getAddress().getPort() + "/payments");
  }

  @BeforeEach
  void resetBank() {
    BANK_CALLS.set(0);
    REQUEST_BODY.set(null);
    RESPONSE_DELAY.set(Duration.ZERO);
  }

  @AfterAll
  static void stopBank() {
    BANK_SERVER.stop(0);
    EXECUTOR.shutdownNow();
  }

  @Test
  void productionClientSendsTheBankPayload() {
    var request = new CreatePaymentRequest("2222405343240001", 4, 2099, "GBP", 2500L, "012");

    PaymentStatus decision = bankClient.authorize(request);

    assertThat(decision).isEqualTo(PaymentStatus.AUTHORIZED);
    assertThat(BANK_CALLS.get()).isEqualTo(1);
    assertThat(json.readTree(REQUEST_BODY.get()))
        .isEqualTo(
            json.readTree(
                """
            {"card_number":"2222405343240001","expiry_date":"04/2099",
             "currency":"GBP","amount":2500,"cvv":"012"}
            """));
  }

  @Test
  void productionReadTimeoutStopsTheCallWithoutRetrying() {
    RESPONSE_DELAY.set(Duration.ofSeconds(15));
    var request = new CreatePaymentRequest("2222405343240001", 4, 2099, "GBP", 2500L, "012");

    assertTimeoutPreemptively(
        Duration.ofSeconds(10),
        () -> {
          long started = System.nanoTime();

          Throwable failure = catchThrowable(() -> bankClient.authorize(request));
          Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

          assertThat(failure)
              .isInstanceOfSatisfying(
                  BankException.class,
                  error -> assertThat(error.getReason()).isEqualTo(BankException.Reason.TIMEOUT));
          assertThat(elapsed).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(8));
        });
    assertThat(BANK_CALLS.get()).isEqualTo(1);
  }

  private static HttpServer startBankServer() {
    try {
      var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/payments", HttpBankClientIntegrationTest::authorize);
      server.setExecutor(EXECUTOR);
      server.start();
      return server;
    } catch (IOException error) {
      throw new IllegalStateException("Cannot start the local test bank", error);
    }
  }

  private static void authorize(HttpExchange exchange) throws IOException {
    try {
      BANK_CALLS.incrementAndGet();
      REQUEST_BODY.set(
          new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      Thread.sleep(RESPONSE_DELAY.get());
      byte[] body = "{\"authorized\":true}".getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
    } finally {
      exchange.close();
    }
  }
}
