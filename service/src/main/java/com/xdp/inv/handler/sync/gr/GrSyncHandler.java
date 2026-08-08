package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.model.CoElement;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Slf4j
@Component
public class GrSyncHandler extends BaseSyncHandler {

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

        // ══════════════════════════════════════════════════
        // [B3-GR] GrSyncHandler: NHẬP KHO từ PO
        // ══════════════════════════════════════════════════
        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        log.info("---> [B3-GR] GrSyncHandler.processSync() | START");
        log.info("---> [B3-GR] grCode={} transType={} syncAuto={} txCount={}",
                refHeaderCode, headerDTO.getTransType(), syncAuto, jsonArray.size());

        // [B3a] Tạo InvHeader mới (giữ nguyên code GR, gán id mới)
        if (headerDTO.getDocumentDate() != null) {
            headerDTO.setTransDate(headerDTO.getDocumentDate());
        }
        log.info("---> [B3-GR] [B3a] copyHeader() → tạo InvHeader (giữ code, gán Snowflake id)");
        copyHeader(context, headerDTO, true);
        log.info("---> [B3-GR] [B3a] → id={} code={} status={} application={}",
                headerDTO.getId(), headerDTO.getCode(), headerDTO.getStatus(), headerDTO.getApplication());

        Set<Long> itemIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        // [B3b] Copy từng GR transaction → InvTransaction (gán refId, refCode = GR line gốc)
        log.info("---> [B3-GR] [B3b] copyTransaction() → map GR lines → InvTransaction");
        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);
            copyTransaction(context, headerDTO, transaction, refHeaderCode, false);
            invTransactionDTOs.add(transaction);
            log.debug("---> [B3-GR] [B3b] line: invTxId={} refId={} itemId={} qty={} unitCost={} warehouseId={}",
                    transaction.getId(), transaction.getRefId(), transaction.getItemId(),
                    transaction.getQuantity(), transaction.getUnitCost(), transaction.getWarehouseId());
        }

        // [B3c] Validate item/site/warehouse tồn tại và ACTIVE
        log.info("---> [B3-GR] [B3c] validateTransactionIds() → check {} transactions", invTransactionDTOs.size());
        validateTransactionIds(context, invTransactionDTOs);
        for (InvTransactionDTO transaction : invTransactionDTOs) {
            itemIds.add(transaction.getItemId());
        }
        log.info("---> [B3-GR] [B3c] → validate OK | itemIds={}", itemIds);

        if (Objects.equals(ApplicationConstants.TransactionType.ODOO.getValue(), headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GR.getValue());
            headerDTO.setApplication(ApplicationConstants.Application.scm_so_service.getValue());
            if (ObjectUtils.isEmpty(headerDTO.getRelatedRef())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_related_ref);
            }
        }

        // [B3d] Lấy ItemDTO + TransCoaDTO từ ERP master data
        log.info("---> [B3-GR] [B3d] itemClient.getMapByID() → {} items", itemIds.size());
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByID(context, itemIds);
        log.info("---> [B3-GR] [B3d] → items: {}", itemDTOByMap.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue().getCode() + "/" + e.getValue().getUnit()).toList());

        log.info("---> [B3-GR] [B3d] getTransByCode() → transCode={}", headerDTO.getTransCode());
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());
        log.info("---> [B3-GR] [B3d] → transCoa getGetAllAccount={}",
                transCoaDTO != null ? transCoaDTO.getGetAllAccount() : "null");

        // [B3e] Build InvAccounting cho từng dòng
        log.info("---> [B3-GR] [B3e] buildInvAccounting() → build bút toán kế toán");
        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());
            if (itemDTO == null || !Objects.equals(itemDTO.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            transaction.setItemCode(itemDTO.getCode());
            transaction.setShelfLife(itemDTO.getShelfLife());
            transaction.setUnitBase(itemDTO.getUnit());
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);
        });
        log.info("---> [B3-GR] [B3e] → {} accounting entries built", invAccountingDTOs.size());

        headerDTO.setTransactions(invTransactionDTOs);
        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .build();

        // [B3f] handleProcess: syncAuto=true → calculateSync (tính AVG + lưu)
        //                      syncAuto=false → saveBatchAll (chỉ lưu status=NEW)
        log.info("---> [B3-GR] [B3f] handleProcess() syncAuto={} → mode={}",
                syncAuto, Boolean.TRUE.equals(syncAuto) ? "AUTO (calculateSync)" : "MANUAL (saveBatchAll status=NEW)");
        Map<String, Object> result = handleProcess(context, syncAuto, TransactionType.GR, request);
        log.info("---> [B3-GR] [B3f] → DONE status={}", result.get("status"));

        if ("error".equals(result.get("status"))) {
            log.error("---> [B3-GR] ERROR: {}", result);
            return result;
        }

        // [B3g] Sync ERP GL
        List<CoElement> elements = new ArrayList<>();
        List<Long> invAccountIds = new ArrayList<>();
        if (!invAccountingDTOs.isEmpty()) {
            invAccountIds = invAccountingDTOs.stream().map(InvAccountingDTO::getId).toList();
        }
        elements = coElementService.getByInvAccountIds(context, invAccountIds);
        log.info("---> [B3-GR] [B3g] syncErpGL() → {} accounting | {} coElements", invAccountingDTOs.size(), elements.size());
        syncErpGL(context, headerDTO, invAccountingDTOs, elements);

        log.info("---> [B3-GR] GrSyncHandler.processSync() | DONE | invCode={}", headerDTO.getCode());
        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        return result;
    }

}
