package com.checkout.payment.gateway.payment;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;

@Repository
public class InMemoryPaymentRepository implements PaymentRepository {
  private final ConcurrentHashMap<UUID, Payment> payments = new ConcurrentHashMap<>();

  @Override
  public void save(Payment payment) {
    payments.put(payment.id(), payment);
  }

  @Override
  public Optional<Payment> findById(UUID paymentId) {
    return Optional.ofNullable(payments.get(paymentId));
  }
}
