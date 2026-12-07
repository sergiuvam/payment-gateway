package com.checkout.payment.gateway.payment;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

@Schema(description = "Card payment request. All six fields are required and must not be null.")
public record CreatePaymentRequest(
    @JsonProperty("card_number")
        @NotNull(message = "card_number is required")
        @Pattern(regexp = "^[0-9]{14,19}$", message = "card_number must contain 14 to 19 digits")
        @Schema(
            description =
                "Card number as a string of 14 to 19 ASCII digits, preserving leading zeros.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            minLength = 14,
            maxLength = 19,
            pattern = "^[0-9]{14,19}$",
            example = "2222405343240001")
        String cardNumber,
    @JsonProperty("expiry_month")
        @NotNull(message = "expiry_month is required")
        @Min(value = 1, message = "expiry_month must be between 1 and 12")
        @Max(value = 12, message = "expiry_month must be between 1 and 12")
        @Schema(
            description =
                "Expiry month, from 1 to 12. Together with expiry_year, it must be strictly "
                    + "after the current UTC month; cards expiring in the current month are rejected.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            minimum = "1",
            maximum = "12",
            example = "4")
        Integer expiryMonth,
    @JsonProperty("expiry_year")
        @NotNull(message = "expiry_year is required")
        @Min(value = 1000, message = "expiry_year must be a four-digit year")
        @Max(value = 9999, message = "expiry_year must be a four-digit year")
        @Schema(
            description =
                "Four-digit expiry year. Together with expiry_month, it must be strictly "
                    + "after the current UTC month; cards expiring in the current month are rejected.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            minimum = "1000",
            maximum = "9999",
            example = "2099")
        Integer expiryYear,
    @NotNull(message = "currency is required")
        @Pattern(regexp = "GBP|EUR|USD", message = "currency must be GBP, EUR or USD")
        @Schema(
            description = "Uppercase ISO 4217 currency code. Only GBP, EUR and USD are supported.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            allowableValues = {"GBP", "EUR", "USD"},
            minLength = 3,
            maxLength = 3,
            example = "GBP")
        String currency,
    @NotNull(message = "amount is required")
        @Positive(message = "amount must be a positive integer in minor units")
        @Schema(
            description =
                "Positive integer in minor currency units. For GBP, 2500 means GBP 25.00. "
                    + "Fractional numbers and numeric strings are rejected.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            minimum = "1",
            maximum = "9223372036854775807",
            example = "2500")
        Long amount,
    @NotNull(message = "cvv is required")
        @Pattern(regexp = "^[0-9]{3,4}$", message = "cvv must contain 3 or 4 digits")
        @Schema(
            description =
                "Card verification value as a string of 3 to 4 ASCII digits, "
                    + "preserving leading zeros.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            minLength = 3,
            maxLength = 4,
            pattern = "^[0-9]{3,4}$",
            example = "012")
        String cvv) {
  @Override
  public String toString() {
    return "CreatePaymentRequest[redacted]";
  }
}
