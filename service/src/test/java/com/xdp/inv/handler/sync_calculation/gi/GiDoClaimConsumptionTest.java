package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GiDoClaimConsumptionTest {
    @ParameterizedTest
    @ValueSource(longs = {600L, 700L})
    void postingConsumesGiClaimWithoutConsumingSourceReservationTwice(Long reservationId) {
        GICalculationHandler handler = new GICalculationHandler();
        ItemWarehouseDTO stock = ItemWarehouseDTO.builder().id(500L).allocatedSo(new BigDecimal("90"))
                .allocatedGi(BigDecimal.TEN).build();
        InvTransactionDTO line = InvTransactionDTO.builder().id(1L).refId(200L).build();
        ItemWarehouseAllocationDTO child = ItemWarehouseAllocationDTO.builder().id(800L).refId(reservationId)
                .itemWarehouseId(500L).reservedQuantity(BigDecimal.TEN).executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(BigDecimal.TEN).state("HOLD").build();
        ItemWarehouseAllocationDTO parent = ItemWarehouseAllocationDTO.builder().id(600L).refId(700L)
                .reservedQuantity(new BigDecimal("100")).executedQuantity(BigDecimal.TEN)
                .remainingQuantity(new BigDecimal("90")).state("CONFIRMED").build();

        ReflectionTestUtils.invokeMethod(handler, "processAllocation", stock, line, BigDecimal.TEN,
                Map.of(1L, List.of(child)), Map.of(200L, parent), Map.of(), new HashMap<>(), new HashMap<>());

        assertThat(child.getRemainingQuantity()).isZero();
        assertThat(child.getExecutedQuantity()).isEqualByComparingTo("10");
        assertThat(stock.getAllocatedGi()).isZero();
        assertThat(stock.getAllocatedSo()).isEqualByComparingTo("90");
        assertThat(parent.getRemainingQuantity()).isEqualByComparingTo("90");
        assertThat(parent.getExecutedQuantity()).isEqualByComparingTo("10");
    }
}
