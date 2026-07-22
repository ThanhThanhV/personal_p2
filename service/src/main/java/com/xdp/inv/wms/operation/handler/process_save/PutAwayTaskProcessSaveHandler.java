package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import com.xdp.inv.wms.operation.repository.WmsTaskDetailRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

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
    private WarehouseRepo warehouseRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

    @Autowired
    private InvHeaderService invHeaderService;

    @Autowired
    private WmsTaskDetailRepo taskDetailRepo;

    @Autowired
    private com.xdp.inv.wms.request.repository.WmsRequestLineRepo requestLineRepo;

    @Override
    public boolean supports(WmsTask task) {
        return task != null && ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType());
    }

    @Override
    protected void validateLineCustom(RequestContext context, WmsTask task, WmsTaskDetail detail,
                                      WmsTaskExecutionDTO execution, Map<String, WarehouseLocation> locMap) {
        log.info("Validating Put Away custom rules for task detail line: {}", detail.getId());

        // 1. Kiểm tra đơn lẻ: số lượng thực tế cất hàng không vượt quá số lượng giao của dòng tác vụ
        if (execution.getActualQuantity().compareTo(detail.getQuantity()) > 0) {
            throw new com.xdp.lib.exceptions.BusinessException(ApplicationConstants.ValidationCode.transaction_validate_check_value_gr_quantity_exceed);
        }

        // 2. Kiểm tra lũy kế N:N theo tham chiếu từng dòng chi tiết: tính tổng số lượng cất ở các tác vụ trạng thái 1 (Đã duyệt) & 2 (Chờ duyệt)
        String lineRefType = detail.getRefType() != null ? detail.getRefType() : task.getRefType();
        String lineRefHeaderCode = detail.getRefHeaderCode() != null ? detail.getRefHeaderCode() : (detail.getRefCode() != null ? detail.getRefCode() : task.getRefCode());
        Long lineRefLineId = detail.getRefLineId();

        if (lineRefType != null && lineRefHeaderCode != null && detail.getItemId() != null) {
            BigDecimal targetQty = null;

            if (lineRefLineId != null) {
                if (ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(lineRefType) ||
                    ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(lineRefType)) {
                    targetQty = requestLineRepo.findById(lineRefLineId)
                            .map(l -> l.getReqQuantity() != null ? l.getReqQuantity() : BigDecimal.ZERO)
                            .orElse(null);
                } else if (ApplicationConstants.WmsRefType.GR.getCode().equalsIgnoreCase(lineRefType)) {
                    targetQty = invTransactionRepo.findById(lineRefLineId)
                            .map(t -> t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO)
                            .orElse(null);
                }
            }

            if (targetQty == null) {
                if (ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(lineRefType) ||
                    ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(lineRefType)) {
                    List<com.xdp.inv.wms.request.model.WmsRequestLine> reqLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), lineRefHeaderCode);
                    if (!org.springframework.util.CollectionUtils.isEmpty(reqLines)) {
                        targetQty = reqLines.stream()
                                .filter(l -> Objects.equals(l.getItemId(), detail.getItemId()))
                                .map(l -> l.getReqQuantity() != null ? l.getReqQuantity() : BigDecimal.ZERO)
                                .reduce(BigDecimal.ZERO, BigDecimal::add);
                    }
                } else if (ApplicationConstants.WmsRefType.GR.getCode().equalsIgnoreCase(lineRefType)) {
                    InvHeader grHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), lineRefHeaderCode).orElse(null);
                    if (grHeader != null) {
                        try (java.util.stream.Stream<InvTransaction> grTxStream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), grHeader.getId())) {
                            targetQty = grTxStream
                                    .filter(t -> Objects.equals(t.getItemId(), detail.getItemId()))
                                    .map(t -> t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO)
                                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                        }
                    }
                }
            }

            if (targetQty != null && targetQty.compareTo(BigDecimal.ZERO) > 0) {
                List<WmsTaskDetail> activeTaskDetails = taskDetailRepo.findActiveTaskDetailsByRefLine(
                        context.getCompanyId(), lineRefLineId, lineRefHeaderCode, detail.getItemId(), task.getId()
                );

                BigDecimal existingQty = activeTaskDetails.stream()
                        .map(d -> d.getExecutedQuantity() != null && d.getExecutedQuantity().compareTo(BigDecimal.ZERO) > 0 ? d.getExecutedQuantity() : d.getQuantity())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                BigDecimal accumulatedQty = existingQty.add(execution.getActualQuantity());
                if (accumulatedQty.compareTo(targetQty) > 0) {
                    log.error("Accumulated put-away quantity {} exceeds target requested quantity {} for item {} on ref {} line {}", accumulatedQty, targetQty, detail.getItemId(), lineRefHeaderCode, lineRefLineId);
                    throw new com.xdp.lib.exceptions.BusinessException(ApplicationConstants.ValidationCode.transaction_validate_check_value_gr_quantity_exceed);
                }
            }
        }
    }

    @Autowired
    private com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor itemLocationCalculationProcessor;

    @Override
    public void postProcess(RequestContext context, WmsTask task, List<WmsTaskDetail> completedDetails) {
        log.info("Executing post-process for PUT_AWAY task: {}", task.getCode());
        itemLocationCalculationProcessor.processTaskLocationStock(context, task, completedDetails);
        createLocationTransferVoucher(context, task, completedDetails);
    }

    private void createLocationTransferVoucher(RequestContext context, WmsTask task, List<WmsTaskDetail> completedDetails) {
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
                .version(0L)
                .build();

        invHeaderRepo.save(header);

        Warehouse wh = task.getWarehouseId() != null ? warehouseRepo.findById(task.getWarehouseId()).orElse(null) : null;
        Long siteId = wh != null ? wh.getSiteId() : 0L;
        Long whId = wh != null ? wh.getId() : 0L;

        java.util.Set<Long> itemIds = completedDetails.stream().map(WmsTaskDetail::getItemId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        java.util.Set<Long> locIds = completedDetails.stream().flatMap(d -> java.util.stream.Stream.of(d.getFromLocationId(), d.getToLocationId())).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        java.util.Set<Long> lotIds = completedDetails.stream().map(WmsTaskDetail::getLotId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());

        Map<Long, Item> itemMap = itemIds.isEmpty() ? Map.of() : itemRepo.findAllById(itemIds).stream().collect(java.util.stream.Collectors.toMap(Item::getId, f -> f, (a, b) -> a));
        Map<Long, WarehouseLocation> locMap = locIds.isEmpty() ? Map.of() : warehouseLocationRepo.findAllById(locIds).stream().collect(java.util.stream.Collectors.toMap(WarehouseLocation::getId, f -> f, (a, b) -> a));
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllById(lotIds).stream().collect(java.util.stream.Collectors.toMap(LotMaster::getId, f -> f, (a, b) -> a));

        List<InvTransaction> transactions = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (WmsTaskDetail dtl : completedDetails) {
            if (dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;

            Item item = dtl.getItemId() != null ? itemMap.get(dtl.getItemId()) : null;
            WarehouseLocation srcLoc = dtl.getFromLocationId() != null ? locMap.get(dtl.getFromLocationId()) : null;
            WarehouseLocation tgtLoc = dtl.getToLocationId() != null ? locMap.get(dtl.getToLocationId()) : null;
            LotMaster lot = dtl.getLotId() != null ? lotMap.get(dtl.getLotId()) : null;

            Long itemId = item != null ? item.getId() : 0L;
            Long lotId = lot != null ? lot.getId() : null;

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
                    .version(0L)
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
                    .version(0L)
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
                    .version(0L)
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
