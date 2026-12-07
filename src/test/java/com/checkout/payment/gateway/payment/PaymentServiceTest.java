package com.checkout.payment.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.checkout.payment.gateway.bank.BankClient;
import com.checkout.payment.gateway.bank.BankException;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {
  private static final ValidatorFactory VALIDATOR_FACTORY =
      Validation.buildDefaultValidatorFactory();
  @Mock private PaymentRepository paymentRepository;
  @Mock private BankClient bankClient;
  private PaymentService paymentService;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-12-31T23:59:59Z"), ZoneOffset.UTC);
    var requestValidator = new PaymentRequestValidator(VALIDATOR_FACTORY.getValidator(), clock);
    paymentService = new PaymentService(paymentRepository, bankClient, requestValidator);
  }

  @AfterAll
  static void closeValidatorFactory() {
    VALIDATOR_FACTORY.close();
  }

  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"AUTHORIZED", "DECLINED"})
  void savesTheBankDecisionWithAMaskedPaymentSummary(PaymentStatus decision) {
    var request = new CreatePaymentRequest("2222405343240001", 4, 2099, "GBP", 2500L, "012");
    when(bankClient.authorize(request)).thenReturn(decision);

    Payment payment = paymentService.processPayment(request);

    assertThat(payment.id()).isNotNull();
    assertThat(payment.status()).isEqualTo(decision);
    assertThat(payment.cardNumberLastFour()).isEqualTo("0001");
    assertThat(payment.expiryMonth()).isEqualTo(4);
    assertThat(payment.expiryYear()).isEqualTo(2099);
    assertThat(payment.currency()).isEqualTo("GBP");
    assertThat(payment.amount()).isEqualTo(2500L);
    verify(bankClient).authorize(request);
    verify(paymentRepository).save(payment);
  }

  @Test
  void rejectsInvalidRequestWithoutCallingTheBankOrSavingAPayment() {
    var request = new CreatePaymentRequest("2222405343240001", 4, 2099, "GBP", 0L, "012");

    assertThatThrownBy(() -> paymentService.processPayment(request))
        .isInstanceOf(InvalidPaymentException.class);

    verifyNoInteractions(bankClient, paymentRepository);
  }

  @Test
  void rejectsExpiredRequestWithoutCallingTheBankOrSavingAPayment() {
    var request = new CreatePaymentRequest("2222405343240001", 12, 2026, "GBP", 2500L, "012");

    assertThatThrownBy(() -> paymentService.processPayment(request))
        .isInstanceOf(InvalidPaymentException.class);

    verifyNoInteractions(bankClient, paymentRepository);
  }

  @Test
  void rejectsNullRequestWithoutCallingTheBankOrSavingAPayment() {
    assertThatThrownBy(() -> paymentService.processPayment(null))
        .isInstanceOf(InvalidPaymentException.class);

    verifyNoInteractions(bankClient, paymentRepository);
  }

  @ParameterizedTest
  @MethodSource("bankFailures")
  void propagatesBankFailuresWithoutSavingAPayment(BankException failure) {
    var request = new CreatePaymentRequest("2222405343240001", 4, 2099, "GBP", 2500L, "012");
    when(bankClient.authorize(request)).thenThrow(failure);

    assertThatThrownBy(() -> paymentService.processPayment(request)).isSameAs(failure);

    verify(bankClient).authorize(request);
    verify(paymentRepository, never()).save(any(Payment.class));
  }

  private static Stream<BankException> bankFailures() {
    return Stream.of(
        BankException.timeout(), BankException.unavailable(), BankException.invalidResponse());
  }
}
