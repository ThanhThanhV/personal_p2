package com.xdp.inv.report.common;

import com.xdp.inv.service.ConfigService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportScalePolicyTest {

    @Test
    void readsCompanyScaleOnceAndUsesHalfUp() {
        ConfigService configService = mock(ConfigService.class);
        when(configService.getScaleConfig(100L)).thenReturn(new ConfigService.ScaleConfig(0, 3));
        ReportScalePolicy.Scale scale = new ReportScalePolicy(configService)
                .resolve(com.xdp.lib.dto.RequestContext.of(100L, "tester"));

        assertThat(scale.quantity(new BigDecimal("1.2345"))).isEqualByComparingTo("1.235");
        assertThat(scale.amount(new BigDecimal("12.5"))).isEqualByComparingTo("13");
    }
}
