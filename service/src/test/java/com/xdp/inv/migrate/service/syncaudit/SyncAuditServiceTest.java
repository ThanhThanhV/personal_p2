package com.xdp.inv.migrate.service.syncaudit;

import com.xdp.inv.migrate.dto.syncaudit.SyncAuditSearchRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class SyncAuditServiceTest {

    private final SyncAuditRepository repository = mock(SyncAuditRepository.class);
    private final SyncAuditService service = new SyncAuditService(repository);
    private final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void invalidCompanyFailsBeforeDatabase(int company) {
        assertThatThrownBy(() -> service.search(RequestContext.of((long) company, "test"), null))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void historyRequiresCodesAndRejectsBlankRatherThanReadingAllLogs() {
        assertThatThrownBy(() -> service.history(context, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.history(context,
                SyncAuditSearchRequest.builder().codes(List.of("  ")).build()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void invalidPageAndFilterSizeFailBeforeDatabase() {
        assertThatThrownBy(() -> service.search(context, SyncAuditSearchRequest.builder().size(501).build()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(context, SyncAuditSearchRequest.builder().page(-1).build()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(context, SyncAuditSearchRequest.builder()
                .codes(Collections.nCopies(501, "GR-1")).build()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void invalidDatesAndStateFailBeforeDatabase() {
        assertThatThrownBy(() -> service.search(context, SyncAuditSearchRequest.builder()
                .fromDate(LocalDate.of(2026, 10, 31)).toDate(LocalDate.of(2026, 10, 1)).build()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(context, SyncAuditSearchRequest.builder()
                .states(List.of("SYNCED")).build())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void preservesBusinessErrorButDoesNotExposeTechnicalSqlOrStackTrace() {
        assertThat(SyncAuditMessages.safeError("Phiếu GR-01 thiếu kho K01, cần cập nhật cấu hình."))
                .isEqualTo("Phiếu GR-01 thiếu kho K01, cần cập nhật cấu hình.");
        assertThat(SyncAuditMessages.safeError(null)).isNull();
        assertThat(SyncAuditMessages.safeError("")).isNull();
        assertThat(SyncAuditMessages.safeError("PSQLException: select secret from private_table"))
                .doesNotContain("secret", "private_table", "PSQLException");
        assertThat(SyncAuditMessages.safeError("password=private"))
                .doesNotContain("password", "private");
        assertThat(SyncAuditMessages.safeError("{\"accessToken\":\"private\"}"))
                .doesNotContain("accessToken", "private");
    }
}
