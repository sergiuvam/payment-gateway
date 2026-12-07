package com.checkout.payment.gateway.payment.api;

import com.checkout.payment.gateway.api.ApiProblemDetail;
import com.checkout.payment.gateway.payment.CreatePaymentRequest;
import com.checkout.payment.gateway.payment.Payment;
import com.checkout.payment.gateway.payment.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping(value = "/api/v1/payments", produces = MediaType.APPLICATION_JSON_VALUE)
public class PaymentController {
  private final PaymentService paymentService;

  public PaymentController(PaymentService paymentService) {
    this.paymentService = paymentService;
  }

  @Operation(summary = "Process a card payment")
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "Authorized or declined payment recorded",
        headers = @Header(name = "Location", description = "URL of the recorded payment"),
        content = @Content(schema = @Schema(implementation = Payment.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid payment; the bank was not called",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "406",
        description = "Unsupported response media type",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "415",
        description = "Content-Type must be application/json",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "500",
        description = "Unexpected server error",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "502",
        description = "Invalid bank response; payment outcome unknown",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "503",
        description = "Bank unavailable or rate-limited; payment outcome unknown",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "504",
        description = "Bank authorization timed out; payment outcome unknown",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class)))
  })
  @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Payment> createPayment(@Valid @RequestBody CreatePaymentRequest request) {
    Payment payment = paymentService.processPayment(request);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequestUri()
            .path("/{paymentId}")
            .buildAndExpand(payment.id())
            .toUri();
    return ResponseEntity.created(location).body(payment);
  }

  @Operation(summary = "Retrieve a recorded payment")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Payment found",
        content = @Content(schema = @Schema(implementation = Payment.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid payment ID",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "404",
        description = "Payment not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "406",
        description = "Unsupported response media type",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class))),
    @ApiResponse(
        responseCode = "500",
        description = "Unexpected server error",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ApiProblemDetail.class)))
  })
  @GetMapping("/{paymentId}")
  public Payment getPayment(@PathVariable("paymentId") UUID paymentId) {
    return paymentService.getPayment(paymentId);
  }
}
