package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra routing thực tế; chỉ thay biên lưu DB, master data và gửi GL. */
class GrPoSyncStatusTest {
    @Test
    void thieuCoAutoHoacDongNhapPhaiDungTruocKhiLuu() {
        GrSyncHandler handler = new GrSyncHandler(org.mockito.Mockito.mock(GrPoRefService.class));
        RequestContext context = RequestContext.of(137L, "gr-test");
        InvHeaderDTO header = InvHeaderDTO.builder().transaction("GR").transType("GR-PO").syncAuto(null).build();
        assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray().add(new JsonObject())))
                .isInstanceOf(BusinessException.class);
        header.setSyncAuto(false);
        assertThatThrownBy(() -> handler.processSync(context, header, new JsonArray()))
                .isInstanceOf(BusinessException.class);
    }

    static Stream<Arguments> statuses() {
        return Stream.of(true, false).flatMap(auto -> Stream.of(null, 0, 1, 2, 3, 4, 5, 6, 7, 8)
                .map(status -> Arguments.of(auto, status)));
    }

    @ParameterizedTest
    @MethodSource("statuses")
    void trangThaiNguonKhongDuocLamLechLifecycleKho(boolean auto, Integer sourceStatus) {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(137L, "gr-test");
        InvHeaderDTO header = InvHeaderDTO.builder().code("GR-PO-TEST").transaction("GR")
                .transType("GR-PO").transCode("IN001").syncAuto(auto).status(sourceStatus)
                .documentDate(Instant.parse("2026-09-01T00:00:00Z")).build();
        JsonObject row = new JsonObject().put("id", 10L).put("status", sourceStatus)
                .put("itemId", 20L).put("quantity", new BigDecimal("2"))
                .put("unitCost", new BigDecimal("10")).put("totalAmount", new BigDecimal("20"));

        assertThat(handler.processSync(context, header, new JsonArray().add(row)))
                .containsEntry("status", "success");
        int expected = auto ? 1 : 5;
        assertThat(header.getStatus()).isEqualTo(expected);
        assertThat(header.getTransactions()).singleElement().satisfies(line -> {
            assertThat(line.getStatus()).isEqualTo(expected);
            assertThat(line.getRefId()).isEqualTo(10L);
            assertThat(line.getQuantity()).isEqualByComparingTo("2");
        });
        if (auto) {
            verify(handler.factory).calculateSync(eq(context), eq("GR"), any(), eq(false));
            assertThat(handler.saved).isNull();
            assertThat(handler.glCalls).isEqualTo(1);
        } else {
            verifyNoInteractions(handler.factory);
            assertThat(handler.saved.getHeader()).isSameAs(header);
            assertThat(handler.saved.getInvTransactions().getFirst().getStatus()).isEqualTo(5);
            assertThat(handler.glCalls).isZero();
        }
    }

    private static class TestHandler extends GrSyncHandler {
        final CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        HeaderRequest saved;
        int glCalls;

        TestHandler() {
            super(mock(GrPoRefService.class));
            invHeaderRepo = mock(InvHeaderRepo.class);
            supportService = mock(SupportService.class);
            itemService = mock(ItemService.class);
            executeErpMdService = mock(ExecuteErpMdService.class);
            accountUsageValidator = mock(AccountUsageValidator.class);
            invAccountingService = mock(InvAccountingService.class);
            coElementService = mock(CoElementService.class);
            when(itemService.findMapByIds(any(), any())).thenReturn(Map.of(20L,
                    ItemDTO.builder().id(20L).code("ITEM").unit("KG").status(1).build()));
            when(factory.calculateSync(any(), eq("GR"), any(), eq(false)))
                    .thenReturn(Map.of("status", "success"));
        }

        @Override
        protected LotAssignmentPolicyService lotPolicy() {
            LotAssignmentPolicyService policy = mock(LotAssignmentPolicyService.class);
            when(policy.prepareDraftCatalogs(any(), any(), any(), eq(true)))
                    .thenReturn(LotAssignmentPolicyService.ReceiptCatalogs.empty());
            return policy;
        }

        @Override
        protected void lockExpiryItems(RequestContext context, Set<Long> ids) {
        }

        @Override protected Map<Long, ItemDTO> validateTransactionIds(RequestContext context, List<InvTransactionDTO> rows) { return itemService.findMapByIds(context, Set.of(20L)); }
        @Override protected CalculationHandlerFactory getCalculationHandlerFactory() { return factory; }
        @Override protected void saveBatchAll(RequestContext context, HeaderRequest request) { saved = request; }
        @Override protected void syncErpGL(RequestContext context, InvHeaderDTO header,
                List<InvAccountingDTO> accounts, List<CoElement> elements, Set<String> codes) { glCalls++; }
    }
}
