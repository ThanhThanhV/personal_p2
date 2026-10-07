package com.xdp.inv.report.shift_handover;

import com.xdp.inv.report.shift_handover.dto.*;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

// ClassPathResource phải được đưa vào native image; DTO cần reflection cho JSON/Swagger.
// Không sửa file metadata sinh tự động trong META-INF/native-image.
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(ShiftHandoverReportRuntimeHints.Resources.class)
@RegisterReflectionForBinding({ShiftHandoverReportRequest.class, ShiftHandoverReportRow.class,
        ShiftHandoverReportTotal.class, ShiftHandoverReportResponse.class,
        ShiftHandoverLocationOptionsRequest.class, ShiftHandoverLocationOption.class})
public class ShiftHandoverReportRuntimeHints {
    public static class Resources implements RuntimeHintsRegistrar {
        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            hints.resources().registerPattern("report/shift_handover/sql/*.sql");
        }
    }
}
