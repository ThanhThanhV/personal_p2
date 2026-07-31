package com.xdp.inv.wms.operation.service.query;

import com.xdp.inv.wms.operation.dto.projection.PutAwayProgressProjection;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WmsPutAwayProgressService {

    private final WmsTaskLineRepo taskLineRepo;

    @Transactional(readOnly = true)
    public Map<Long, PutAwayProgress> getByTransactionIds(
            Long companyId,
            Set<Long> transactionIds
    ) {
        if (transactionIds == null || transactionIds.isEmpty()) {
            return Map.of();
        }

        try (Stream<PutAwayProgressProjection> stream =
                     taskLineRepo.sumPutAwayProgressByReferenceIds(
                             companyId,
                             ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                             Set.of(
                                     ApplicationConstants.STATUS_REJECTED,
                                     ApplicationConstants.STATUS_CANCELLED
                             ),
                             ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                             transactionIds
                     )) {
            return stream.collect(Collectors.toMap(
                    PutAwayProgressProjection::getRefId,
                    projection -> new PutAwayProgress(
                            safe(projection.getPlannedQuantity()),
                            safe(projection.getExecutedQuantity())
                    ),
                    PutAwayProgress::merge
            ));
        }
    }

    private static BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    public record PutAwayProgress(
            BigDecimal plannedQuantity,
            BigDecimal executedQuantity
    ) {
        private PutAwayProgress merge(PutAwayProgress other) {
            return new PutAwayProgress(
                    plannedQuantity.add(other.plannedQuantity),
                    executedQuantity.add(other.executedQuantity)
            );
        }
    }
}
