package com.stride.shared.advice;

import com.stride.shared.dto.ErrorCode;
import com.stride.shared.dto.ErrorResponseDto;
import com.stride.shared.exception.DuplicateRecordException;
import com.stride.shared.exception.InactiveEntityException;
import com.stride.shared.exception.MissingRecordException;
import com.stride.shared.exception.PayoutRefusalException;
import com.stride.shared.exception.UnauthorizedException;
import com.stride.shared.exception.UnknownReferenceDataException;
import jakarta.persistence.NoResultException;
import jakarta.persistence.PersistenceException;

import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.coyote.BadRequestException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Maps MVC exceptions to HTTP statuses and the shared error envelope.
 * Logs the original exception; validation failures include field-level errors.
 */
@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(PersistenceException.class)
    public ResponseEntity<ErrorResponseDto> handlePersistenceException(PersistenceException exception) {
        logException("handlePersistenceException", exception);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to process request.");
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponseDto> handleDataAccessException(DataAccessException exception) {
        logException("handleDataAccessException", exception);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to process request.");
    }


    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponseDto> handleDataIntegrityViolationException(DataIntegrityViolationException exception) {
        logException("handleDataIntegrityViolationException", exception);
        return buildResponse(HttpStatus.CONFLICT, "Data conflict occurred.");
    }


    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponseDto> handleConstraintViolationException(ConstraintViolationException exception) {
        logException("handleConstraintViolationException", exception);
        return buildResponse(HttpStatus.CONFLICT, "Invalid or missing fields.");
    }


    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ErrorResponseDto> handleDuplicateKeyException(DuplicateKeyException exception) {
        logException("handleDuplicateKeyException", exception);
        return buildResponse(HttpStatus.CONFLICT, "Duplicate value detected.");
    }


    @ExceptionHandler(NoResultException.class)
    public ResponseEntity<ErrorResponseDto> handleNoResultException(NoResultException exception) {
        logException("handleNoResultException", exception);
        return buildResponse(HttpStatus.NOT_FOUND, "No result found.");
    }


    @ExceptionHandler(HttpServerErrorException.InternalServerError.class)
    public ResponseEntity<ErrorResponseDto> handleInternalServerErrorException(HttpServerErrorException.InternalServerError exception) {
        logException("handleInternalServerErrorException", exception);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Server error occurred.");
    }


    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponseDto> handleIllegalStateException(IllegalStateException exception) {
        logException("handleIllegalStateException", exception);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Invalid operation state.");
    }


    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ErrorResponseDto> handleBadRequestException(BadRequestException exception) {
        logException("handleBadRequestException", exception);
        return buildResponse(HttpStatus.BAD_REQUEST, "Bad request.", exception.getMessage());
    }


    /**
     * Builds the response directly instead of calling {@code HttpServletResponse.sendError}: the
     * default resolver's sendError triggers a servlet error-page forward to {@code /error}, which
     * Spring Security denies with 403 for a request that reached here without an authenticated
     * principal (for example, a permitAll provider callback), masking the intended status.
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponseDto> handleResponseStatusException(ResponseStatusException exception) {
        logException("handleResponseStatusException", exception);
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        String message = exception.getReason() == null ? status.getReasonPhrase() : exception.getReason();
        return buildResponse(status, message, message);
    }


    /** More specific than {@link #handleResponseStatusException}: carries a stable {@code errorCode}. */
    @ExceptionHandler(PayoutRefusalException.class)
    public ResponseEntity<ErrorResponseDto> handlePayoutRefusalException(PayoutRefusalException exception) {
        logException("handlePayoutRefusalException", exception);
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        String message = exception.getReason() == null ? status.getReasonPhrase() : exception.getReason();
        return buildResponse(status, message, message, exception.getErrorCode());
    }


    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponseDto> handleMethodArgumentNotValidException(MethodArgumentNotValidException exception) {
        // Binding exceptions include rejected values; log field names, never provider/customer data.
        log.warn("[EXH][Validation] invalid request fields: fields={}",
                exception.getBindingResult().getFieldErrors().stream().map(FieldError::getField).toList());
        Map<String, String> errors = new HashMap<>();
        exception.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
            String errorMessage = error.getDefaultMessage();
            errors.put(fieldName, errorMessage);
        });
        return buildResponse(HttpStatus.BAD_REQUEST, "Invalid input format.", errors, ErrorCode.VALIDATION_FAILED);
    }


    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponseDto> handleBadCredentialsException(BadCredentialsException exception) {
        logException("handleBadCredentialsException", exception);
        return buildResponse(HttpStatus.UNAUTHORIZED, "Invalid username or password.", exception.getMessage());
    }


    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponseDto> handleIllegalArgumentException(IllegalArgumentException exception) {
        logException("handleIllegalArgumentException", exception);
        String message = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "We couldn't complete that request. Please check your input and try again."
                : exception.getMessage();
        return buildResponse(HttpStatus.BAD_REQUEST, message, message);
    }

    @ExceptionHandler(UnknownReferenceDataException.class)
    public ResponseEntity<ErrorResponseDto> handleUnknownReferenceDataException(
            UnknownReferenceDataException exception) {
        logException("handleUnknownReferenceDataException", exception);
        return buildResponse(HttpStatus.UNPROCESSABLE_ENTITY, exception.getMessage(), exception.getMessage());
    }


    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ErrorResponseDto> handleUnauthorizedException(UnauthorizedException exception) {
        logException("handleUnauthorizedException", exception);
        return buildResponse(HttpStatus.UNAUTHORIZED, "User not authenticated.", exception.getMessage());
    }


    @ExceptionHandler(MissingRecordException.class)
    public ResponseEntity<ErrorResponseDto> handleRecordNotFoundException(MissingRecordException exception) {
        logException("handleRecordNotFoundException", exception);
        return buildResponse(HttpStatus.NOT_FOUND, exception.getMessage(), exception.getMessage());
    }


    @ExceptionHandler(DuplicateRecordException.class)
    public ResponseEntity<ErrorResponseDto> handleDuplicateRecordException(DuplicateRecordException exception) {
        logException("handleDuplicateRecordException", exception);
        return buildResponse(HttpStatus.CONFLICT, exception.getMessage(), exception.getMessage());
    }


    @ExceptionHandler(InactiveEntityException.class)
    public ResponseEntity<ErrorResponseDto> handleInactiveEntityException(InactiveEntityException exception) {
        logException("handleInactiveEntityException", exception);
        return buildResponse(HttpStatus.CONFLICT, exception.getMessage(), exception.getMessage());
    }


    private void logException(String handlerName, Exception exception) {
        log.error("[EXH][GlobalExceptionHandler] handler={}, exceptionType={}, message={}",
                handlerName,
                exception.getClass().getSimpleName(),
                exception.getMessage(),
                exception);
    }

    private ResponseEntity<ErrorResponseDto> buildResponse(HttpStatus status, String message) {
        return respond(errorBody(status, message));
    }

    private ResponseEntity<ErrorResponseDto> buildResponse(HttpStatus status, String message, Object payload) {
        ErrorResponseDto body = errorBody(status, message);
        body.setErrors(payload);
        return respond(body);
    }

    private ResponseEntity<ErrorResponseDto> buildResponse(HttpStatus status, String message,
                                                             Object payload, ErrorCode errorCode) {
        ErrorResponseDto body = errorBody(status, message);
        body.setErrors(payload);
        body.setErrorCode(errorCode);
        return respond(body);
    }

    private ErrorResponseDto errorBody(HttpStatus status, String message) {
        return ErrorResponseDto.builder()
                .httpStatus(status)
                .resultCode(status.value())
                .success(false)
                .message(message)
                .build();
    }

    private ResponseEntity<ErrorResponseDto> respond(ErrorResponseDto body) {
        return new ResponseEntity<>(body, body.getHttpStatus());
    }
}
