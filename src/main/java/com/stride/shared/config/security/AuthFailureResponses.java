package com.stride.shared.config.security;

import com.stride.shared.dto.ErrorCode;
import com.stride.shared.dto.ErrorResponseDto;
import com.stride.shared.util.JsonUtils;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import lombok.experimental.UtilityClass;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * Writes the standard {@code 401} error envelope straight onto the response, for rejections that
 * happen in a security filter, before Spring MVC (and so {@code GlobalExceptionHandler}) is ever
 * reached. Throwing from a filter instead ends in the container's error page, which this service
 * secures, so the caller would get an empty {@code 403} and the payload logging filter would have
 * no response body to log.
 *
 * <p>The message names what was wrong (which header was missing or unusable) so a caller can fix
 * its request without reading server logs; it never echoes a header's value.</p>
 */
@UtilityClass
public class AuthFailureResponses {

    public void write(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(JsonUtils.toJson(ErrorResponseDto.builder()
                .httpStatus(HttpStatus.UNAUTHORIZED)
                .resultCode(HttpStatus.UNAUTHORIZED.value())
                .success(false)
                .message(message)
                .errorCode(ErrorCode.UNAUTHORIZED)
                .build()));
        response.getWriter().flush();
    }
}
