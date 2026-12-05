package com.stride.shared.util;

import com.stride.shared.dto.ResponseDto;

import lombok.experimental.UtilityClass;
import org.springframework.http.HttpStatus;

/**
 * Creates the response envelope returned by successful dashboard operations. The helper keeps
 * the embedded result code, success flag, and message consistent with an HTTP 200 response.
 */
@UtilityClass
public class ResponseUtils {

    public ResponseDto ok(Object payload) {
        return ResponseDto.builder()
                .httpStatus(HttpStatus.OK)
                .resultCode(HttpStatus.OK.value())
                .success(true)
                .message("OK")
                .payload(payload)
                .build();
    }
}
