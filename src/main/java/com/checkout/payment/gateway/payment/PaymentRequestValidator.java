package com.checkout.payment.gateway.payment;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Comparator;
import org.springframework.stereotype.Component;

@Component
public class PaymentRequestValidator {
  private final Validator validator;
  private final Clock clock;

  public PaymentRequestValidator(Validator validator, Clock clock) {
    this.validator = validator;
    this.clock = clock;
  }

  public void validate(CreatePaymentRequest request) {
    if (request == null) {
      throw new InvalidPaymentException("payment request is required");
    }
    validator.validate(request).stream()
        .min(Comparator.comparing(violation -> violation.getPropertyPath().toString()))
        .map(ConstraintViolation::getMessage)
        .ifPresent(
            message -> {
              throw new InvalidPaymentException(message);
            });
    if (!YearMonth.of(request.expiryYear(), request.expiryMonth()).isAfter(YearMonth.now(clock))) {
      throw new InvalidPaymentException("expiry_month and expiry_year must form a future month");
    }
  }
}
