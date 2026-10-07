package com.xdp.inv.report.common;

import com.xdp.inv.service.ConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.xdp.lib.dto.RequestContext;

/** Quy tắc làm tròn dùng chung cho response báo cáo, đọc từ config type=scale của công ty. */
@Component
@RequiredArgsConstructor
public class ReportScalePolicy {

    private final ConfigService configService;

    public Scale resolve(RequestContext context) {
        ConfigService.ScaleConfig config = configService.getScaleConfig(context.getCompanyId());
        return new Scale(config.amountScale(), config.quantityScale());
    }

    public record Scale(
            int amountScale,

            int quantityScale
    ) {
        public BigDecimal quantity(BigDecimal value) {
            return round(value, quantityScale);
        }

        public BigDecimal amount(BigDecimal value) {
            return round(value, amountScale);
        }

        private BigDecimal round(BigDecimal value, int scale) {
            return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
        }
    }
}
