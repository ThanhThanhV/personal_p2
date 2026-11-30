package com.xdp.inv.handler.sync.gr;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.response.StockLimitResult.Limit;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;
import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.GrPoExpirySnapshotService;
import com.xdp.inv.service.LotAssignmentPolicyService;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.StockLimitService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * Nhận phiếu nhập từ PO và nguồn bán hàng qua luồng sync Inventory hiện hữu.
 *
 * <p>GR-PO tự động xác minh snapshot HSD nguồn bằng Item/history của kho rồi chạy
 * tính nhập. Kho tạo lô thủ công riêng từng dòng tại bước prepare của GRCalculationHandler.
 * GR-PO thủ công nhận nháp, cho thiếu ngày/catalog để người dùng kho bổ sung;
 * lưu lại hoặc gửi duyệt tại kho vẫn phải thỏa validation đầy đủ.</p>
 *
 * <p>Giữ nguồn GR-PO để chống nhận lặp: retry trả lifecycle phiếu đã có,
 * không ghi đè nháp đã sửa hoặc cộng tồn lần hai. Khóa nguồn/Item thuộc transaction sync.</p>
 */
@Slf4j
@Component
public class GrSyncHandler extends BaseSyncHandler {

    protected LotAssignmentPolicyService lotPolicy() {
        return StaticContextAccessor.getBean(LotAssignmentPolicyService.class);
    }

    protected GrPoExpirySnapshotService sourceExpiry() {
        return StaticContextAccessor.getBean(GrPoExpirySnapshotService.class);
    }

    protected void lockExpiryItems(RequestContext context, Set<Long> ids) {
        // Giữ khóa Item đến cuối transaction để các dòng không trộn phiên bản cấu hình.
        StaticContextAccessor.getBean(RedisLockService.class)
                .acquireItemLocksUntilTransactionCompletion(ids.stream()
                        .map(id -> RedisLockService.LockKeyBuilder
                                .itemId(context.getCompanyId(), id))
                        .sorted().toList());
    }

    private final GrPoRefService grPoRefService;

    public GrSyncHandler(GrPoRefService grPoRefService) {
        this.grPoRefService = grPoRefService;
    }

    @Override
    public List<ApplicationConstants.TransactionType> getTypes() {
        // GR_PO: Lenh nhap hang ben PO
        // SR: Nhap hang ban tra lai ben SO - ODOO
        return List.of(TransactionType.GR_PO, TransactionType.SR);
    }

    @Override
    @Transactional
    public Map<String, Object> processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        Boolean syncAuto = headerDTO.getSyncAuto();
        String refHeaderCode = headerDTO.getCode();
        if (syncAuto == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_sync_auto);
        }
        if (jsonArray == null || jsonArray.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_transaction);
        }

        if (TransactionType.GR_PO.getValue().equals(headerDTO.getTransType())) {
            if (refHeaderCode == null || refHeaderCode.isBlank()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_blank_code);
            }
            // Kiem tra sau khoa de hai request cung nguon khong cung tao phieu.
            // Dat tai handler de runtime va migrate cung duoc bao ve.
            grPoRefService.lock(context);
            Optional<InvHeader> existing = invHeaderRepo.findByCompanyIdAndCode(
                    context.getCompanyId(), refHeaderCode);
            if (existing.isPresent()) {
                InvHeader receipt = existing.get();
                boolean sameSource = TransactionType.GR_PO.getValue().equals(receipt.getTransType())
                        && ApplicationConstants.Application.scm_po_service.getValue().equals(receipt.getApplication())
                        && refHeaderCode.equals(grPoRefService.sourceCode(receipt));
                if (!sameSource || Boolean.TRUE.equals(receipt.getCanceled()) || receipt.getStatus() == null
                        || !List.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING,
                                ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_APPROVED)
                        .contains(receipt.getStatus())) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.inv_header_validate_exists_code, refHeaderCode);
                }
                // Retry chi xac nhan phieu da nhan, khong ghi de nhap da sua hay nhap kho lan hai.
                // Tra lifecycle hien tai de callback khong bao da sync cho phieu chua duyet.
                headerDTO.setStatus(receipt.getStatus());
                return new HashMap<>(Map.of("status", "success"));
            }
        }

        // ══════════════════════════════════════════════════
        // [B3-GR] GrSyncHandler: NHẬP KHO từ PO
        // ══════════════════════════════════════════════════
        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        log.info("---> [B3-GR] GrSyncHandler.processSync() | START");
        log.info("---> [B3-GR] grCode={} transType={} syncAuto={} txCount={}",
                refHeaderCode, headerDTO.getTransType(), syncAuto, jsonArray.size());

        // [B3a] Tạo InvHeader mới (giữ nguyên code GR, gán id mới)
        // Nguồn GR dùng ngày chứng từ làm ngày giao dịch Kho; các bước sau chỉ kiểm tra transDate.
        if (headerDTO.getDocumentDate() != null) {
            headerDTO.setTransDate(headerDTO.getDocumentDate());
        }
        if (TransactionType.GR_PO.getValue().equals(headerDTO.getTransType())
                && headerDTO.getNullableTransDate() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_dates_invalid);
        }
        log.info("---> [B3-GR] [B3a] copyHeader() → tạo InvHeader (giữ code, gán Snowflake id)");

        if (ObjectUtils.isEmpty(headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GR.getValue());
        }
        copyHeader(context, headerDTO, true);
        if (TransactionType.GR_PO.getValue().equals(headerDTO.getTransType())) {
            // Scope nguon do backend gan, giu bat bien trong suot vong doi phieu.
            Map<String, Object> metadata = headerDTO.getData() == null
                    ? new HashMap<>() : new HashMap<>(headerDTO.getData());
            metadata.put(ApplicationConstants.GR_PO_SOURCE_CODE, refHeaderCode);
            metadata.put(ApplicationConstants.GR_PO_SYNC_AUTO, syncAuto);
            metadata.remove(ApplicationConstants.GR_PO_MANUAL);
            headerDTO.setData(metadata);
            headerDTO.setApplication(ApplicationConstants.Application.scm_po_service.getValue());
        }
        log.info("---> [B3-GR] [B3a] → id={} code={} status={} application={}",
                headerDTO.getId(), headerDTO.getCode(), headerDTO.getStatus(), headerDTO.getApplication());

        Set<Long> itemIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();
        boolean isGrPo = TransactionType.GR_PO.getValue().equals(headerDTO.getTransType());

        // [B3b] Copy từng GR transaction → InvTransaction (gán refId, refCode = GR line gốc)
        log.info("---> [B3-GR] [B3b] copyTransaction() → map GR lines → InvTransaction");
        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);
            validateAndNormalizeGrTransaction(data, transaction);
            copyTransaction(context, headerDTO, transaction, refHeaderCode, false);
            transaction.setHeaderCode(headerDTO.getCode());
            if (isGrPo) {
                // Trạng thái PO không phải trạng thái phiếu kho: auto duyệt = 1,
                // thủ công = nháp 5, cả đầu phiếu và dòng phải dùng cùng lifecycle.
                transaction.setStatus(headerDTO.getStatus());
            }
            invTransactionDTOs.add(transaction);
            itemIds.add(transaction.getItemId());
            log.debug("---> [B3-GR] [B3b] line: invTxId={} refId={} itemId={} qty={} unitCost={} warehouseId={}",
                    transaction.getId(), transaction.getRefId(), transaction.getItemId(),
                    transaction.getQuantity(), transaction.getUnitCost(), transaction.getWarehouseId());
        }

        // [B3c] Validate item/site/warehouse tồn tại và ACTIVE
        log.info("---> [B3-GR] [B3c] validateTransactionIds() → check {} transactions", invTransactionDTOs.size());
        lockExpiryItems(context, itemIds);
        Map<Long, ItemDTO> itemDTOByMap = validateTransactionIds(context, invTransactionDTOs, headerDTO.getCode());
        log.info("---> [B3-GR] [B3c] → validate OK | itemIds={}", itemIds);

        if (Objects.equals(ApplicationConstants.TransactionType.ODOO.getValue(), headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GR.getValue());
            headerDTO.setApplication(ApplicationConstants.Application.scm_so_service.getValue());
            if (ObjectUtils.isEmpty(headerDTO.getRelatedRef())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inv_header_validate_required_related_ref);
            }
        }

        // [B3d] Lấy ItemDTO + TransCoaDTO từ ERP master data
        log.info("---> [B3-GR] [B3d] → items: {}", itemDTOByMap.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue().getCode() + "/" + e.getValue().getUnit()).toList());

        log.info("---> [B3-GR] [B3d] getTransByCode() → transCode={}", headerDTO.getTransCode());
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());
        Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, "GrSyncHandler.processSync");
        log.info("---> [B3-GR] [B3d] → transCoa getGetAllAccount={}",
                transCoaDTO != null ? transCoaDTO.getGetAllAccount() : "null");

        // [B3e] Build InvAccounting cho từng dòng
        log.info("---> [B3-GR] [B3e] buildInvAccounting() → build bút toán kế toán");
        LotAssignmentPolicyService lotPolicy = lotPolicy();
        LotAssignmentPolicyService.ReceiptCatalogs catalogs = isGrPo
                ? LotAssignmentPolicyService.ReceiptCatalogs.empty()
                : lotPolicy.prepareDraftCatalogs(context, invTransactionDTOs, itemDTOByMap.values(), true);
        // GR-PO auto giữ snapshot nguồn đã xác minh theo Item/history, không áp lại cấu hình mới.
        Set<Long> frozenSourceLines = isGrPo && syncAuto && invTransactionDTOs.stream()
                .anyMatch(line -> line.getData() != null && line.getData().containsKey(ReceiptExpiryPolicy.KEY))
                ? sourceExpiry().verify(context, invTransactionDTOs, itemDTOByMap, headerDTO.getNullableTransDate())
                : Set.of();
        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());
            if (itemDTO == null || !Objects.equals(itemDTO.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            transaction.setItemCode(itemDTO.getCode());
            if (isGrPo) {
                // PO chỉ cung cấp ngày. Auto tạo catalog riêng từng dòng ở bước prepare GR;
                // thủ công giữ thiếu catalog để user kho chọn/tạo rồi lưu lại nháp.
                transaction.setUseManualLot(Boolean.TRUE.equals(itemDTO.getUseManualLot()));
                transaction.setSelectedLotCatalogId(null);
                transaction.setSelectedLotCatalogCode(null);
                transaction.setLotId(null);
                transaction.setLotCode(null);
            } else {
                BusinessException lotError = lotPolicy.applyImportDraftPolicy(itemDTO,
                        headerDTO.getNullableTransDate(), transaction, catalogs);
                if (lotError != null) {
                    throw lotError;
                }
            }
            if (!frozenSourceLines.contains(transaction.getId())) {
                ReceiptExpiryPolicy.capture(transaction, null, itemDTO, headerDTO.getNullableTransDate(),
                        isGrPo && !syncAuto);
            }
            if (!isGrPo) {
                catalogs.validateDates(transaction, headerDTO.getNullableTransDate());
            }
            ReceiptExpiryPolicy.validateDates(transaction, headerDTO.getNullableTransDate(), context.getRequestTime());
            if (syncAuto && !frozenSourceLines.contains(transaction.getId())) {
                ReceiptExpiryPolicy.freeze(transaction);
            }
            transaction.setShelfLife(itemDTO.getShelfLife());
            transaction.setPricingMethod(itemDTO.getPricingMethod());
            transaction.setStandardCost(itemDTO.getStandardCost());
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO,
                    invAccountingDTOs);
            invAccountingService.validateTransactionPostingAccounts(
                    context, transaction, postableAccountCodes, "GrSyncHandler.transaction");
        });
        log.info("---> [B3-GR] [B3e] → {} accounting entries built", invAccountingDTOs.size());

        headerDTO.setTransactions(invTransactionDTOs);
        if (isGrPo) {
            InvHeader receipt = MapperUtils.copy(headerDTO, new InvHeader());
            Map<Long, GrTransactionDTO> sources = grPoRefService.validate(context, receipt, invTransactionDTOs);
            grPoRefService.captureReceiptOrderQuantities(context, receipt, invTransactionDTOs, sources, itemDTOByMap);
        }
        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .postableAccountCodes(postableAccountCodes)
                .build();

        // [B3f] handleProcess: syncAuto=true → calculateSync (tính AVG + lưu)
        //                      syncAuto=false → saveBatchAll (chỉ lưu status=NEW)
        log.info("---> [B3-GR] [B3f] handleProcess() syncAuto={} → mode={}",
                syncAuto, Boolean.TRUE.equals(syncAuto) ? "AUTO (calculateSync)" : "MANUAL (saveBatchAll status=NEW)");
        StockLimitResult stockCheck = null;
        if (Boolean.TRUE.equals(syncAuto)) {
            stockCheck = StaticContextAccessor.getBean(StockLimitService.class).check(context, invTransactionDTOs, Limit.MAX);
            stockCheck.requireAllowed();
        }
        Map<String, Object> result = handleProcess(context, syncAuto, TransactionType.GR, request);
        log.info("---> [B3-GR] [B3f] → DONE status={}", result.get("status"));

        if ("error".equals(result.get("status"))) {
            log.error("---> [B3-GR] ERROR: {}", result);
            return result;
        }

        if (stockCheck != null && !stockCheck.getObservations().isEmpty()) {
            StaticContextAccessor.getBean(StockLimitService.class).record(context,
                    List.of(headerDTO.getId()), headerDTO.getCode(), StockLimitHistoryCustomRepo.SYNC, stockCheck);
        }

        // [B3g] Sync ERP GL
        List<CoElement> elements = new ArrayList<>();
        List<Long> invAccountIds = new ArrayList<>();
        if (!invAccountingDTOs.isEmpty()) {
            invAccountIds = invAccountingDTOs.stream().map(InvAccountingDTO::getId).toList();
        }
        elements = coElementService.getByInvAccountIds(context, invAccountIds);
        log.info("---> [B3-GR] [B3g] syncErpGL() → {} accounting | {} coElements", invAccountingDTOs.size(),
                elements.size());
        // Nháp GR-PO chưa ghi tồn nên chưa được gửi bút toán sang GL.
        if (!isGrPo || syncAuto) {
            syncErpGL(context, headerDTO, invAccountingDTOs, elements, postableAccountCodes);
        }

        log.info("---> [B3-GR] GrSyncHandler.processSync() | DONE | invCode={}", headerDTO.getCode());
        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        return result;
    }

    /**
     * Validate du lieu tien tu GR truoc khi copyTransaction tinh lai totalAmount.
     * Thu unitCost truoc; neu khong khop totalAmount thi thu finalUnitCost.
     */
    void validateAndNormalizeGrTransaction(JsonObject source, InvTransactionDTO transaction) {
        String rowReference = resolveRowReference(source, transaction);
        BigDecimal quantity = firstDecimal(source, "quantity", null);
        if (quantity == null) {
            quantity = transaction.getQuantity();
        }
        if (quantity == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity);
        }
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_quantity_not_positive,
                    rowReference);
        }

        BigDecimal unitCost = firstDecimal(source, "unitCost", "unit_cost");
        if (unitCost == null) {
            unitCost = transaction.getUnitCost();
        }
        BigDecimal finalUnitCost = firstDecimal(source, "finalUnitCost", "final_unit_cost");
        if (unitCost == null && finalUnitCost == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_blank_unit_cost);
        }

        BigDecimal sourceTotalAmount = firstDecimal(source, "totalAmount", "total_amount");
        if (sourceTotalAmount == null) {
            sourceTotalAmount = transaction.getTotalAmount();
        }
        if (sourceTotalAmount == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_total_amount);
        }

        BigDecimal effectiveUnitCost = unitCost;
        BigDecimal calculatedTotalAmount = unitCost != null ? unitCost.multiply(quantity) : null;
        if (calculatedTotalAmount == null || calculatedTotalAmount.compareTo(sourceTotalAmount) != 0) {
            BigDecimal finalCalculatedTotalAmount = finalUnitCost != null
                    ? finalUnitCost.multiply(quantity)
                    : null;
            if (finalCalculatedTotalAmount != null
                    && finalCalculatedTotalAmount.compareTo(sourceTotalAmount) == 0) {
                effectiveUnitCost = finalUnitCost;
                calculatedTotalAmount = finalCalculatedTotalAmount;
            }
        }

        if (calculatedTotalAmount == null || calculatedTotalAmount.compareTo(sourceTotalAmount) != 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_total_amount_mismatch,
                    rowReference, effectiveUnitCost, quantity, calculatedTotalAmount, sourceTotalAmount);
        }

        transaction.setQuantity(quantity);
        transaction.setUnitCost(effectiveUnitCost);
        transaction.setTotalAmount(sourceTotalAmount);
    }

    private BigDecimal firstDecimal(JsonObject source, String camelCaseKey, String snakeCaseKey) {
        Object value = source.getValue(camelCaseKey);
        if (value == null && snakeCaseKey != null) {
            value = source.getValue(snakeCaseKey);
        }
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException e) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_invalid_decimal,
                    camelCaseKey, value);
        }
    }

    private String resolveRowReference(JsonObject source, InvTransactionDTO transaction) {
        Object id = source.getValue("id");
        if (id == null) {
            id = transaction.getId();
        }
        Object itemCode = source.getValue("itemCode");
        if (itemCode == null) {
            itemCode = source.getValue("item_code");
        }
        return "id=" + id + ", item=" + itemCode;
    }

}
