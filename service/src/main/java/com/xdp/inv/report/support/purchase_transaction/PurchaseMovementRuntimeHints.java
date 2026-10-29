package com.xdp.inv.report.support.purchase_transaction;

import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

// Chỉ khai báo SQL trong thư mục con cho native image. BaseRuntimeHintRegister (ns-native)
// đã quét reflection com.xdp, nhưng resource mặc định ở root không đệ quy vào report/support.
// JVM thường không cần hint này; bỏ hint có thể làm ClassPathResource thiếu SQL khi chạy native.
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(PurchaseMovementRuntimeHints.Resources.class)
public class PurchaseMovementRuntimeHints {

    public static class Resources implements RuntimeHintsRegistrar {
        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            hints.resources().registerPattern("report/support/purchase_transaction/sql/*.sql");
        }
    }

}
