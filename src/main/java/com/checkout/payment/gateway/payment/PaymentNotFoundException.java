package com.checkout.payment.gateway.payment;

public class PaymentNotFoundException extends RuntimeException {
  public PaymentNotFoundException() {
    super("Payment not found");
  }
}
