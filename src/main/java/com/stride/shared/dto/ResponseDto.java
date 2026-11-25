package com.stride.shared.dto;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;
import lombok.Builder;
import lombok.Data;
import org.springframework.http.HttpStatus;


/**
 * Shared API response envelope for results and business-rule responses.
 * The HTTP status is internal metadata; resultCode carries its numeric value in JSON.
 */
@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ResponseDto {
    @Builder.Default
    @JsonIgnore
    private HttpStatus httpStatus = BAD_REQUEST;

    @Builder.Default
    private int resultCode = BAD_REQUEST.value();

    @Builder.Default
    private boolean success = false;

    @Builder.Default
    private String message = "Request failed";

    private Object payload;

    /**
     * Retained for compatibility with response consumers that expect a reply flag.
     * Payout responses do not use it to request a message broker reply.
     */
    @JsonIgnore
    @Builder.Default
    private boolean replyRequired = false;

    /**
     * Retained for consumers of the legacy response envelope.
     * Payout does not use this value as a message broker destination.
     */
    private String replyTopic;


    @JsonIgnore
    private UUID reference;
}
