package com.xdp.inv.service;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Gia lap doi kho giua luc doc phieu va lay khoa, phai chan truoc tinh ton. */
@ExtendWith(MockitoExtension.class)
class InvHeaderServiceAuditLockSnapshotTest {
    @Mock InvTransactionRepo repo;
    @Mock TransactionTemplate transactionTemplate;
    @Mock
    ReceiptExpiryService receiptExpiryService;
    @InjectMocks InvHeaderService service;

    @BeforeEach
    void transactionBoundary() {
        when(transactionTemplate.execute(ArgumentMatchers.any())).thenAnswer(call ->
                ((TransactionCallback<?>) call.getArgument(0)).doInTransaction(null));
    }

    @Test
    void bucketVuaBiDoiPhaiChanViChuaDuocKhoa() {
        RequestContext context = RequestContext.of(137L, "test");
        InvTransaction row = InvTransaction.builder().id(101L).itemId(1L).siteId(2L).warehouseId(99L).status(1).build();
        when(repo.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(Stream.of(row));
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service,
                "validateAuditStockLockSnapshot", context, 100L, stockKeys(3L)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void bucketVanTrongTapKhoaDuocPhepTinhTon() {
        RequestContext context = RequestContext.of(137L, "test");
        InvTransaction row = InvTransaction.builder().id(101L).itemId(1L).siteId(2L).warehouseId(3L).status(1).build();
        when(repo.findByCompanyIdAndInvHeaderId(137L, 100L)).thenReturn(Stream.of(row));
        assertThatCode(() -> ReflectionTestUtils.invokeMethod(service,
                "validateAuditStockLockSnapshot", context, 100L, stockKeys(3L))).doesNotThrowAnyException();
    }

    private Set<String> stockKeys(long warehouseId) {
        return Set.of(RedisLockService.LockKeyBuilder.itemSite(137L, 1L, 2L),
                RedisLockService.LockKeyBuilder.itemWarehouse(137L, 1L, 2L, warehouseId, null));
    }
}
