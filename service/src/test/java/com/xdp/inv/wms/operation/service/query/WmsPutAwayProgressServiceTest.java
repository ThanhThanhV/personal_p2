package com.xdp.inv.wms.operation.service.query;

import com.xdp.inv.wms.operation.dto.projection.PutAwayProgressProjection;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsPutAwayProgressServiceTest {

    @Mock
    private WmsTaskLineRepo taskLineRepo;

    private WmsPutAwayProgressService service;

    @BeforeEach
    void setUp() {
        service = new WmsPutAwayProgressService(taskLineRepo);
    }

    @Test
    void returnsPlannedAndExecutedQuantityByGrTransaction() {
        Set<Long> transactionIds = Set.of(101L);
        PutAwayProgressProjection projection = projection(
                101L,
                new BigDecimal("10"),
                new BigDecimal("8")
        );
        when(taskLineRepo.sumPutAwayProgressByReferenceIds(
                1L,
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                Set.of(
                        ApplicationConstants.STATUS_REJECTED,
                        ApplicationConstants.STATUS_CANCELLED
                ),
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                transactionIds
        )).thenReturn(Stream.of(projection));

        Map<Long, WmsPutAwayProgressService.PutAwayProgress> result =
                service.getByTransactionIds(1L, transactionIds);

        assertEquals(new BigDecimal("10"), result.get(101L).plannedQuantity());
        assertEquals(new BigDecimal("8"), result.get(101L).executedQuantity());
    }

    @Test
    void returnsEmptyMapWithoutTransactions() {
        assertEquals(Map.of(), service.getByTransactionIds(1L, Set.of()));
    }

    private PutAwayProgressProjection projection(
            Long refId,
            BigDecimal planned,
            BigDecimal executed
    ) {
        return new PutAwayProgressProjection() {
            @Override
            public Long getRefId() {
                return refId;
            }

            @Override
            public BigDecimal getPlannedQuantity() {
                return planned;
            }

            @Override
            public BigDecimal getExecutedQuantity() {
                return executed;
            }
        };
    }
}
