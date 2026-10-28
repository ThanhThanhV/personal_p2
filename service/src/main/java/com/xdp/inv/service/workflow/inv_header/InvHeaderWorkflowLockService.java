package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isProductionLinked;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isTransfer;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestGI;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestGR;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestTransfer;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.rejectLegacyTransfer;

/**
 * Sở hữu cách lập, thực thi và kiểm tra tập khóa nghiệp vụ dùng cho start/cancel/finish Header.
 * <p><b>Lập kế hoạch:</b> đọc snapshot và dòng theo phiếu, gom khóa nguồn WMS/LSX, lô, tồn nhà máy,
 * kho/vị trí và task theo từng command. LockPlan giữ danh sách khóa bất biến; tập khóa loại trùng
 * trước khi Redis thực thi theo thứ tự khóa thống nhất.</p>
 * <p><b>Thực thi:</b> start/cancel/finish và posting sau WMS dùng cùng bộ dựng khóa, kể cả Core.
 * Khóa header tuần tự hóa các lệnh trên cùng phiếu; khóa site/kho/lô bảo vệ các phiếu khác nhau
 * cùng sửa một số dư. Giữ khóa đến commit/rollback, chỉ retry bước lấy khóa.</p>
 * <p><b>Sau khóa:</b> đọc lại tập khóa cho mọi nhánh. Nếu nguồn, bucket hay task đã đổi trong lúc
 * chờ thì dừng trước nghiệp vụ; không ghi dưới tập khóa cũ và không tự chạy lại calculation.</p>
 * <p>Class không tính tồn hay ghi header. Đọc theo toàn bộ phiếu, không query theo từng dòng;
 * snapshot đọc trước khóa không được thay cho lần kiểm tra trong transaction.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvHeaderWorkflowLockService {

    private final InvHeaderDocumentReader documents;
    private final RedisLockService redisLockService;
    private final AdjustAuditTransactionBusiness adjustAuditTransactionBusiness;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;

    private final ObjectProvider<WmsTaskService> wmsTaskService;
    private final ConfigService configService;
    private final PickingLocationMovementService pickingLocations;

    public record LockPlan(Long headerId, List<String> keys, boolean transfer, boolean auditAdjustment) {
        public LockPlan {
            keys = List.copyOf(keys);
        }
    }

    /**
     * Gom khóa phục vụ gửi duyệt; cùng tập dòng được dùng lại cho khóa LSX và REQ-GI, không query theo từng dòng.
     */
    public LockPlan planStart(RequestContext context, Long id) {
        InvHeader snapshot = documents.findById(context, id);
        rejectLegacyTransfer(snapshot.getTransaction());
        log.info("---> InvHeaderService.startRequest() ---> Start | companyId={} headerId={} headerCode={} " +
                        "transaction={} refType={} status={}",
                context.getCompanyId(), snapshot.getId(), snapshot.getCode(), snapshot.getTransaction(),
                snapshot.getRefType(), snapshot.getStatus());
        return buildPlan(context, snapshot);
    }

    /**
     * Hủy dùng cùng khóa với gửi duyệt/phê duyệt; không tự thay đổi điều kiện nghiệp vụ cho phép hủy.
     */
    public LockPlan planCancel(RequestContext context, Long rootId) {
        return buildPlan(context, documents.findById(context, rootId));
    }

    /**
     * Gom khóa cho callback finish, gồm khóa tồn/source/task và cờ tái kiểm snapshot cần thiết trong transaction.
     */
    public LockPlan plan(RequestContext context, Integer status, Long id) {
        InvHeader snapshot = documents.findById(context, id);
        rejectLegacyTransfer(snapshot.getTransaction());
        if (AdjustAuditTransactionBusiness.isAudit(snapshot.getType(), snapshot.getTransaction())) {
            AdjustAuditTransactionBusiness.validateCompletionStatus(status);
        }
        return buildPlan(context, snapshot);
    }

    /**
     * Một lần đọc dòng hàng và dòng lô cho mỗi snapshot; mọi command cùng bảo vệ đủ nguồn và số dư.
     */
    private LockPlan buildPlan(RequestContext context, InvHeader snapshot) {
        Long id = snapshot.getId();
        List<InvTransaction> transactions = documents.findInvTransactions(context, id);
        List<LotTransaction> lots = documents.findLotTransactions(context, id);
        Set<String> lockKeySet = new LinkedHashSet<>();
        // Luôn có khóa phiếu, kể cả chưa có chi tiết; giữ key WMS cũ để đồng bộ với các writer WMS.
        lockKeySet.add(RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), id));
        lockKeySet.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));
        if (isProductionLinked(snapshot)) {
            addProductionOrderLocks(context, transactions, lockKeySet);
        }
        if (isWmsRequestGR(snapshot)) {
            addInboundRequestLocks(context, transactions, lockKeySet);
        }

        // Khóa các nguồn WMS và các khóa tồn bị tác động trước khi duyệt GR/GI.
        if (isWmsRequestGI(snapshot)) {
            addGoodsIssueRequestLocks(context, transactions, lockKeySet);
        }

        addOfficialStockLocks(context, transactions, lockKeySet);
        if (TransactionType.GI_SO.getValue().equals(snapshot.getTransType())) {
            // Hai GI ở các bucket khác nhau vẫn phải tuần tự hóa cùng một DO nguồn.
            transactions.stream().map(InvTransaction::getRefHeaderCode).filter(Objects::nonNull).distinct()
                    .map(code -> RedisLockService.LockKeyBuilder.wmsSourceHeader(
                            context.getCompanyId(), ApplicationConstants.AllocationType.DO.getValue(), code))
                    .forEach(lockKeySet::add);
        }
        // Dòng lô có thể giữ kho/vị trí khác dòng hàng; GI/ADJ/GR phải khóa đủ như Transfer.
        addLotStockLockKeys(context, lots, lockKeySet);
        // Giá/tồn ItemSite cấp công ty dùng siteId=0, phải khóa chung cả khi phiếu nằm ở hai nhà máy khác nhau.
        if ((!transactions.isEmpty() || !lots.isEmpty()) && configService.isCompany(context)) {
            Stream.concat(transactions.stream().map(InvTransaction::getItemId),
                            lots.stream().map(LotTransaction::getItemId))
                    .filter(Objects::nonNull).distinct()
                    .map(itemId -> RedisLockService.LockKeyBuilder.itemSite(context.getCompanyId(), itemId, 0L))
                    .forEach(lockKeySet::add);
        }

        boolean goodsReceipt = TransactionType.GR.getValue().equals(snapshot.getTransaction());
        if (goodsReceipt) {
            addGoodsReceiptLocks(context, transactions, lockKeySet);
        }

        if (TransactionType.GI.getValue().equals(snapshot.getTransaction())
                && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, snapshot)) {
            addPickingLocks(context, snapshot, lockKeySet);
            lockKeySet.addAll(pickingLocations.buildGoodsIssueExecutionLockKeys(context, id));
        }

        if (goodsReceipt
                && ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(snapshot.getRefType())
                && !StringUtils.isBlank(snapshot.getRefCode())) {
            addReceiptCancellationLocks(context, snapshot, lockKeySet);
        }

        boolean transfer = isTransfer(snapshot);
        if (transfer) {
            addTransferLocks(context, snapshot, lots, lockKeySet);
            if (snapshot.isReleasedTransfer()) {
                lockKeySet.addAll(wmsTaskService.getObject()
                        .buildTransferCancellationLockKeys(context, snapshot.getCode()));
            }
        }

        return new LockPlan(id, List.copyOf(lockKeySet), transfer,
                AdjustAuditTransactionBusiness.isAudit(snapshot.getType(), snapshot.getTransaction()));
    }

    private void addProductionOrderLocks(RequestContext context, List<InvTransaction> transactions,
                                         Set<String> lockKeySet) {
        transactions.stream()
                .map(InvTransaction::getPrdOrdId)
                .filter(Objects::nonNull)
                .map(orderId -> RedisLockService.LockKeyBuilder.productionOrder(
                        context.getCompanyId(), orderId))
                .forEach(lockKeySet::add);
    }

    private void addInboundRequestLocks(RequestContext context, List<InvTransaction> transactions,
                                        Set<String> lockKeySet) {
        transactions.stream()
                .map(InvTransaction::getRefHeaderCode)
                .filter(refCode -> !StringUtils.isBlank(refCode))
                .map(requestCode -> RedisLockService.LockKeyBuilder.wmsSourceHeader(
                        context.getCompanyId(),
                        ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                        requestCode
                ))
                .forEach(lockKeySet::add);

        transactions.stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                        context.getCompanyId(),
                        ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                        requestLineId
                ))
                .forEach(lockKeySet::add);
    }

    private void addGoodsIssueRequestLocks(RequestContext context, List<InvTransaction> transactions,
                                           Set<String> lockKeySet) {
        transactions.stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                        context.getCompanyId(),
                        ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                        requestLineId
                ))
                .forEach(lockKeySet::add);
    }

    private void addOfficialStockLocks(RequestContext context, List<InvTransaction> transactions,
                                       Set<String> lockKeySet) {
        transactions.stream().map(InvTransaction::getLotId).filter(Objects::nonNull).filter(lotId -> lotId > 0)
                .map(lotId -> RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), lotId))
                .forEach(lockKeySet::add);
        // ItemSite là tồn/giá theo nhà máy nên các kho khác nhau vẫn phải dùng
        // chung khóa này khi cùng cập nhật một hàng hóa trong cùng nhà máy.
        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemSite(
                        context.getCompanyId(),
                        transaction.getItemId(),
                        transaction.getSiteId()
                ))
                .forEach(lockKeySet::add);

        // Khóa tồn chính thức của GR/GI để tránh lost-update trên cùng một khóa tồn.
        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null
                        && transaction.getWarehouseId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        transaction.getItemId(),
                        transaction.getSiteId(),
                        transaction.getWarehouseId(),
                        transaction.getLocationId()
                ))
                .forEach(lockKeySet::add);
    }

    private void addGoodsReceiptLocks(RequestContext context, List<InvTransaction> transactions,
                                      Set<String> lockKeySet) {
        // Hai GR MANUAL cùng catalog/dimension phải tuần tự hóa cả bước tạo binding
        // và cộng dồn vào LotMaster dùng chung.
        transactions.stream()
                .filter(transaction -> Boolean.TRUE.equals(transaction.getUseManualLot()))
                .filter(transaction -> transaction.getSelectedLotCatalogId() != null)
                .forEach(transaction -> {
                    lockKeySet.add(RedisLockService.LockKeyBuilder.lotCatalog(
                            context.getCompanyId(), transaction.getSelectedLotCatalogId()));
                    if (transaction.getItemId() != null && transaction.getSiteId() != null
                            && transaction.getWarehouseId() != null) {
                        lockKeySet.add(RedisLockService.LockKeyBuilder.lotBinding(
                                context.getCompanyId(), transaction.getSelectedLotCatalogId(),
                                transaction.getItemId(), transaction.getSiteId(), transaction.getWarehouseId(),
                                transaction.getLocationId()));
                    }
                });

        // GR có vị trí còn cập nhật tồn vật lý item_location.
        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getWarehouseId() != null
                        && transaction.getLocationId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemLocation(
                        context.getCompanyId(),
                        transaction.getSiteId() != null ? transaction.getSiteId() : 0L,
                        transaction.getWarehouseId(),
                        transaction.getLocationId(),
                        transaction.getItemId(),
                        transaction.getLotId()
                ))
                .forEach(lockKeySet::add);
    }

    private void addPickingLocks(RequestContext context, InvHeader snapshot, Set<String> lockKeySet) {
        List<WmsTaskLine> pickingLines = documents.findWmsTaskLinesByRefHeaderCode(
                context,
                snapshot.getCode()
        );

        pickingLines.stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                        context.getCompanyId(),
                        taskId
                ))
                .forEach(lockKeySet::add);

        pickingLines.stream()
                .filter(line -> line.getSiteId() != null
                        && line.getWarehouseId() != null
                        && line.getItemId() != null)
                .flatMap(line -> Stream.of(
                                line.getFromLocationId(),
                                line.getToLocationId()
                        ).filter(Objects::nonNull)
                        .map(locationId -> RedisLockService.LockKeyBuilder.itemLocation(
                                context.getCompanyId(),
                                line.getSiteId(),
                                line.getWarehouseId(),
                                locationId,
                                line.getItemId(),
                                line.getLotId()
                        )))
                .forEach(lockKeySet::add);
    }

    private void addReceiptCancellationLocks(RequestContext context, InvHeader snapshot, Set<String> lockKeySet) {
        documents.findWmsTaskLinesByRefHeaderCode(context, snapshot.getRefCode())
                .stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                        context.getCompanyId(), taskId))
                .forEach(lockKeySet::add);
    }

    private void addTransferLocks(RequestContext context, InvHeader snapshot,
                                  List<LotTransaction> transferTransactions, Set<String> lockKeySet) {
        if (isWmsRequestTransfer(snapshot)) {
            transferTransactions.stream()
                    .filter(transaction -> Objects.equals(
                            transaction.getRefType(),
                            ApplicationConstants.TransferType.SOURCE.getValue()
                    ))
                    .map(LotTransaction::getRefId)
                    .filter(Objects::nonNull)
                    .map(requestLineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                            context.getCompanyId(),
                            ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                            requestLineId
                    ))
                    .forEach(lockKeySet::add);
        }
    }

    /**
     * Chạy action dưới multi-lock; chỉ retry lấy khóa, không chạy lại action đã bắt đầu.
     */
    public <T> T execute(LockPlan plan, Supplier<T> action) {
        return redisLockService.executeMultiLock(plan.keys(), action, 2, 100);
    }

    /**
     * Đọc lại sau khóa cho mọi command; dữ liệu đổi sang bucket/task chưa khóa phải dừng trước khi ghi.
     */
    public void validateLockedSnapshot(RequestContext context, LockPlan plan) {
        if (plan.auditAdjustment()) {
            adjustAuditTransactionBusiness.lockDocument(context, plan.headerId());
        }
        LockPlan current = buildPlan(context, documents.findById(context, plan.headerId()));
        if (plan.auditAdjustment() != current.auditAdjustment()
                || !new HashSet<>(plan.keys()).containsAll(current.keys())) {
            throw new BusinessException(ValidationCode.wms_lock_validate_invalid_key, plan.headerId());
        }
    }

    /**
     * Gom cả lot/site/kho hai phía; Redis sắp khóa theo cùng thứ tự trước khi thực thi.
     */
    private static void addLotStockLockKeys(
            RequestContext context,
            List<LotTransaction> transactions,
            Collection<String> lockKeys
    ) {
        Long companyId = context.getCompanyId();

        transactions.stream()
                .map(LotTransaction::getLotId)
                .filter(Objects::nonNull)
                .filter(lotId -> lotId > 0)
                .map(lotId -> RedisLockService.LockKeyBuilder.lot(companyId, lotId))
                .forEach(lockKeys::add);

        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemSite(
                        companyId,
                        transaction.getItemId(),
                        transaction.getSiteId()
                ))
                .forEach(lockKeys::add);

        transactions.stream()
                .filter(transaction -> transaction.getItemId() != null
                        && transaction.getSiteId() != null
                        && transaction.getWarehouseId() != null)
                .map(transaction -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        companyId,
                        transaction.getItemId(),
                        transaction.getSiteId(),
                        transaction.getWarehouseId(),
                        transaction.getLocationId()
                ))
                .forEach(lockKeys::add);
    }

}
