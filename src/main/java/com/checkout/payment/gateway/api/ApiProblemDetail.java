package com.checkout.payment.gateway.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

@Schema(
    description = "RFC 9457 error response with a stable application error code.",
    requiredProperties = {"type", "title", "status", "detail", "code"})
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class ApiProblemDetail extends ProblemDetail {
  private final String code;
  private final String paymentStatus;

  public ApiProblemDetail(HttpStatusCode status, String code, String detail, String paymentStatus) {
    super(status.value());
    setType(URI.create("about:blank"));
    setDetail(detail);
    this.code = code;
    this.paymentStatus = paymentStatus;
  }

  @Schema(
      description = "Stable machine-readable error code.",
      requiredMode = Schema.RequiredMode.REQUIRED)
  public String getCode() {
    return code;
  }

  @JsonProperty("payment_status")
  @Schema(
      description = "Present only when an invalid payment request is rejected.",
      allowableValues = "Rejected")
  public String getPaymentStatus() {
    return paymentStatus;
  }

  @Override
  @Schema(hidden = true)
  public Map<String, Object> getProperties() {
    return super.getProperties();
  }
}
