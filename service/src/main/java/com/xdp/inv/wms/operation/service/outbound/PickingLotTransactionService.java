package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class PickingLotTransactionService {

    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final InvHeaderRepo invHeaderRepo;
    private final LotMasterRepo lotMasterRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final LotTransactionRepo lotTransactionRepo;

    @Transactional
    public void synchronize(RequestContext context, Set<Long> transactionIds) {
        List<WmsPickingExecution> executions = loadExecutions(context, transactionIds);
        Map<Long, InvTransaction> transactionMap;
        try (Stream<InvTransaction> stream = invTransactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                transactionIds
        )) {
            transactionMap = stream.collect(Collectors.toMap(
                    InvTransaction::getId,
                    Function.identity()
            ));
        }

        Map<Long, InvHeader> headerMap = loadHeaders(context, transactionMap);
        Map<Long, LotMaster> lotMap = loadLots(context, executions);
        Map<Long, WarehouseLocation> locationMap = loadLocations(context, executions);

        Map<PickedLotKey, BigDecimal> quantityByActualLot = executions.stream()
                .collect(Collectors.groupingBy(
                        execution -> new PickedLotKey(
                                execution.getInvTransactionId(),
                                execution.getLotId(),
                                effectiveLocationId(execution)
                        ),
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                WmsPickingExecution::getQuantity,
                                BigDecimal::add
                        )
                ));

        List<LotTransaction> existing;
        try (Stream<LotTransaction> stream = lotTransactionRepo
                .findByCompanyIdAndInvTransactionIdIn(
                        context.getCompanyId(),
                        transactionIds
                )) {
            existing = stream.toList();
        }

        // GI đang PENDING nên LotTransaction chỉ được thay đổi qua execution picking có kiểm soát.
        lotTransactionRepo.deleteAll(existing);
        lotTransactionRepo.saveAll(buildActualLotTransactions(
                context,
                quantityByActualLot,
                transactionMap,
                headerMap,
                lotMap,
                locationMap
        ));
    }

    private List<WmsPickingExecution> loadExecutions(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                        context.getCompanyId(),
                        transactionIds,
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                        )
                )) {
            return stream.toList();
        }
    }

    private Map<Long, InvHeader> loadHeaders(
            RequestContext context,
            Map<Long, InvTransaction> transactionMap
    ) {
        Set<Long> headerIds = transactionMap.values().stream()
                .map(InvTransaction::getInvHeaderId)
                .collect(Collectors.toSet());

        try (Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(),
                headerIds
        )) {
            return stream.collect(Collectors.toMap(InvHeader::getId, Function.identity()));
        }
    }

    private Map<Long, LotMaster> loadLots(
            RequestContext context,
            List<WmsPickingExecution> executions
    ) {
        Set<Long> lotIds = executions.stream()
                .map(WmsPickingExecution::getLotId)
                .collect(Collectors.toSet());

        try (Stream<LotMaster> stream = lotMasterRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                lotIds
        )) {
            return stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }
    }

    private Map<Long, WarehouseLocation> loadLocations(
            RequestContext context,
            List<WmsPickingExecution> executions
    ) {
        Set<Long> locationIds = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getSourceLocationId(),
                        execution.getTargetLocationId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (locationIds.isEmpty()) {
            return Map.of();
        }

        try (Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(),
                locationIds
        )) {
            return stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
        }
    }

    private List<LotTransaction> buildActualLotTransactions(
            RequestContext context,
            Map<PickedLotKey, BigDecimal> quantityByActualLot,
            Map<Long, InvTransaction> transactionMap,
            Map<Long, InvHeader> headerMap,
            Map<Long, LotMaster> lotMap,
            Map<Long, WarehouseLocation> locationMap
    ) {
        return quantityByActualLot.entrySet().stream()
                .<LotTransaction>map(entry -> {
                    PickedLotKey key = entry.getKey();
                    InvTransaction transaction = transactionMap.get(key.transactionId());
                    InvHeader header = transaction != null
                            ? headerMap.get(transaction.getInvHeaderId())
                            : null;
                    LotMaster lot = lotMap.get(key.lotId());
                    WarehouseLocation location = locationMap.get(key.locationId());

                    if (transaction == null || header == null || lot == null || location == null) {
                        throw new BusinessException(
                                ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source
                        );
                    }

                    return LotTransaction.fromPicking(
                            context,
                            header,
                            transaction,
                            lot,
                            location,
                            entry.getValue()
                    );
                })
                .toList();
    }

    private Long effectiveLocationId(WmsPickingExecution execution) {
        return ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                .equals(execution.getLocationMode())
                ? execution.getTargetLocationId()
                : execution.getSourceLocationId();
    }

    private record PickedLotKey(
            Long transactionId,
            Long lotId,
            Long locationId
    ) {
    }
}
