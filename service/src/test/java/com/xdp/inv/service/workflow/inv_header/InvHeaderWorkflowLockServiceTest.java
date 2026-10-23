package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Gia lap doi kho giua luc doc phieu va lay khoa, phai chan truoc tinh ton.
 */
@ExtendWith(MockitoExtension.class)
class InvHeaderWorkflowLockServiceTest {
    @Mock
    InvHeaderWriter headerWriter;
    @Mock
    InvTransactionRepo repo;
    @Mock
    TransactionTemplate transactionTemplate;
    @Mock
    InvHeaderRepo headers;
    @Mock
    LotTransactionRepo lots;
    @Mock
    EntityManager entityManager;
    @Mock
    AdjustAuditTransactionBusiness audit;
    @Mock
    ConfigService configuration;
    InvHeaderWorkflowLockService service;

    @BeforeEach
    void transactionBoundary() {
        InvHeaderDocumentReader documents =
                new InvHeaderDocumentReader(headers, headerWriter, repo, lots, null, transactionTemplate,
                        entityManager);
        service = new InvHeaderWorkflowLockService(documents, null, audit, null, null, configuration, null);
        when(transactionTemplate.execute(ArgumentMatchers.any())).thenAnswer(call ->
                ((TransactionCallback<?>) call.getArgument(0)).doInTransaction(null));
        when(headers.findByCompanyIdAndId(137L, 100L)).thenReturn(Optional.of(InvHeader.builder()
                .id(100L).companyId(137L).type("AUDIT").transaction("ADJ-IN").build()));
    }

    @Test
    void bucketVuaBiDoiPhaiChanViChuaDuocKhoa() {
        RequestContext context = RequestContext.of(137L, "test");
        InvTransaction row = InvTransaction.builder().id(101L).itemId(1L).siteId(2L).warehouseId(99L).status(1).build();
        when(repo.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(Stream.of(row));
        assertThatThrownBy(() -> service.validateLockedSnapshot(context, plan()))
                .isInstanceOf(BusinessException.class);
        verify(audit).lockDocument(context, 100L);
        verify(entityManager).detach(row);
    }

    @Test
    void bucketVanTrongTapKhoaDuocPhepTinhTon() {
        RequestContext context = RequestContext.of(137L, "test");
        InvTransaction row = InvTransaction.builder().id(101L).itemId(1L).siteId(2L).warehouseId(3L).status(1).build();
        when(repo.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(Stream.of(row));
        assertThatCode(
                () -> service.validateLockedSnapshot(context, plan())).doesNotThrowAnyException();
        verify(audit).lockDocument(context, 100L);
        verify(entityManager).detach(row);
    }

    private LockPlan plan() {
        return new LockPlan(100L, List.of(RedisLockService.LockKeyBuilder.itemSite(137L, 1L, 2L),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, 1L, 2L, 3L, null),
                RedisLockService.LockKeyBuilder.invHeader(137L, 100L),
                RedisLockService.LockKeyBuilder.wmsRequest(137L, 100L)), false, true);
    }
}
