package com.nurlan.loanassistant.application;

import java.math.BigDecimal;
import com.nurlan.loanassistant.credit.LoanProductPolicy;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ApplicationRequestValidator {
    public CreateApplicationRequest normalize(CreateApplicationRequest input) {
        List<ApiError.FieldError> errors = new ArrayList<>();
        String name = text(input.businessName(), "businessName", 200, errors);
        String industry = text(input.industry(), "industry", 200, errors);
        String purpose = text(input.loanPurpose(), "loanPurpose", 1000, errors);
        String description = text(input.businessDescription(), "businessDescription", 10000, errors);
        range(input.businessAgeMonths(), "businessAgeMonths", 0, Integer.MAX_VALUE, errors);
        range(input.termMonths(), "termMonths", LoanProductPolicy.MIN_TERM_MONTHS,
                LoanProductPolicy.MAX_TERM_MONTHS, errors);
        BigDecimal amount = input.requestedAmount();
        if (amount == null) errors.add(new ApiError.FieldError("requestedAmount", "is required"));
        else if (!LoanProductPolicy.validAmount(amount)) {
            errors.add(new ApiError.FieldError("requestedAmount", "must be between 300000 and 5000000 RUB with kopeck precision"));
        }
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,
                new ApiError("VALIDATION_FAILED", "Request validation failed", List.copyOf(errors)));
        return new CreateApplicationRequest(name, industry, input.businessAgeMonths(),
                amount.setScale(2), input.termMonths(), purpose, description);
    }

    public UpdateApplicationRequest normalize(UpdateApplicationRequest input) {
        List<ApiError.FieldError> errors = new ArrayList<>();
        CreateApplicationRequest fields = null;
        try { fields = normalize(input.fields()); }
        catch (ApiException ex) { errors.addAll(ex.error().fieldErrors()); }
        var version = input.expectedDataVersion();
        if (version == null || version.signum() <= 0
                || version.compareTo(java.math.BigInteger.valueOf(Integer.MAX_VALUE)) > 0)
            errors.add(new ApiError.FieldError("expectedDataVersion", "must be between 1 and 2147483647"));
        if (!errors.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,
                new ApiError("VALIDATION_FAILED", "Request validation failed", List.copyOf(errors)));
        return new UpdateApplicationRequest(fields, version);
    }

    private String text(String value, String field, int limit, List<ApiError.FieldError> errors) {
        String normalized = value == null ? null : value.strip();
        if (normalized == null || normalized.isEmpty())
            errors.add(new ApiError.FieldError(field, "must not be blank"));
        else if (!isLosslesslyStorable(normalized))
            errors.add(new ApiError.FieldError(field, "must not contain U+0000 or unpaired UTF-16 surrogates"));
        else if (normalized.length() > limit)
            errors.add(new ApiError.FieldError(field, "must contain at most " + limit + " UTF-16 code units"));
        return normalized;
    }

    private boolean isLosslesslyStorable(String value) {
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == 0) return false;
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1)))
                    return false;
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return false;
            }
        }
        return true;
    }

    private void range(Integer value, String field, int min, int max, List<ApiError.FieldError> errors) {
        if (value == null || value < min || value > max)
            errors.add(new ApiError.FieldError(field, "must be between " + min + " and " + max));
    }
}
