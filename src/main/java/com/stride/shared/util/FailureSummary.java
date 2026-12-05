package com.stride.shared.util;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import lombok.experimental.UtilityClass;
import org.springframework.web.client.RestClientResponseException;

/**
 * One-line description of a failure for logs: its type, root cause, HTTP status and, for exceptions
 * raised by this service, the message and line. Messages from libraries are left out because they
 * can echo request bodies, URLs or recipient details.
 */
@UtilityClass
public class FailureSummary {
    private static final String OWN_PACKAGE = "com.stride.";

    public String of(Throwable failure) {
        if (failure == null) return "none";
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable root = failure;
        while (seen.add(root) && root.getCause() != null) {
            root = root.getCause();
        }
        StringBuilder summary = new StringBuilder(describe(failure));
        if (root != failure) summary.append(", causedBy=").append(describe(root));
        return summary.toString();
    }

    private String describe(Throwable failure) {
        StringBuilder text = new StringBuilder(failure.getClass().getSimpleName());
        if (failure instanceof RestClientResponseException response) {
            text.append(" httpStatus=").append(response.getStatusCode().value());
        }
        StackTraceElement[] trace = failure.getStackTrace();
        if (trace.length > 0 && trace[0].getClassName().startsWith(OWN_PACKAGE)) {
            String type = trace[0].getClassName();
            text.append(" \"").append(failure.getMessage()).append("\" at ")
                    .append(type.substring(type.lastIndexOf('.') + 1)).append('.')
                    .append(trace[0].getMethodName()).append(':').append(trace[0].getLineNumber());
        }
        return text.toString();
    }
}
