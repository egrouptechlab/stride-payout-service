package com.stride.shared.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SecurityConfigTest {
    @Test
    void dashboardPathsCoverOpsReconciliationRoutes() {
        assertThat(SecurityConfig.DASHBOARD_PATHS).contains("/v1/ops/**");
    }
}
