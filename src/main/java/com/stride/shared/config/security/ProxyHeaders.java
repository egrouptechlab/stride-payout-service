package com.stride.shared.config.security;

/** Identity headers supplied by the trusted proxy. */
record ProxyHeaders(String userId, String roles, String grantsJson, String signedGrants) {
    boolean hasRequiredValues() {
        return userId != null && roles != null && grantsJson != null;
    }

    @Override
    public String toString() {
        return "ProxyHeaders[redacted]";
    }
}
