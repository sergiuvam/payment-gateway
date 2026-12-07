package com.checkout.payment.gateway.payment.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest
@Import(PaymentControllerIntegrationTest.BankTestConfiguration.class)
@AutoConfigureMockMvc
class PaymentControllerIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired MockRestServiceServer bank;

  @TestConfiguration(proxyBeanMethods = false)
  static class BankTestConfiguration {
    private final RestClient.Builder builder = RestClient.builder();

    @Bean
    MockRestServiceServer bankServer() {
      return MockRestServiceServer.bindTo(builder).build();
    }

    @Bean
    @Primary
    RestClient bankRestClient(MockRestServiceServer bankServer) {
      return builder.build();
    }
  }

  @BeforeEach
  void resetBank() {
    bank.reset();
  }

  @AfterEach
  void verifyBankCalls() {
    bank.verify();
  }

  private ObjectNode validPaymentRequest() {
    return json.createObjectNode()
        .put("card_number", "2222405343240001")
        .put("expiry_month", 4)
        .put("expiry_year", 2099)
        .put("currency", "GBP")
        .put("amount", 2500)
        .put("cvv", "012");
  }

  private ResultActions submitPayment(String body) throws Exception {
    return mvc.perform(
        post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(body));
  }

  @ParameterizedTest
  @CsvSource({"true,Authorized", "false,Declined"})
  void recordsBankDecisionAndRetrievesMaskedPayment(boolean approved, String statusName)
      throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(
            org.springframework.test.web.client.match.MockRestRequestMatchers.content()
                .json(
                    """
            {"card_number":"2222405343240001","expiry_date":"04/2099",
             "currency":"GBP","amount":2500,"cvv":"012"}
            """,
                    JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"authorized\":" + approved + "}", MediaType.APPLICATION_JSON));

    ResultActions creationResult = submitPayment(validPaymentRequest().toString());

    MvcResult created = creationResult.andExpect(status().isCreated()).andReturn();
    JsonNode saved = json.readTree(created.getResponse().getContentAsString());
    String id = saved.required("id").asString();
    UUID.fromString(id);
    assertThat(created.getResponse().getHeader("Location"))
        .isEqualTo("http://localhost/api/v1/payments/" + id);
    String expected =
        """
        {"id":"%s","status":"%s","card_number_last_four":"0001","expiry_month":4,
         "expiry_year":2099,"currency":"GBP","amount":2500}
        """
            .formatted(id, statusName);
    assertThat(saved).isEqualTo(json.readTree(expected));
    assertThat(created.getResponse().getContentAsString())
        .doesNotContain("2222405343240001", "cvv");

    ResultActions lookupResult = mvc.perform(get("/api/v1/payments/" + id));

    lookupResult
        .andExpect(status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .json(expected, JsonCompareMode.STRICT));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"card_number", "expiry_month", "expiry_year", "currency", "amount", "cvv"})
  void missingFieldIsRejectedBeforeCallingBank(String field) throws Exception {
    ObjectNode body = validPaymentRequest();
    body.remove(field);

    ResultActions result = submitPayment(body.toString());

    JsonNode problem = assertRejected(result, "INVALID_PAYMENT");
    assertThat(problem.required("detail").asString()).isEqualTo(field + " is required");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"card_number", "expiry_month", "expiry_year", "currency", "amount", "cvv"})
  void nullFieldIsRejectedBeforeCallingBank(String field) throws Exception {
    ObjectNode body = validPaymentRequest();
    body.putNull(field);

    ResultActions result = submitPayment(body.toString());

    JsonNode problem = assertRejected(result, "INVALID_PAYMENT");
    assertThat(problem.required("detail").asString()).isEqualTo(field + " is required");
  }

  @Test
  void multipleInvalidFieldsReturnDeterministicSafeProblemBeforeCallingBank() throws Exception {
    ObjectNode body =
        validPaymentRequest()
            .put("card_number", "222240534324000x")
            .put("currency", "JPY")
            .put("amount", 0);

    ResultActions result = submitPayment(body.toString());

    JsonNode problem = assertRejected(result, "INVALID_PAYMENT");
    assertThat(problem.required("detail").asString())
        .isEqualTo("amount must be a positive integer in minor units");
    assertThat(problem.toString()).doesNotContain("222240534324000x", "JPY");
  }

  @ParameterizedTest
  @CsvSource({
    "card_number,222240534324000x,card_number must contain 14 to 19 digits",
    "cvv,01234,cvv must contain 3 or 4 digits"
  })
  void rejectedValuesAreExcludedFromValidationProblem(String field, String value, String detail)
      throws Exception {
    ObjectNode body = validPaymentRequest().put(field, value);

    ResultActions result = submitPayment(body.toString());

    JsonNode problem = assertRejected(result, "INVALID_PAYMENT");
    assertThat(problem.required("detail").asString()).isEqualTo(detail);
    assertThat(problem.toString()).doesNotContain(value);
  }

  static Stream<Arguments> invalidFields() {
    return Stream.of(
        Arguments.of("card_number", "\"123\""),
        Arguments.of("card_number", "\"12345678901234x\""),
        Arguments.of("card_number", "\"12345678901234567890\""),
        Arguments.of("expiry_month", "13"),
        Arguments.of("expiry_month", "0"),
        Arguments.of("expiry_year", "2001"),
        Arguments.of("currency", "\"JPY\""),
        Arguments.of("amount", "0"),
        Arguments.of("cvv", "\"12\""),
        Arguments.of("cvv", "\"12x\""));
  }

  @ParameterizedTest
  @MethodSource("invalidFields")
  void invalidFieldIsRejectedBeforeCallingBank(String field, String value) throws Exception {
    ObjectNode body = validPaymentRequest();
    body.set(field, json.readTree(value));

    ResultActions result = submitPayment(body.toString());

    assertRejected(result, "INVALID_PAYMENT");
  }

  static Stream<Arguments> invalidFieldTypes() {
    return Stream.of(
        Arguments.of("expiry_month", "1.5"),
        Arguments.of("expiry_month", "\"4\""),
        Arguments.of("expiry_year", "2099.5"),
        Arguments.of("expiry_year", "\"2099\""),
        Arguments.of("expiry_year", "2147483648"),
        Arguments.of("amount", "2.5"),
        Arguments.of("amount", "\"25\""),
        Arguments.of("amount", "9223372036854775808"),
        Arguments.of("amount", "true"),
        Arguments.of("card_number", "2222405343240001"),
        Arguments.of("cvv", "123"));
  }

  @ParameterizedTest
  @MethodSource("invalidFieldTypes")
  void invalidFieldTypeIsRejectedBeforeCallingBank(String field, String value) throws Exception {
    ObjectNode body = validPaymentRequest();
    body.set(field, json.readTree(value));

    ResultActions result = submitPayment(body.toString());

    JsonNode problem = assertRejected(result, "INVALID_REQUEST_BODY");
    assertThat(problem.required("detail").asString()).startsWith(field + " must be");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "{", "null", "[]", "true"})
  void malformedRequestBodyIsRejectedBeforeCallingBank(String body) throws Exception {
    ResultActions result = submitPayment(body);

    JsonNode problem = assertRejected(result, "INVALID_REQUEST_BODY");
    assertThat(problem.required("detail").asString())
        .isEqualTo("Request body must be valid JSON with the documented field types");
  }

  private JsonNode assertRejected(ResultActions result, String code) throws Exception {
    return assertProblem(result, HttpStatus.BAD_REQUEST, code, "Rejected");
  }

  @ParameterizedTest
  @ValueSource(ints = {429, 503})
  void unavailableBankReturns503WithoutRetrying(int statusCode) throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andRespond(withStatus(HttpStatus.valueOf(statusCode)));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertBankFailure(
        result,
        HttpStatus.SERVICE_UNAVAILABLE,
        "BANK_UNAVAILABLE",
        "Bank unavailable; payment outcome unknown");
  }

  static Stream<IOException> bankTimeouts() {
    var connectTimeout = new HttpConnectTimeoutException("Connect timed out");
    connectTimeout.initCause(new ConnectException("Connection attempt expired"));
    return Stream.of(
        new SocketTimeoutException(),
        new HttpTimeoutException("Request timed out"),
        connectTimeout,
        new IOException("I/O failed", new SocketTimeoutException()));
  }

  @ParameterizedTest
  @MethodSource("bankTimeouts")
  void timeoutReturns504WithoutRetrying(IOException timeout) throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments")).andRespond(withException(timeout));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertBankFailure(
        result,
        HttpStatus.GATEWAY_TIMEOUT,
        "BANK_TIMEOUT",
        "Bank authorization timed out; payment outcome unknown");
  }

  @Test
  void connectionFailureReturns503WithoutRetrying() throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andRespond(withException(new ConnectException("Connection refused")));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertBankFailure(
        result,
        HttpStatus.SERVICE_UNAVAILABLE,
        "BANK_UNAVAILABLE",
        "Bank unavailable; payment outcome unknown");
  }

  @Test
  void bankGatewayTimeoutReturns504WithoutRetrying() throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertBankFailure(
        result,
        HttpStatus.GATEWAY_TIMEOUT,
        "BANK_TIMEOUT",
        "Bank authorization timed out; payment outcome unknown");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "null",
        "{}",
        "[]",
        "true",
        "not json",
        "{\"authorized\":",
        "{\"authorized\":null}",
        "{\"authorized\":\"true\"}",
        "{\"authorized\":\"false\"}",
        "{\"authorized\":1}",
        "{\"authorized\":[]}"
      })
  void malformedBankResponseReturns502WithoutRetrying(String responseBody) throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertInvalidBankResponse(result);
  }

  @ParameterizedTest
  @ValueSource(ints = {400, 500})
  void unexpectedBankHttpErrorReturns502WithoutRetrying(int statusCode) throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andRespond(
            withStatus(HttpStatus.valueOf(statusCode))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"card_number\":\"2222405343240001\",\"cvv\":\"012\"}"));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertInvalidBankResponse(result);
  }

  @Test
  void unsupportedBankResponseMediaTypeReturns502() throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andRespond(withSuccess("{\"authorized\":true}", MediaType.TEXT_HTML));

    ResultActions result = submitPayment(validPaymentRequest().toString());

    assertInvalidBankResponse(result);
  }

  private void assertInvalidBankResponse(ResultActions result) throws Exception {
    assertBankFailure(
        result,
        HttpStatus.BAD_GATEWAY,
        "BANK_INVALID_RESPONSE",
        "Invalid bank response; payment outcome unknown");
  }

  private void assertBankFailure(
      ResultActions result, HttpStatus expectedStatus, String code, String detail)
      throws Exception {
    JsonNode problem = assertProblem(result, expectedStatus, code, null);
    assertThat(problem.required("detail").asString()).isEqualTo(detail);
  }

  private JsonNode assertProblem(
      ResultActions action, HttpStatus expectedStatus, String code, String paymentStatus)
      throws Exception {
    MvcResult result =
        action
            .andExpect(status().is(expectedStatus.value()))
            .andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                    .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andReturn();
    JsonNode problem = json.readTree(result.getResponse().getContentAsString());
    assertThat(problem.required("type").asString()).isEqualTo("about:blank");
    assertThat(problem.required("title").asString()).isEqualTo(expectedStatus.getReasonPhrase());
    assertThat(problem.required("status").intValue()).isEqualTo(expectedStatus.value());
    assertThat(problem.required("detail").asString()).isNotBlank();
    assertThat(problem.required("code").asString()).isEqualTo(code);
    if (paymentStatus == null) {
      assertThat(problem.has("payment_status")).isFalse();
    } else {
      assertThat(problem.required("payment_status").asString()).isEqualTo(paymentStatus);
    }
    assertThat(problem.size()).isEqualTo(paymentStatus == null ? 5 : 6);
    assertThat(result.getResponse().getHeader("Location")).isNull();
    assertThat(result.getResponse().getContentAsString()).doesNotContain("2222405343240001");
    return problem;
  }

  @Test
  void malformedPaymentIdReturns400() throws Exception {
    ResultActions result = mvc.perform(get("/api/v1/payments/not-a-uuid"));

    JsonNode problem = assertProblem(result, HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_ID", null);
    assertThat(problem.required("detail").asString()).isEqualTo("paymentId must be a valid UUID");
  }

  @Test
  void unsupportedMethodReturnsProblemAndPreservesAllowHeader() throws Exception {
    ResultActions result = mvc.perform(put("/api/v1/payments"));

    JsonNode problem =
        assertProblem(result, HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", null);
    assertThat(problem.required("detail").asString())
        .isEqualTo("This HTTP method is not supported for this resource");
    assertThat(result.andReturn().getResponse().getHeader("Allow")).contains("POST");
  }

  @Test
  void unsupportedContentTypeReturnsProblem() throws Exception {
    ResultActions result =
        mvc.perform(post("/api/v1/payments").contentType(MediaType.TEXT_PLAIN).content("not JSON"));

    JsonNode problem =
        assertProblem(result, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", null);
    assertThat(problem.required("detail").asString())
        .isEqualTo("Content-Type must be application/json");
  }

  @Test
  void unsupportedAcceptReturnsProblem() throws Exception {
    UUID paymentId = UUID.randomUUID();

    ResultActions result =
        mvc.perform(get("/api/v1/payments/" + paymentId).accept(MediaType.APPLICATION_XML));

    assertProblem(result, HttpStatus.NOT_ACCEPTABLE, "NOT_ACCEPTABLE", null);
  }

  @Test
  void unknownRouteReturnsProblem() throws Exception {
    ResultActions result = mvc.perform(get("/api/v1/no-such-resource"));

    JsonNode problem = assertProblem(result, HttpStatus.NOT_FOUND, "NOT_FOUND", null);
    assertThat(problem.required("detail").asString())
        .isEqualTo("The requested resource was not found");
  }

  @Test
  void unexpectedFailureReturnsSafeProblem() throws Exception {
    bank.expect(requestTo("http://localhost:8080/payments"))
        .andRespond(
            request -> {
              throw new IllegalStateException("card_number=2222405343240001 cvv=012");
            });

    ResultActions result = submitPayment(validPaymentRequest().toString());

    JsonNode problem =
        assertProblem(result, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", null);
    assertThat(problem.required("detail").asString())
        .isEqualTo("An unexpected server error occurred");
  }

  @Test
  void openApiDescribesThePublicContract() throws Exception {
    ResultActions response = mvc.perform(get("/v3/api-docs"));

    MvcResult result = response.andExpect(status().isOk()).andReturn();
    JsonNode specification = json.readTree(result.getResponse().getContentAsString());
    assertThat(specification.at("/info/version").asString()).isEqualTo("v1");
    JsonNode paths = specification.required("paths");
    assertThat(paths.has("/payments")).isFalse();
    assertThat(paths.has("/payments/{paymentId}")).isFalse();
    JsonNode createResponses =
        paths.required("/api/v1/payments").required("post").required("responses");
    JsonNode createSuccess = createResponses.required("201");
    assertThat(createResponses.has("200")).isFalse();
    assertThat(createSuccess.at("/headers/Location").isMissingNode()).isFalse();
    assertThat(createSuccess.at("/content/application~1json/schema/$ref").asString())
        .isEqualTo("#/components/schemas/Payment");
    for (String code : List.of("400", "406", "415", "500", "502", "503", "504")) {
      assertThat(
              createResponses
                  .required(code)
                  .at("/content/application~1problem+json/schema/$ref")
                  .asString())
          .isEqualTo("#/components/schemas/ApiProblemDetail");
    }
    JsonNode getResponses =
        paths.required("/api/v1/payments/{paymentId}").required("get").required("responses");
    assertThat(getResponses.required("200").at("/content/application~1json/schema/$ref").asString())
        .isEqualTo("#/components/schemas/Payment");
    assertThat(getResponses.has("404")).isTrue();
    for (String code : List.of("400", "404", "406", "500")) {
      assertThat(
              getResponses
                  .required(code)
                  .at("/content/application~1problem+json/schema/$ref")
                  .asString())
          .isEqualTo("#/components/schemas/ApiProblemDetail");
    }
    for (String code : List.of("502", "503", "504")) {
      assertThat(getResponses.has(code)).isFalse();
    }
    JsonNode problemSchema = specification.at("/components/schemas/ApiProblemDetail");
    assertThat(problemSchema.required("properties").has("properties")).isFalse();
    assertThat(problemSchema.at("/properties/code/type").asString()).isEqualTo("string");
    assertThat(problemSchema.at("/properties/status/type").asString()).isEqualTo("integer");
    assertThat(problemSchema.at("/properties/payment_status/enum").toString())
        .isEqualTo("[\"Rejected\"]");
    JsonNode schema = specification.at("/components/schemas/Payment");
    assertThat(schema.required("properties").has("card_number_last_four")).isTrue();
    assertThat(schema.required("properties").has("cardNumberLastFour")).isFalse();
    assertThat(schema.at("/properties/status/enum").toString())
        .isEqualTo("[\"Authorized\",\"Declined\"]");
  }

  @Test
  void unknownPaymentIdReturns404() throws Exception {
    UUID paymentId = UUID.randomUUID();

    ResultActions result = mvc.perform(get("/api/v1/payments/" + paymentId));

    JsonNode problem = assertProblem(result, HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", null);
    assertThat(problem.required("detail").asString()).isEqualTo("Payment not found");
  }
}
