package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.outbound.model.WmsRequestFulfillment;
import com.xdp.inv.wms.outbound.repository.WmsRequestFulfillmentRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
public class PickingTaskProcessSaveHandler extends AbstractWmsTaskProcessSaveHandler {

    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final LotMasterRepo lotMasterRepo;

    @Override
    public boolean supports(WmsTask task) {
        return task != null
                && ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType());
    }

    @Override
    protected void validateLineCustom(
            RequestContext context,
            WmsTask task,
            WmsTaskLine detail,
            WmsTaskExecutionDTO execution,
            Map<String, com.xdp.inv.model.WarehouseLocation> locationMap
    ) {
        if (!ApplicationConstants.WmsRefType.GI.getCode().equals(detail.getRefType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_ref_type,
                    detail.getId()
            );
        }

        if (detail.getRefId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id,
                    detail.getId()
            );
        }

        if (execution.getActualLocationCode() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id,
                    detail.getId()
            );
        }

        if (execution.getActualLotCode() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found
            );
        }
    }

    @Override
    protected void validateBatchCustom(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap
    ) {
        Set<Long> transactionIds = lines.stream()
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<InvTransaction> transactions = invTransactionRepo.findAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                transactionIds
        );

        Map<Long, InvTransaction> transactionMap = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));

        Set<Long> headerIds = transactions.stream()
                .map(InvTransaction::getInvHeaderId)
                .collect(Collectors.toSet());

        Map<Long, InvHeader> headerMap;

        try (Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(),
                headerIds
        )) {
            headerMap = stream.collect(Collectors.toMap(
                    InvHeader::getId,
                    Function.identity()
            ));
        }

        for (WmsTaskLine line : lines) {
            InvTransaction transaction = transactionMap.get(line.getRefId());
            InvHeader header = transaction == null
                    ? null
                    : headerMap.get(transaction.getInvHeaderId());

            boolean validSource = header != null
                    && ApplicationConstants.TransactionType.GI.getValue()
                    .equals(header.getTransaction())
                    && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                    .equals(header.getRequestSourceType())
                    && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_PENDING);

            if (!validSource) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        header != null ? header.getStatus() : null
                );
            }
        }

        Map<Long, BigDecimal> incomingByTransaction = executions.stream()
                .collect(Collectors.groupingBy(
                        execution -> lineMap.get(execution.getTaskLineId()).getRefId(),
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                WmsTaskExecutionDTO::getActualQuantity,
                                BigDecimal::add
                        )
                ));

        validateActualLots(context, executions, lineMap);

        Map<Long, BigDecimal> remainingClaimByTransaction = loadRemainingClaimByTransaction(
                context,
                transactionIds
        );

        incomingByTransaction.forEach((transactionId, incoming) -> {
            BigDecimal remainingClaim = remainingClaimByTransaction.getOrDefault(
                    transactionId,
                    BigDecimal.ZERO
            );

            if (incoming.compareTo(remainingClaim.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining
                );
            }
        });
    }

    @Override
    public void postProcess(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> executedDeltas
    ) {
        Set<Long> transactionIds = executedDeltas.stream()
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());

        Map<Long, List<WmsRequestFulfillment>> fulfillmentByTransaction;

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvTransactionIdIn(
                        context.getCompanyId(),
                        transactionIds
                )) {
            fulfillmentByTransaction = stream
                    .filter(this::isPickable)
                    .sorted(Comparator.comparing(WmsRequestFulfillment::getId))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getInvTransactionId
                    ));
        }

        List<WmsRequestFulfillment> updates = new ArrayList<>();

        for (WmsTaskLine delta : executedDeltas) {
            BigDecimal remainingPick = delta.getExecutedQuantity();

            for (WmsRequestFulfillment fulfillment : fulfillmentByTransaction.getOrDefault(
                    delta.getRefId(),
                    List.of()
            )) {
                BigDecimal available = fulfillment.getClaimedQuantity()
                        .subtract(fulfillment.getPickedQuantity())
                        .max(BigDecimal.ZERO);

                BigDecimal picked = remainingPick.min(available);

                if (picked.compareTo(ApplicationConstants.EPSILON) < 0) {
                    continue;
                }

                fulfillment.setPickedQuantity(
                        fulfillment.getPickedQuantity().add(picked)
                );

                fulfillment.setState(
                        fulfillment.getPickedQuantity().compareTo(
                                fulfillment.getClaimedQuantity().subtract(ApplicationConstants.EPSILON)
                        ) >= 0
                                ? ApplicationConstants.WmsFulfillmentState.PICKED.name()
                                : ApplicationConstants.WmsFulfillmentState.PICKING.name()
                );

                updates.add(fulfillment);
                remainingPick = remainingPick.subtract(picked);

                if (remainingPick.compareTo(ApplicationConstants.EPSILON) < 0) {
                    break;
                }
            }
        }

        fulfillmentRepo.saveAll(updates);
    }

    private Map<Long, BigDecimal> loadRemainingClaimByTransaction(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvTransactionIdIn(
                        context.getCompanyId(),
                        transactionIds
                )) {
            return stream
                    .filter(this::isPickable)
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getInvTransactionId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> fulfillment.getClaimedQuantity()
                                            .subtract(fulfillment.getPickedQuantity())
                                            .max(BigDecimal.ZERO),
                                    BigDecimal::add
                            )
                    ));
        }
    }

    private void validateActualLots(
            RequestContext context,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap
    ) {
        Set<String> lotCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLotCode)
                .collect(Collectors.toSet());

        Set<String> locationCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLocationCode)
                .collect(Collectors.toSet());

        Map<String, LotMaster> lotMap;

        try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(),
                lotCodes
        )) {
            lotMap = stream.collect(Collectors.toMap(
                    LotMaster::getCode,
                    Function.identity()
            ));
        }

        Map<String, WarehouseLocation> locationMap;

        try (Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(),
                locationCodes
        )) {
            locationMap = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    Function.identity()
            ));
        }

        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineMap.get(execution.getTaskLineId());
            LotMaster lot = lotMap.get(execution.getActualLotCode());
            WarehouseLocation location = locationMap.get(execution.getActualLocationCode());

            boolean validLot = line != null
                    && lot != null
                    && location != null
                    && Objects.equals(lot.getItemId(), line.getItemId())
                    && Objects.equals(lot.getSiteId(), line.getSiteId())
                    && Objects.equals(lot.getWarehouseId(), line.getWarehouseId())
                    && Objects.equals(lot.getLocationId(), location.getId())
                    && lot.getAvailable() != null
                    && lot.getAvailable().compareTo(execution.getActualQuantity()) >= 0;

            if (!validLot) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                );
            }
        }
    }

    private boolean isPickable(WmsRequestFulfillment fulfillment) {
        return Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name()
        ).contains(fulfillment.getState());
    }
}
