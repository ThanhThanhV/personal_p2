package com.xdp.inv.migrate.service.revalue;

import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RevaluePeriodGuardTest {

    private final ExecuteErpMdService masterData = mock(ExecuteErpMdService.class);
    private final RevaluePeriodGuard guard = new RevaluePeriodGuard(masterData);
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final List<Instant> dates = List.of(Instant.parse("2026-06-01T00:00:00Z"),
            Instant.parse("2026-07-01T00:00:00Z"));

    @Test
    void openInventoryCannotOverrideAClosedAllPeriod() {
        List<String> formatted = DateUtils.formatDates(dates);
        when(masterData.getCheckPeriodByMap(context, "ALL", dates)).thenReturn(Map.of(
                formatted.getFirst(), CheckPeriodDTO.builder().open(true).build(),
                formatted.getLast(), CheckPeriodDTO.builder().open(false).build()));
        when(masterData.getCheckPeriodByMap(context, "INV", dates)).thenReturn(Map.of(
                formatted.getFirst(), CheckPeriodDTO.builder().open(true).build(),
                formatted.getLast(), CheckPeriodDTO.builder().open(true).build()));
        assertThatThrownBy(() -> guard.validate(context, dates)).hasMessageContaining(formatted.getLast());
        verify(masterData).getCheckPeriodByMap(context, "ALL", dates);
        verify(masterData).getCheckPeriodByMap(context, "INV", dates);
    }

    @Test
    void missingPeriodDoesNotDefaultToOpen() {
        when(masterData.getCheckPeriodByMap(context, "ALL", dates)).thenReturn(Map.of());
        when(masterData.getCheckPeriodByMap(context, "INV", dates)).thenReturn(Map.of());
        assertThatThrownBy(() -> guard.validate(context, dates)).hasMessageContaining("chưa được MD xác nhận mở kỳ");
    }

    @Test
    void masterDataFailureShowsActionableMessageAndKeepsTheCause() {
        IllegalStateException cause = new IllegalStateException("test connection failure");
        when(masterData.getCheckPeriodByMap(context, "ALL", dates)).thenThrow(cause);
        assertThatThrownBy(() -> guard.validate(context, dates)).hasMessageContaining("Master Data")
                .hasMessageContaining("Chưa ghi dữ liệu").hasCause(cause);
    }
}
