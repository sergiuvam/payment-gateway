package com.checkout.payment.gateway.api;

import com.checkout.payment.gateway.bank.BankException;
import com.checkout.payment.gateway.payment.InvalidPaymentException;
import com.checkout.payment.gateway.payment.PaymentNotFoundException;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;

@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);
  private static final Map<String, String> INVALID_FIELD_DETAILS =
      Map.of(
          "card_number", "card_number must be a JSON string containing 14 to 19 digits",
          "expiry_month", "expiry_month must be a JSON integer between 1 and 12",
          "expiry_year", "expiry_year must be a four-digit JSON integer",
          "currency", "currency must be a JSON string containing GBP, EUR or USD",
          "amount", "amount must be a positive JSON integer within the signed 64-bit range",
          "cvv", "cvv must be a JSON string containing 3 or 4 digits");

  @ExceptionHandler(InvalidPaymentException.class)
  public ResponseEntity<Object> rejectPayment(InvalidPaymentException error, WebRequest request) {
    return respond(
        new ApiProblemDetail(
            HttpStatus.BAD_REQUEST, "INVALID_PAYMENT", error.getMessage(), "Rejected"),
        request);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException error,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String detail =
        error.getBindingResult().getFieldErrors().stream()
            .min(Comparator.comparing(FieldError::getField))
            .map(FieldError::getDefaultMessage)
            .orElse("Invalid payment request");
    ApiProblemDetail problem = new ApiProblemDetail(status, "INVALID_PAYMENT", detail, "Rejected");
    return handleExceptionInternal(error, problem, headers, status, request);
  }

  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException error,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ApiProblemDetail problem =
        new ApiProblemDetail(
            status, "INVALID_REQUEST_BODY", unreadableBodyDetail(error), "Rejected");
    return handleExceptionInternal(error, problem, headers, status, request);
  }

  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException error, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    if (!(error instanceof MethodArgumentTypeMismatchException mismatch)
        || !"paymentId".equals(mismatch.getName())) {
      return super.handleTypeMismatch(error, headers, status, request);
    }
    ApiProblemDetail problem =
        new ApiProblemDetail(status, "INVALID_PAYMENT_ID", "paymentId must be a valid UUID", null);
    return handleExceptionInternal(error, problem, headers, status, request);
  }

  @ExceptionHandler(PaymentNotFoundException.class)
  public ResponseEntity<Object> paymentNotFound(
      PaymentNotFoundException error, WebRequest request) {
    return respond(
        new ApiProblemDetail(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", error.getMessage(), null),
        request);
  }

  @ExceptionHandler(BankException.class)
  public ResponseEntity<Object> bankFailure(BankException error, WebRequest request) {
    HttpStatus status =
        switch (error.getReason()) {
          case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
          case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
          case INVALID_RESPONSE -> HttpStatus.BAD_GATEWAY;
        };
    String code =
        switch (error.getReason()) {
          case TIMEOUT -> "BANK_TIMEOUT";
          case UNAVAILABLE -> "BANK_UNAVAILABLE";
          case INVALID_RESPONSE -> "BANK_INVALID_RESPONSE";
        };
    LOG.warn(
        "Bank authorization failed: category={}, gatewayStatus={}, outcome=unknown",
        error.getReason().name().toLowerCase(Locale.ROOT),
        status.value());
    return respond(new ApiProblemDetail(status, code, error.getMessage(), null), request);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Object> unexpectedFailure(Exception error, WebRequest request) {
    // Raw exception messages can contain payment data.
    LOG.error("Unexpected API failure: exceptionType={}", error.getClass().getSimpleName());
    return respond(
        new ApiProblemDetail(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "INTERNAL_SERVER_ERROR",
            "An unexpected server error occurred",
            null),
        request);
  }

  @Override
  protected ResponseEntity<Object> createResponseEntity(
      Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
    ApiProblemDetail problem;
    if (body instanceof ApiProblemDetail apiProblem) {
      problem = apiProblem;
    } else {
      HttpStatus status = HttpStatus.resolve(statusCode.value());
      String code = status == null ? "HTTP_ERROR" : status.name();
      String detail =
          switch (status) {
            case BAD_REQUEST -> "The request is invalid";
            case NOT_FOUND -> "The requested resource was not found";
            case METHOD_NOT_ALLOWED -> "This HTTP method is not supported for this resource";
            case NOT_ACCEPTABLE -> "The requested response media type is not supported";
            case UNSUPPORTED_MEDIA_TYPE -> "Content-Type must be application/json";
            case INTERNAL_SERVER_ERROR -> "An unexpected server error occurred";
            case null, default -> "The request could not be completed";
          };
      problem = new ApiProblemDetail(statusCode, code, detail, null);
    }
    return ResponseEntity.status(statusCode)
        .headers(headers)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }

  private ResponseEntity<Object> respond(ApiProblemDetail problem, WebRequest request) {
    return createResponseEntity(
        problem, HttpHeaders.EMPTY, HttpStatusCode.valueOf(problem.getStatus()), request);
  }

  private String unreadableBodyDetail(HttpMessageNotReadableException error) {
    for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
      if (cause instanceof JacksonException jsonError) {
        for (JacksonException.Reference reference : jsonError.getPath()) {
          String field = reference.getPropertyName();
          String detail = field == null ? null : INVALID_FIELD_DETAILS.get(field);
          if (detail != null) {
            return detail;
          }
        }
      }
    }
    return "Request body must be valid JSON with the documented field types";
  }
}
