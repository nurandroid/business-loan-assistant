package com.nurlan.loanassistant.application;

import java.util.List;
import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final ApiError error;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, new ApiError(code, message, List.of()));
    }

    public ApiException(HttpStatus status, ApiError error) {
        super(error.message());
        this.status = status;
        this.error = error;
    }

    public HttpStatus status() { return status; }
    public ApiError error() { return error; }
}
