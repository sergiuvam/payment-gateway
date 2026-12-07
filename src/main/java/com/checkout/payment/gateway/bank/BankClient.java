package com.checkout.payment.gateway.bank;

import com.checkout.payment.gateway.payment.CreatePaymentRequest;
import com.checkout.payment.gateway.payment.PaymentStatus;

public interface BankClient {
  PaymentStatus authorize(CreatePaymentRequest request);
}
