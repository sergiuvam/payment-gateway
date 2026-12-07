package com.checkout.payment.gateway.payment;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository {
  void save(Payment payment);

  Optional<Payment> findById(UUID paymentId);
}
