package com.checkout.payment.gateway.bank;

import com.checkout.payment.gateway.payment.CreatePaymentRequest;
import com.checkout.payment.gateway.payment.PaymentStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

@Component
public class HttpBankClient implements BankClient {
  private final RestClient restClient;
  private final String paymentsUrl;

  private record AuthorizationRequest(
      @JsonProperty("card_number") String cardNumber,
      @JsonProperty("expiry_date") String expiryDate,
      String currency,
      long amount,
      String cvv) {
    @Override
    public String toString() {
      return "AuthorizationRequest[redacted]";
    }
  }

  public HttpBankClient(RestClient restClient, @Value("${bank.payments-url}") String paymentsUrl) {
    this.restClient = restClient;
    this.paymentsUrl = paymentsUrl;
  }

  @Override
  public PaymentStatus authorize(CreatePaymentRequest request) {
    String expiry =
        String.format(Locale.ROOT, "%02d/%04d", request.expiryMonth(), request.expiryYear());
    var body =
        new AuthorizationRequest(
            request.cardNumber(), expiry, request.currency(), request.amount(), request.cvv());
    try {
      JsonNode reply =
          restClient.post().uri(paymentsUrl).body(body).retrieve().body(JsonNode.class);
      if (reply == null || !reply.path("authorized").isBoolean()) {
        throw BankException.invalidResponse();
      }
      return reply.get("authorized").booleanValue()
          ? PaymentStatus.AUTHORIZED
          : PaymentStatus.DECLINED;
    } catch (ResourceAccessException ex) {
      if (ex.contains(SocketTimeoutException.class) || ex.contains(HttpTimeoutException.class)) {
        throw BankException.timeout();
      }
      throw BankException.unavailable();
    } catch (RestClientResponseException ex) {
      int status = ex.getStatusCode().value();
      if (status == HttpStatus.GATEWAY_TIMEOUT.value()) {
        throw BankException.timeout();
      }
      if (status == HttpStatus.SERVICE_UNAVAILABLE.value()
          || status == HttpStatus.TOO_MANY_REQUESTS.value()) {
        throw BankException.unavailable();
      }
      throw BankException.invalidResponse();
    } catch (RestClientException ex) {
      throw BankException.invalidResponse();
    }
  }
}
