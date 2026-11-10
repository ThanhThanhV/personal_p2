package com.xdp.inv.report.slow_moving;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsRequest;
import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsResponse;
import com.xdp.inv.report.slow_moving.repository.SlowMovingItemsRepository;
import com.xdp.inv.report.slow_moving.service.SlowMovingItemsService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlowMovingItemsMdTest {

    @Test
    void oneMdBatchFeedsCheckpointMovementsAndLastIssueBeforeSortingAndPaging() {
        SlowMovingItemsRepository repository = mock(SlowMovingItemsRepository.class);
        ReportScalePolicy scale = mock(ReportScalePolicy.class);
        ItemSharedService items = mock(ItemSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
                mock(SiteSharedService.class), mock(WarehouseSharedService.class), mock(WarehouseLocationSharedService.class));
        SlowMovingItemsService service = new SlowMovingItemsService(repository, scale, catalog, new ObjectMapper());
        RequestContext context = RequestContext.of(137L, "tester");
        LocalDate checkpoint = LocalDate.of(2026, 9, 1);
        SlowMovingItemsRequest request = new SlowMovingItemsRequest();
        request.setToDate(LocalDate.of(2026, 11, 6));
        request.setDays(30);
        request.setItemIds(List.of(10L, 11L));
        request.setUnits(List.of("EA"));
        when(repository.latestClosedCheckpoint(137L, request.getToDate().withDayOfMonth(1))).thenReturn(checkpoint);
        when(repository.findItemIds(137L, checkpoint, DateUtils.toDate(checkpoint.plusMonths(1)),
                DateUtils.toDate(request.getToDate().plusDays(1)), request.getItemIds())).thenReturn(Set.of(10L, 11L));
        when(items.findMapByIds(137L, "tester", Set.of(10L, 11L))).thenReturn(Map.of(
                10L, ItemDTO.builder().id(10L).code("MD-A").name("MD item A").unit("EA").pricingMethod("MOVING_AVERAGE").build(),
                11L, ItemDTO.builder().id(11L).code("MD-B").name("MD item B").unit("EA").pricingMethod("FIFO").build()));
        AtomicReference<String> payload = new AtomicReference<>();
        AtomicReference<Map<Long, ItemDTO>> references = new AtomicReference<>();
        when(repository.checkpoints(anyLong(), any(), anyList(), anyList(), anyString(), anyMap())).thenAnswer(call -> {
            payload.set(call.getArgument(4));
            Map<Long, ItemDTO> metadata = call.getArgument(5);
            references.set(metadata);
            return List.of(new SlowMovingItemsRepository.Checkpoint(10L, metadata.get(10L).getCode(),
                            metadata.get(10L).getName(), "EA", "MOVING_AVERAGE", new BigDecimal("10"), new BigDecimal("100")),
                    new SlowMovingItemsRepository.Checkpoint(11L, metadata.get(11L).getCode(),
                            metadata.get(11L).getName(), "EA", "FIFO", new BigDecimal("5"), new BigDecimal("50")));
        });
        when(repository.movements(anyLong(), any(), any(), anyList(), anyList(), anyString(), anyMap())).thenAnswer(call -> {
            assertThat((String) call.getArgument(5)).isEqualTo(payload.get());
            assertThat((Map<Long, ItemDTO>) call.getArgument(6)).isSameAs(references.get());
            return List.of(new SlowMovingItemsRepository.Movement(1L, 10L, "EA", Instant.EPOCH,
                            new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("200"),
                            "INCREASE", "GR", "GR", null, "MOVING_AVERAGE", "MD-A", "MD item A"),
                    new SlowMovingItemsRepository.Movement(2L, 10L, "EA", Instant.EPOCH,
                            new BigDecimal("5"), BigDecimal.ONE, BigDecimal.ONE,
                            "DECREASE", "GI", "GI", null, "MOVING_AVERAGE", "MD-A", "MD item A"));
        });
        when(repository.lastOutbounds(anyLong(), any(), anyList(), anyString())).thenAnswer(call -> {
            assertThat((String) call.getArgument(3)).isEqualTo(payload.get());
            return List.of(new SlowMovingItemsRepository.LastOutbound(10L, "EA", DateUtils.toDate(LocalDate.of(2026, 10, 1))));
        });
        when(scale.resolve(context)).thenReturn(new ReportScalePolicy.Scale(6, 6));

        SlowMovingItemsResponse result = service.search(context, request, 0, 1);

        assertThat(result.totalElements()).isEqualTo(2);
        assertThat(result.content()).hasSize(1);
        assertThat(result.content().getFirst().itemCode()).isEqualTo("MD-A");
        assertThat(result.content().getFirst().itemName()).isEqualTo("MD item A");
        assertThat(result.content().getFirst().quantity()).isEqualByComparingTo("15");
        assertThat(result.content().getFirst().amount()).isEqualByComparingTo("225");
        verify(items).findMapByIds(137L, "tester", Set.of(10L, 11L));
        verify(items).findExchangeMapByItemIds(137L, "tester", Set.of(10L, 11L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void checkpointQueryReadsOnlyLedgerColumnsAndMapsNamesFromTheSuppliedMdBatch() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        SlowMovingItemsRepository repository = new SlowMovingItemsRepository(jdbc);
        ReflectionTestUtils.setField(repository, "schema", "scm_inv_service");
        ResultSet rows = mock(ResultSet.class);
        when(rows.getLong("item_id")).thenReturn(10L);
        when(rows.getString("unit")).thenReturn("EA");
        when(rows.getBigDecimal("quantity")).thenReturn(new BigDecimal("7.123456789012"));
        when(rows.getBigDecimal("amount")).thenReturn(new BigDecimal("12.123456789012"));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            String sql = call.getArgument(0);
            assertThat(sql).contains("JOIN md_items i", "COALESCE(s.unit, i.unit)", "GROUP BY s.item_id")
                    .doesNotContain("scm_inv_service.item ", "AS item_code", "AS item_name", "CAST(NULL");
            MapSqlParameterSource parameters = call.getArgument(1);
            assertThat(parameters.getValue("catalog")).isEqualTo("[]");
            RowMapper<SlowMovingItemsRepository.Checkpoint> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(rows, 0));
        });

        List<SlowMovingItemsRepository.Checkpoint> result = repository.checkpoints(137L, LocalDate.of(2026, 9, 1),
                List.of(10L), List.of("EA"), "[]", Map.of(10L,
                        ItemDTO.builder().id(10L).code("MD-ITEM").name("MD name").pricingMethod("FIFO").build()));

        assertThat(result.getFirst().itemCode()).isEqualTo("MD-ITEM");
        assertThat(result.getFirst().itemName()).isEqualTo("MD name");
        assertThat(result.getFirst().quantity()).isEqualByComparingTo("7.123456789012");
        assertThat(result.getFirst().amount()).isEqualByComparingTo("12.123456789012");
        verify(rows, never()).getString("item_code");
        verify(rows, never()).getString("item_name");
    }
}
