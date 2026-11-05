package com.xdp.inv.report.shift_handover;

import com.xdp.inv.dto.report.request.ShiftHandoverReportRequest;
import com.xdp.inv.dto.report.request.ShiftHandoverReportRowRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.service.report.ShiftHandoverReportService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class LegacyShiftHandoverWarehouseTest {
    @Test
    void warehouseMovementWithoutLocationIsRetained() {
        var service = new ShiftHandoverReportService(null, null, null, null, null, null, null, null, null, null);
        var transaction = new ShiftHandoverReportRequest();
        transaction.setSiteCode("S1");
        transaction.setWarehouseCode("W1");
        transaction.setItemCode("I1");
        transaction.setCreateBy("system");
        transaction.setQuantity(new BigDecimal("5"));
        transaction.setAmount(new BigDecimal("70"));
        var item = new Item();
        item.setCode("I1");
        item.setName("Vật tư 1");
        item.setUnit("KG");
        ShiftHandoverReportRowRequest row = ReflectionTestUtils.invokeMethod(service, "buildReportRow",
                transaction, Map.of(), Map.of("I1", item), Map.of("KG", "Kilogram"),
                Map.of("S1", "Nhà máy 1"), Map.of(), Map.of("W1", "Kho 1"));
        assertThat(row).isNotNull();
        assertThat(row.getWarehouse()).isEqualTo("Kho 1");
        assertThat(row.getZone()).isNull();
        assertThat(row.getQuantity()).isEqualByComparingTo("5");
        assertThat(row.getAmount()).isEqualByComparingTo("70");
    }
}
