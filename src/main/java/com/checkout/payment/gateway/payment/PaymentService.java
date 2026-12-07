package com.checkout.payment.gateway.payment;

import com.checkout.payment.gateway.bank.BankClient;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class PaymentService {
  private static final Logger LOG = LoggerFactory.getLogger(PaymentService.class);

  private final PaymentRepository paymentRepository;
  private final BankClient bankClient;
  private final PaymentRequestValidator requestValidator;

  public PaymentService(
      PaymentRepository paymentRepository,
      BankClient bankClient,
      PaymentRequestValidator requestValidator) {
    this.paymentRepository = paymentRepository;
    this.bankClient = bankClient;
    this.requestValidator = requestValidator;
  }

  public Payment processPayment(CreatePaymentRequest request) {
    requestValidator.validate(request);
    PaymentStatus decision = bankClient.authorize(request);
    String cardNumber = request.cardNumber();
    var payment =
        new Payment(
            UUID.randomUUID(),
            decision,
            cardNumber.substring(cardNumber.length() - 4),
            request.expiryMonth(),
            request.expiryYear(),
            request.currency(),
            request.amount());
    paymentRepository.save(payment);
    LOG.info("Payment recorded: paymentId={}, status={}", payment.id(), payment.status());
    return payment;
  }

  public Payment getPayment(UUID paymentId) {
    return paymentRepository.findById(paymentId).orElseThrow(PaymentNotFoundException::new);
  }
}
