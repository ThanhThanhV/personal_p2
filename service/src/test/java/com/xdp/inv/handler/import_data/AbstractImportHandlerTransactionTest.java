package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AbstractImportHandlerTransactionTest {

    @ParameterizedTest
    @ValueSource(strings = {"success", "serial", "details", "total", "serialSql"})
    void importDungTransactionTemplateRollbackCaPhieuVaGiuChiTietLoi(String outcome) throws Exception {
        Fixture fixture = new Fixture();
        BusinessException original = new BusinessException(ValidationCode.inv_header_validate_persistence_failed);
        ImportErrors serialErrors = new ImportErrors();
        serialErrors.addHeaderText(1L, "serial", "Serial khong hop le");
        when(fixture.serials.createForImport(fixture.context, fixture.header)).thenReturn(outcome.equals("serial")
                ? ImportResult.errors(1, serialErrors) : ImportResult.success(1));
        if (outcome.equals("details")) {
            doThrow(original).when(fixture.headerSql).processSaveAll(any(), any(), any());
        } else if (outcome.equals("total")) {
            doThrow(original).when(fixture.headerSql).calculateTotals(any(), any(), any());
        } else if (outcome.equals("serialSql")) {
            when(fixture.serials.createForImport(fixture.context, fixture.header)).thenThrow(original);
        }
        InvHeaderService service = mock(InvHeaderService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "transactionTemplate", fixture.transaction);
        ImportRequest request = new ImportRequest();
        request.setType("GR");
        request.setHeaders(List.of(fixture.header));
        ImportHandlerFactory factory = mock(ImportHandlerFactory.class);
        when(factory.importData(fixture.context, request)).thenAnswer(call ->
                fixture.handler.importData(fixture.context, request.getHeaders()));

        try (var accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(ImportHandlerFactory.class)).thenReturn(factory);
            if (outcome.equals("success") || outcome.equals("serial")) {
                ImportResult result = service.importData(fixture.context, request);
                assertThat(result.isSuccess()).isEqualTo(outcome.equals("success"));
                if (outcome.equals("serial")) {
                    assertThat(result.getErrors().getHeaders()).containsAllEntriesOf(serialErrors.getHeaders());
                }
            } else {
                assertThatThrownBy(() -> service.importData(fixture.context, request)).isSameAs(original);
            }
        }
        if (outcome.equals("total")) verify(fixture.headerSql, never()).processSaveAll(any(), any(), any());
        else verify(fixture.headerSql).processSaveAll(eq(fixture.connection), eq(fixture.context), any());
        if (outcome.equals("details")) {
            verifyNoInteractions(fixture.headers, fixture.serials);
        }
        if (outcome.equals("success")) {
            verify(fixture.connection).commit();
            verify(fixture.connection, never()).rollback();
        } else {
            verify(fixture.connection).rollback();
            verify(fixture.connection, never()).commit();
        }
        verify(fixture.connection).close();
    }

    @Test
    void importKhongCoTransactionThiChanTruocKhiLuu() throws Exception {
        Fixture fixture = new Fixture();
        assertThatThrownBy(() -> fixture.handler.importData(fixture.context, List.of(fixture.header)))
                .isInstanceOfSatisfying(BusinessException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_transaction_required.getCode()));
        verifyNoInteractions(fixture.headerSql, fixture.headers, fixture.serials);
        verify(fixture.connection, never()).commit();
        verify(fixture.connection).close();
    }

    private static class Fixture {
        final DataSource dataSource = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final AbstractImportHandler handler = mock(AbstractImportHandler.class, CALLS_REAL_METHODS);
        final InvHeaderCustomRepo headerSql = mock(InvHeaderCustomRepo.class);
        final InvHeaderRepo headers = mock(InvHeaderRepo.class);
        final SerialFacade serials = mock(SerialFacade.class);
        final RequestContext context = RequestContext.of(137L, "test");
        final InvHeaderDTO header;
        final TransactionTemplate transaction;

        Fixture() throws Exception {
            doCallRealMethod().when(headerSql).processSaveAllWithTotals(any(), any(), any());
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            handler.setSpringDataSource(dataSource);
            ReflectionTestUtils.setField(handler, "tenantManager", mock(TenantManager.class));
            ReflectionTestUtils.setField(handler, "invHeaderCustomRepo", headerSql);
            ReflectionTestUtils.setField(handler, "invHeaderRepo", headers);
            ReflectionTestUtils.setField(handler, "serialFacade", serials);
            when(handler.getType()).thenReturn(TransactionType.GR);
            Instant date = Instant.parse("2026-10-09T08:44:17Z");
            header = InvHeaderDTO.builder().id(1L).checkId(1L).transCode("INV-01")
                    .transDate(date).documentDate(date).transaction("GR").build();
            TransactionTypeDTO type = new TransactionTypeDTO();
            type.setType("GR-DR");
            String dateKey = DateUtils.formatDate(date, DateUtils.PATTERN_DATE_FORMAT_DMY);
            RefTransactionResponse references = new RefTransactionResponse();
            references.setTransactionTypeDTOMap(Map.of("INV-01", type));
            references.setPeriodDTOMap(Map.of(dateKey, PeriodDTO.builder().code("202610").build()));
            references.setCheckPeriodDTOMap(Map.of(dateKey, CheckPeriodDTO.builder().open(true).build()));
            doReturn(references).when(handler).initData(any(), any());
            doNothing().when(handler).initHeader(any(), any());
            transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        }
    }
}
