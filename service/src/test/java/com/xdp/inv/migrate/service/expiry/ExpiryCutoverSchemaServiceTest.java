package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaResponse;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.Metadata;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExpiryCutoverSchemaServiceTest {

    @Test
    void invalidContextOrUnconfirmedDdlNeverTouchesDatabase() {
        ExpiryCutoverSchemaRepository repository = mock(ExpiryCutoverSchemaRepository.class);
        ExpiryCutoverSchemaService service = new ExpiryCutoverSchemaService(repository);
        ExpiryCutoverSchemaRequest request = new ExpiryCutoverSchemaRequest();
        assertThatThrownBy(() -> service.prepare(null, request)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.prepare(RequestContext.of(0L, "test"), request))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.prepare(RequestContext.of(137L, "test"), null))
                .isInstanceOf(BusinessException.class);
        request.setCheck(false);
        assertThatThrownBy(() -> service.prepare(RequestContext.of(137L, "test"), request))
                .isInstanceOf(BusinessException.class);
        request.setWritesPausedConfirmed(null);
        assertThatThrownBy(() -> service.prepare(RequestContext.of(137L, "test"), request))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = true)
    void checkOrNullCheckOnlyReadsMetadataEvenWhenSchemaIsMissing(Boolean check) {
        ExpiryCutoverSchemaRepository repository = mock(ExpiryCutoverSchemaRepository.class);
        when(repository.metadata()).thenReturn(new Metadata(Map.of(), List.of()));
        ExpiryCutoverSchemaRequest request = new ExpiryCutoverSchemaRequest();
        request.setCheck(check);
        ExpiryCutoverSchemaResponse response = new ExpiryCutoverSchemaService(repository)
                .prepare(RequestContext.of(137L, "test"), request);
        assertThat(response.isCheck()).isTrue();
        assertThat(response.isBlocked()).isTrue();
        assertThat(response.isChanged()).isFalse();
        assertThat(response.getIssues()).anyMatch(issue -> issue.action().equals("MISSING_CORE_TABLE"));
        verify(repository).metadata();
        verify(repository, never()).acquire(true);
        verify(repository, never()).prepare();
    }

    @Test
    void busySchemaFailsBeforeMetadataOrDdl() {
        ExpiryCutoverSchemaRepository repository = mock(ExpiryCutoverSchemaRepository.class);
        ExpiryCutoverSchemaRequest request = new ExpiryCutoverSchemaRequest();
        request.setCheck(false);
        request.setWritesPausedConfirmed(true);
        assertThatThrownBy(() -> new ExpiryCutoverSchemaService(repository)
                .prepare(RequestContext.of(137L, "test"), request)).isInstanceOf(BusinessException.class);
        verify(repository, never()).metadata();
        verify(repository, never()).prepare();
    }
}
