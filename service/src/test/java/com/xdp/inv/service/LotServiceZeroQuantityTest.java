package com.xdp.inv.service;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LotServiceZeroQuantityTest {

    @ParameterizedTest
    @ValueSource(strings = {"GI", "GI-SO", "TRANSFER", "INV-TRN"})
    void selectedLotsIgnoreZeroRowsBeforeResolvingTheirLot(String transaction) {
        Fixture fixture = new Fixture();
        LotMasterDTO unused = LotMasterDTO.builder().id(999L).quantity(BigDecimal.ZERO).build();
        LotMasterDTO selected = LotMasterDTO.builder().id(1L).quantity(new BigDecimal("5")).build();

        fixture.process(transaction, new BigDecimal("5"), List.of(unused, selected));

        assertThat(fixture.refs.getLotTransactionDTOMap().values()).singleElement().satisfies(row -> {
            assertThat(row.getLotId()).isEqualTo(1L);
            assertThat(row.getQuantity()).isEqualByComparingTo("5");
            assertThat(row.getTotalAmount()).isEqualByComparingTo("50");
        });
        assertThat(fixture.stock.getAvailable()).isEqualByComparingTo("95");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void priceAdjustmentRetainsItsZeroQuantityMovement(String transaction) {
        Fixture fixture = new Fixture();
        LotMasterDTO selected = LotMasterDTO.builder().id(1L).quantity(BigDecimal.ZERO).build();

        fixture.process(transaction, BigDecimal.ZERO, List.of(selected));

        assertThat(fixture.refs.getLotTransactionDTOMap().values()).singleElement().satisfies(row -> {
            assertThat(row.getQuantity()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(row.getAction()).isEqualTo(transaction);
            assertThat(row.getLotId()).isEqualTo(1L);
        });
        assertThat(fixture.stock.getAvailable()).isEqualByComparingTo("100");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GI", "TRANSFER", "ADJ-IN", "ADJ-OUT"})
    void negativeSelectedQuantityIsAnErrorRatherThanSilentlyDiscarded(String transaction) {
        Fixture fixture = new Fixture();
        LotMasterDTO selected = LotMasterDTO.builder().id(1L).quantity(new BigDecimal("-1")).build();

        assertThatThrownBy(() -> fixture.process(transaction, new BigDecimal("5"), List.of(selected)))
                .isInstanceOf(BusinessException.class);
        assertThat(fixture.refs.getLotTransactionDTOMap()).isEmpty();
        assertThat(fixture.stock.getAvailable()).isEqualByComparingTo("100");
    }

    private static class Fixture {
        final RequestContext context = RequestContext.builder().companyId(137L)
                .requestTime(Instant.parse("2026-11-19T08:00:00Z")).build();
        final InvTransactionDTO line = InvTransactionDTO.builder().id(2L).checkId(2L)
                .itemId(10L).siteId(20L).warehouseId(30L).unit("KG").pricingMethod("FIFO").build();
        final LotMasterDTO stock = LotMasterDTO.builder().id(1L).code("LOT-1")
                .itemId(10L).itemCode("ITEM").siteId(20L).warehouseId(30L).unit("KG")
                .quantity(new BigDecimal("100")).available(new BigDecimal("100"))
                .unitCost(BigDecimal.TEN).build();
        final RefTransactionResponse refs = new RefTransactionResponse();
        final LotService service;

        Fixture() {
            MdItemExchangeService exchanges = mock(MdItemExchangeService.class);
            when(exchanges.convertQuantity(any(RequestContext.class), anyString(), anyString(), anyString(),
                    any(BigDecimal.class), any())).thenAnswer(call -> call.getArgument(4));
            service = new LotService(null, null, null, null, null, exchanges, null, null, null, null);
            refs.setLotMasterDTOs(List.of(stock));
        }

        void process(String transaction, BigDecimal quantity, List<LotMasterDTO> selected) {
            service.baseProcessUpdateLot(context, false, new HashMap<>(), quantity, "KG", 3L, "IN001",
                    transaction, context.getRequestTime(), line, selected, refs);
        }
    }
}
