package com.stride.shared.dto;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;
import org.springframework.http.HttpStatus;


/**
 * API failure envelope carrying error details and an optional stable integration code.
 * The HTTP status is internal metadata and is excluded from JSON.
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ErrorResponseDto {
    @Builder.Default
    @JsonIgnore
    private HttpStatus httpStatus = BAD_REQUEST;

    @Builder.Default
    private int resultCode = BAD_REQUEST.value();

    @Builder.Default
    private boolean success = false;

    @Builder.Default
    private String message = "Request failed";

    private Object errors;

    /**
     * Stable integration code when the failure matches a defined {@link ErrorCode}.
     * Left null when no defined code describes the failure.
     */
    private ErrorCode errorCode;
}
