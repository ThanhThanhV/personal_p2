package com.xdp.inv.controller;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class IntegrationControllerTest {

    @Test
    void rejectsBatchAccessWhenSecretIsNotConfigured() {
        IntegrationController controller = new IntegrationController();
        ReflectionTestUtils.setField(controller, "batchSecretKey", "");

        assertThat(controller.isBatchKeyValid("provided")).isFalse();
    }

    @Test
    void validatesConfiguredBatchSecretWithoutHardCodingIt() {
        IntegrationController controller = new IntegrationController();
        ReflectionTestUtils.setField(controller, "batchSecretKey", "configured-secret");

        assertThat(controller.isBatchKeyValid("configured-secret")).isTrue();
        assertThat(controller.isBatchKeyValid("wrong-secret")).isFalse();
        assertThat(controller.isBatchKeyValid(null)).isFalse();
    }
}
