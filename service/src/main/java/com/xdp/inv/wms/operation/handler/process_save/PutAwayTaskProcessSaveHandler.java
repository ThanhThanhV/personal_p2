package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Strategy/Handler implementation for processing WMS PUT_AWAY tasks.
 */
@Component
@Slf4j
public class PutAwayTaskProcessSaveHandler extends AbstractWmsTaskProcessSaveHandler {

    @Autowired
    private InvHeaderRepo invHeaderRepo;

    @Autowired
    private InvTransactionRepo invTransactionRepo;

    @Autowired
    private LotTransactionRepo lotTransactionRepo;

    @Autowired
    private ItemRepo itemRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

    @Autowired
    private InvHeaderService invHeaderService;

    @Autowired
    private WmsTaskLineRepo taskLineRepo;

    @Autowired
    private WmsTaskRepo taskRepo;

    @Override
    public boolean supports(WmsTask task) {
        return task != null && ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType());
    }

    @Override
    protected void validateLineCustom(RequestContext context, WmsTask task, WmsTaskLine detail,
                                      WmsTaskExecutionDTO execution, Map<String, WarehouseLocation> locMap) {
        log.info("Validating Put Away custom rules for task detail line: {}", detail.getId());

        // 1. Kiểm tra đơn lẻ: số lượng thực tế cất hàng không vượt quá số lượng giao của dòng tác vụ
        if (execution.getActualQuantity().compareTo(detail.getQuantity()) > 0) {
            throw new com.xdp.lib.exceptions.BusinessException(ApplicationConstants.ValidationCode.transaction_validate_check_value_gr_quantity_exceed);
        }
    }

    @Autowired
    private ItemLocationCalculationProcessor itemLocationCalculationProcessor;

    @Override
    public void preProcess(RequestContext context, WmsTask task, List<WmsTaskLine> lines,
                           List<WmsTaskExecutionDTO> executions) {
        Map<Long, WmsTaskLine> lineById = lines.stream()
                .collect(java.util.stream.Collectors.toMap(WmsTaskLine::getId, line -> line));
        Map<Long, BigDecimal> incomingByRefId = new HashMap<>();
        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineById.get(execution.getTaskLineId());
            if (line == null || line.getRefId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
            }
            incomingByRefId.merge(line.getRefId(), execution.getActualQuantity(), BigDecimal::add);
        }

        List<InvTransaction> sourceLines = invTransactionRepo.findAllByCompanyIdAndIdIn(
                context.getCompanyId(), incomingByRefId.keySet());
        Map<Long, InvTransaction> sourceById = sourceLines.stream()
                .collect(java.util.stream.Collectors.toMap(InvTransaction::getId, source -> source));
        if (sourceById.size() != incomingByRefId.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }

        List<WmsTaskLine> referencedLines = taskLineRepo.findByCompanyIdAndRefIdIn(
                context.getCompanyId(), incomingByRefId.keySet());
        Set<Long> relatedTaskIds = referencedLines.stream().map(WmsTaskLine::getTaskId)
                .filter(id -> !Objects.equals(id, task.getId())).collect(Collectors.toSet());
        Map<Long, WmsTask> relatedTasks = relatedTaskIds.isEmpty() ? Map.of() : taskRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), relatedTaskIds).stream()
                .collect(Collectors.toMap(WmsTask::getId, related -> related));
        Map<Long, BigDecimal> reservedByRefId = new HashMap<>();
        for (WmsTaskLine referenced : referencedLines) {
            if (Objects.equals(referenced.getTaskId(), task.getId())) continue;
            WmsTask related = relatedTasks.get(referenced.getTaskId());
            if (related == null
                    || ApplicationConstants.STATUS_REJECTED.equals(related.getStatus())
                    || ApplicationConstants.STATUS_CANCELLED.equals(related.getStatus())) continue;
            BigDecimal quantity = referenced.getExecutedQuantity() != null
                    && referenced.getExecutedQuantity().signum() > 0
                    ? referenced.getExecutedQuantity() : referenced.getQuantity();
            reservedByRefId.merge(referenced.getRefId(), quantity, BigDecimal::add);
        }

        for (Map.Entry<Long, BigDecimal> entry : incomingByRefId.entrySet()) {
            BigDecimal sourceQuantity = sourceById.get(entry.getKey()).getQuantity();
            BigDecimal total = reservedByRefId.getOrDefault(entry.getKey(), BigDecimal.ZERO).add(entry.getValue());
            if (sourceQuantity == null || total.compareTo(sourceQuantity) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.transaction_validate_check_value_gr_quantity_exceed);
            }
        }
    }

    @Override
    public void postProcess(RequestContext context, WmsTask task, List<WmsTaskLine> completedDetails) {
        log.info("Executing post-process for PUT_AWAY task: {}", task.getCode());
        itemLocationCalculationProcessor.processTaskLocationStock(context, task, completedDetails);
        createLocationTransferVoucher(context, task, completedDetails);
    }

    private void createLocationTransferVoucher(RequestContext context, WmsTask task, List<WmsTaskLine> completedDetails) {
        if (org.springframework.util.CollectionUtils.isEmpty(completedDetails)) return;

        Instant now = Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String trnCode = "TRN-" + task.getCode();
        String trnType = ApplicationConstants.TransactionType.TRN.name();

        InvHeader header = InvHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(trnCode)
                .transaction(trnType)
                .transType(trnType)
                .documentDate(now)
                .transDate(now)
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                //.version(0L)
                .build();

        invHeaderRepo.save(header);

        Set<Long> itemIds = completedDetails.stream().map(WmsTaskLine::getItemId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Set<Long> locIds = completedDetails.stream().flatMap(d -> java.util.stream.Stream.of(d.getFromLocationId(), d.getToLocationId())).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Set<Long> lotIds = completedDetails.stream().map(WmsTaskLine::getLotId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());

        Map<Long, Item> itemMap = itemIds.isEmpty() ? Map.of() : itemRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), itemIds).stream().collect(java.util.stream.Collectors.toMap(Item::getId, f -> f, (a, b) -> a));
        Map<Long, WarehouseLocation> locMap = locIds.isEmpty() ? Map.of() : warehouseLocationRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), locIds).stream().collect(java.util.stream.Collectors.toMap(WarehouseLocation::getId, f -> f, (a, b) -> a));
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds).stream().collect(java.util.stream.Collectors.toMap(LotMaster::getId, f -> f, (a, b) -> a));

        List<InvTransaction> transactions = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (WmsTaskLine dtl : completedDetails) {
            if (dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;

            Item item = dtl.getItemId() != null ? itemMap.get(dtl.getItemId()) : null;
            WarehouseLocation srcLoc = dtl.getFromLocationId() != null ? locMap.get(dtl.getFromLocationId()) : null;
            WarehouseLocation tgtLoc = dtl.getToLocationId() != null ? locMap.get(dtl.getToLocationId()) : null;
            LotMaster lot = dtl.getLotId() != null ? lotMap.get(dtl.getLotId()) : null;

            Long itemId = item != null ? item.getId() : 0L;
            Long lotId = lot != null ? lot.getId() : null;
            Long siteId = dtl.getSiteId() != null ? dtl.getSiteId() : 0L;
            Long whId = dtl.getWarehouseId() != null ? dtl.getWarehouseId() : 0L;

            InvTransaction tx = InvTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .itemId(itemId)
                    .siteId(siteId)
                    .warehouseId(whId)
                    .locationId(srcLoc != null ? srcLoc.getId() : null)
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .lotId(lotId)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    //.version(0L)
                    .build();

            transactions.add(tx);

            LotTransaction srcLotTx = LotTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
                    .itemId(itemId)
                    .siteId(siteId)
                    .warehouseId(whId)
                    .locationId(srcLoc != null ? srcLoc.getId() : null)
                    .lotId(lotId)
                    .refType(ApplicationConstants.RefTypeLot.SOURCE.key())
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .action(ApplicationConstants.LotAction.TRANSFER.name())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    //.version(0L)
                    .build();

            LotTransaction tgtLotTx = LotTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
                    .itemId(itemId)
                    .siteId(siteId)
                    .warehouseId(whId)
                    .locationId(tgtLoc != null ? tgtLoc.getId() : null)
                    .lotId(lotId)
                    .refType(ApplicationConstants.RefTypeLot.TARGET.key())
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .action(ApplicationConstants.LotAction.TRANSFER.name())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    //.version(0L)
                    .build();

            lotTransactions.add(srcLotTx);
            lotTransactions.add(tgtLotTx);
        }

        if (!transactions.isEmpty()) {
            invTransactionRepo.saveAll(transactions);
            lotTransactionRepo.saveAll(lotTransactions);
        }

        InvHeaderDTO headerDTO = invHeaderService.getById(context, header.getId());
        invHeaderService.processSyncForPos(context, headerDTO, ApplicationConstants.STATUS_NEW);
    }
}
