package com.nurlan.loanassistant.facts;

import com.nurlan.loanassistant.application.ApiError;
import com.nurlan.loanassistant.application.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;

/** ANSWER-LENGTH-1: validate the original before normalization or key recognition. */
public final class FactAnswerValidator {
    private FactAnswerValidator() {}
    public static String normalize(String original) {
        if (original == null || original.length() > 10000) throw invalid();
        for (int i=0;i<original.length();i++) {
            char c=original.charAt(i);
            if(c==0) throw invalid();
            if(Character.isHighSurrogate(c)) {
                if(++i>=original.length() || !Character.isLowSurrogate(original.charAt(i))) throw invalid();
            } else if(Character.isLowSurrogate(c)) throw invalid();
        }
        String normalized=original.strip();
        if(normalized.isEmpty()) throw invalid();
        return normalized;
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST,new ApiError("VALIDATION_FAILED","Request validation failed",
            List.of(new ApiError.FieldError("answer","original must be valid Unicode, at most 10000 UTF-16 units and nonblank after strip"))));
    }
}
