package com.checkout.payment.gateway.bank;

public class BankException extends RuntimeException {
  public enum Reason {
    TIMEOUT,
    UNAVAILABLE,
    INVALID_RESPONSE
  }

  private final Reason reason;

  private BankException(String message, Reason reason) {
    super(message);
    this.reason = reason;
  }

  public static BankException timeout() {
    return new BankException(
        "Bank authorization timed out; payment outcome unknown", Reason.TIMEOUT);
  }

  public static BankException unavailable() {
    return new BankException("Bank unavailable; payment outcome unknown", Reason.UNAVAILABLE);
  }

  public static BankException invalidResponse() {
    return new BankException(
        "Invalid bank response; payment outcome unknown", Reason.INVALID_RESPONSE);
  }

  public Reason getReason() {
    return reason;
  }
}
