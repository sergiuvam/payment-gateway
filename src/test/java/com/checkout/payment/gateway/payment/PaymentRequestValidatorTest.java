package com.checkout.payment.gateway.payment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PaymentRequestValidatorTest {
  private static final ValidatorFactory VALIDATOR_FACTORY =
      Validation.buildDefaultValidatorFactory();
  private final PaymentRequestValidator decemberValidator =
      new PaymentRequestValidator(
          VALIDATOR_FACTORY.getValidator(),
          Clock.fixed(Instant.parse("2026-12-31T23:59:59Z"), ZoneOffset.UTC));
  private final PaymentRequestValidator juneValidator =
      new PaymentRequestValidator(
          VALIDATOR_FACTORY.getValidator(),
          Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneOffset.UTC));

  @AfterAll
  static void closeValidatorFactory() {
    VALIDATOR_FACTORY.close();
  }

  @Test
  void acceptsNextMonthAcrossYearBoundary() {
    var request = new CreatePaymentRequest("01234567890123", 1, 2027, "EUR", 1L, "0000");

    assertThatCode(() -> decemberValidator.validate(request)).doesNotThrowAnyException();
  }

  @Test
  void rejectsCurrentExpiryMonthUnderFutureMonthRule() {
    var request = new CreatePaymentRequest("1234567890123456789", 12, 2026, "USD", 1L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class)
        .hasMessage("expiry_month and expiry_year must form a future month");
  }

  @Test
  void acceptsMaximumFieldValues() {
    var request =
        new CreatePaymentRequest("1234567890123456789", 12, 9999, "USD", Long.MAX_VALUE, "0000");

    assertThatCode(() -> decemberValidator.validate(request)).doesNotThrowAnyException();
  }

  @Test
  void acceptsFutureMonthInCurrentYear() {
    var request = new CreatePaymentRequest("2222405343240001", 7, 2026, "GBP", 2500L, "012");

    assertThatCode(() -> juneValidator.validate(request)).doesNotThrowAnyException();
  }

  @Test
  void rejectsPastMonthInCurrentYear() {
    var request = new CreatePaymentRequest("2222405343240001", 5, 2026, "GBP", 2500L, "012");

    assertThatThrownBy(() -> juneValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class)
        .hasMessage("expiry_month and expiry_year must form a future month");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "1234567890123", "١٢٣٤٥٦٧٨٩٠١٢٣٤"})
  void rejectsInvalidCardNumbers(String cardNumber) {
    var request = new CreatePaymentRequest(cardNumber, 1, 2027, "GBP", 2500L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class);
  }

  @ParameterizedTest
  @ValueSource(ints = {999, 10000})
  void rejectsYearsOutsideFourDigitRange(int expiryYear) {
    var request = new CreatePaymentRequest("2222405343240001", 1, expiryYear, "GBP", 2500L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class)
        .hasMessage("expiry_year must be a four-digit year");
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 13})
  void rejectsMonthsOutsideValidRange(int expiryMonth) {
    var request = new CreatePaymentRequest("2222405343240001", expiryMonth, 2027, "GBP", 1L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class)
        .hasMessage("expiry_month must be between 1 and 12");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "gbp", " GBP", "GBP ", "GB", "GBPP"})
  void rejectsInvalidCurrencyCodes(String currency) {
    var request = new CreatePaymentRequest("2222405343240001", 1, 2027, currency, 2500L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class);
  }

  @Test
  void rejectsNegativeAmount() {
    var request = new CreatePaymentRequest("2222405343240001", 1, 2027, "GBP", -1L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "12345", "١٢٣"})
  void rejectsInvalidCvvValues(String cvv) {
    var request = new CreatePaymentRequest("2222405343240001", 1, 2027, "GBP", 2500L, cvv);

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class);
  }

  @Test
  void rejectsNullRequest() {
    assertThatThrownBy(() -> decemberValidator.validate(null))
        .isInstanceOf(InvalidPaymentException.class)
        .hasMessage("payment request is required");
  }

  @Test
  void reportsDeterministicSafeMessageForMultipleInvalidFields() {
    var request = new CreatePaymentRequest("222240534324000x", 1, 2027, "JPY", 0L, "012");

    assertThatThrownBy(() -> decemberValidator.validate(request))
        .isInstanceOf(InvalidPaymentException.class)
        .hasMessage("amount must be a positive integer in minor units");
  }
}
