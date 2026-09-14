package com.xdp.inv.handler.sync.gi;

import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class GiSyncHandler extends BaseSyncHandler {

    private final ItemSiteService itemSiteService;
    private final ItemExchangeService itemExchangeService;
    private final LotService lotService;
    private final CoElementService coElementService;
    private final SerialFacade serialFacade;

    @Override
    public List<ApplicationConstants.TransactionType> getTypes() {
        // GI_RET: Lenh xuat tra hang ben PO
        // SI: Xuat kho ban hang ben SO - ODOO
        // GI_SO: Xuat kho ban hang
        // GI_POS: Xuat kho ban hang POS
        return List.of(TransactionType.GI_RET, TransactionType.GI_SO, TransactionType.GI_POS, TransactionType.SI);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        boolean syncAuto = headerDTO.getSyncAuto();
        String refHeaderCode = headerDTO.getCode();

        // ══════════════════════════════════════════════════
        // [B3-GI] GiSyncHandler: XUẤT KHO / XUẤT TRẢ NHÀ CUNG CẤP
        // ══════════════════════════════════════════════════
        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        log.info("---> [B3-GI] GiSyncHandler.processSync() | START");
        log.info("---> [B3-GI] refCode={} transType={} syncAuto={} txCount={}",
                refHeaderCode, headerDTO.getTransType(), syncAuto, jsonArray.size());

        // [B3a] Tạo InvHeader
        log.info("---> [B3-GI] [B3a] copyHeader() → tạo InvHeader (giữ code, gán Snowflake id)");

        if (ObjectUtils.isEmpty(headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GI.getValue());
        }
        copyHeader(context, headerDTO, true);
        log.info("---> [B3-GI] [B3a] → id={} code={} status={} application={}",
                headerDTO.getId(), headerDTO.getCode(), headerDTO.getStatus(), headerDTO.getApplication());

        Set<Long> siteIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> refIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);
        log.info("---> [B3-GI] isCompany={}", isCompany);

        // [B3b] Copy từng transaction → InvTransaction
        log.info("---> [B3-GI] [B3b] copyTransaction() → map lines → InvTransaction");
        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);

            if (ObjectUtils.isNotEmpty(transaction.getRefId())) {
                refIds.add(transaction.getRefId());
            }

            copyTransaction(context, headerDTO, transaction, refHeaderCode, false);
            invTransactionDTOs.add(transaction);

            log.debug("---> [B3-GI] [B3b] line: invTxId={} refId={} itemId={} lotId={} qty={} unitCost={} warehouseId={}",
                    transaction.getId(), transaction.getRefId(), transaction.getItemId(),
                    transaction.getLotId(), transaction.getQuantity(), transaction.getUnitCost(), transaction.getWarehouseId());
        }
        log.info("---> [B3-GI] [B3b] → {} transactions mapped | refIds={}", invTransactionDTOs.size(), refIds);

        // [B3c] Validate item/site/warehouse tồn tại và ACTIVE
        log.info("---> [B3-GI] [B3c] validateTransactionIds() → check {} transactions", invTransactionDTOs.size());
        validateTransactionIds(context, invTransactionDTOs);
        for (InvTransactionDTO transaction : invTransactionDTOs) {
            siteIds.add(transaction.getSiteId());
            itemIds.add(transaction.getItemId());
            warehouseIds.add(transaction.getWarehouseId());
            Optional.ofNullable(transaction.getLotId()).ifPresent(lotIds::add);
        }
        log.info("---> [B3-GI] [B3c] → validate OK | siteIds={} itemIds={} warehouseIds={} lotIds={}",
                siteIds, itemIds, warehouseIds, lotIds);

        if (Objects.equals(ApplicationConstants.TransactionType.ODOO.getValue(), headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GI.getValue());
            headerDTO.setApplication(ApplicationConstants.Application.scm_so_service.getValue());
            log.info("---> [B3-GI] ODOO transaction detected → override transaction=GI application=scm_so_service");
        }

        // [B3d] Lấy Item + ItemSite + ItemWarehouse + Lots
        log.info("---> [B3-GI] [B3d] itemService.getMapByIds() → {} items", itemIds.size());
        Map<Long, ItemDTO> itemDTOByMap = itemService.getMapByIds(context, itemIds);
        log.info("---> [B3-GI] [B3d] → items: {}", itemDTOByMap.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue().getCode() + "/" + e.getValue().getUnit()).toList());

        log.info("---> [B3-GI] [B3d] itemSiteService.getItemSiteDTOByIdsMap() → siteIds={} itemIds={}", siteIds, itemIds);
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds);
        log.info("---> [B3-GI] [B3d] → {} itemSite entries loaded", itemSiteDTOByMap.size());

        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap = !syncAuto
                ? itemWarehouseService.getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, itemIds)
                : new HashMap<>();
        log.info("---> [B3-GI] [B3d] itemWarehouse loaded={} (skipped if syncAuto)", itemWarehouseDTOByMap.size());

        ApplicationConstants.TransactionType transactionType = ApplicationConstants.TransactionType.fromValue(headerDTO.getTransType());
        log.info("---> [B3-GI] [B3d] loadLots: transType={} lotIds={} refIds={}", transactionType, lotIds, refIds);
        List<LotMasterDTO> lotMasterDTOs = switch (transactionType) {
            case GI_RET -> ObjectUtils.isNotEmpty(lotIds)
                    ? new ArrayList<>(lotService.getLotMasterDTOByIds(context, lotIds).values())
                    : lotService.getLotMasterListByRefIds(context, refIds);
            case SI, GI_SO, GI_POS -> lotService.getLotMasterDTOGroupByIds(context, itemIds, siteIds, warehouseIds)
                    .values().stream().flatMap(Collection::stream).toList();
            default -> Collections.emptyList();
        };
        log.info("---> [B3-GI] [B3d] → {} lotMasters loaded | ids={}",
                lotMasterDTOs.size(),
                lotMasterDTOs.stream().map(LotMasterDTO::getId).toList());

        Map<Long, LotTransactionDTO> lotTransactionDTOByMap = new HashMap<>();

        log.info("---> [B3-GI] [B3d] getTransByCode() → transCode={}", headerDTO.getTransCode());
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());
        Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, "GiSyncHandler.processSync");
        log.info("---> [B3-GI] [B3d] → transCoa getGetAllAccount={}",
                transCoaDTO != null ? transCoaDTO.getGetAllAccount() : "null");

        // [B3e] Build LotTransaction + InvAccounting + ItemWarehouse cho từng dòng
        log.info("---> [B3-GI] [B3e] forEach transactions → processUpdateLot + buildInvAccounting");
        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());
            if (itemDTO == null || !Objects.equals(itemDTO.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            transaction.setItemCode(itemDTO.getCode());
            String pricingMethod = itemDTO.getPricingMethod();
            transaction.setPricingMethod(pricingMethod);
            transaction.setStandardCost(itemDTO.getStandardCost());

            BigDecimal baseQuantity = Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO);
            String baseUnit = transaction.getUnit();
            if (!Objects.equals(transaction.getUnit(), itemDTO.getUnit())
                    && baseQuantity.compareTo(BigDecimal.ZERO) > 0) {
                baseQuantity = itemExchangeService.convertQuantity(
                        context,
                        transaction.getItemId(),
                        transaction.getUnit(),
                        itemDTO.getUnit(),
                        transaction.getQuantity()
                );
                baseUnit = itemDTO.getUnit();
                log.debug("---> [B3-GI] [B3e] unit convert: itemId={} from={} to={} qty={} → baseQty={}",
                        transaction.getItemId(), transaction.getUnit(), baseUnit, transaction.getQuantity(), baseQuantity);
            }

            log.debug("---> [B3-GI] [B3e] processUpdateLot: itemId={} lotId={} pricingMethod={} baseUnit={} baseQty={}",
                    transaction.getItemId(), transaction.getLotId(), pricingMethod, baseUnit, baseQuantity);
            // Build du lieu Lot Transaction
            lotService.processUpdateLot(
                    context, isCompany, transaction, pricingMethod, baseUnit, baseQuantity, headerDTO,
                    lotMasterDTOs, itemSiteDTOByMap, lotTransactionDTOByMap
            );

            // Build du lieu tai khoan
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);
            invAccountingService.validateTransactionPostingAccounts(
                    context, transaction, postableAccountCodes, "GiSyncHandler.transaction");

            // Build du lieu Ton kho
            if (!syncAuto) {
                itemWarehouseService.updateWarehouseQuantity(context, itemWarehouseDTOByMap, transaction, baseQuantity);
            }
        });
        log.info("---> [B3-GI] [B3e] → {} lotTransactions built | {} accounting entries built | {} itemWarehouses updated",
                lotTransactionDTOByMap.size(), invAccountingDTOs.size(), itemWarehouseDTOByMap.size());

        headerDTO.setTransactions(invTransactionDTOs);
        headerDTO.setLotTransactions(lotTransactionDTOByMap.values().stream().toList());
        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .postableAccountCodes(postableAccountCodes)
                .lotTransactions(lotTransactionDTOByMap.values().stream().toList())
                .itemWarehouses(itemWarehouseDTOByMap.values().stream().toList())
                .build();

        // [B3f] handleProcess: syncAuto=true → calculateSync; false → saveBatchAll (status=NEW)
        log.info("---> [B3-GI] [B3f] handleProcess() syncAuto={} → mode={}",
                syncAuto, syncAuto ? "AUTO (calculateSync)" : "MANUAL (saveBatchAll status=NEW)");
        Map<String, Object> result = handleProcess(context, syncAuto, TransactionType.GI, request);
        log.info("---> [B3-GI] [B3f] → DONE status={}", result.get("status"));

        if ("error".equals(result.get("status"))) {
            log.error("---> [B3-GI] ERROR: {}", result);
            return result;
        }

        processSerialAfterSync(context, headerDTO, transactionType, syncAuto);

        // [B3g] Sync ERP GL
        List<CoElement> elements;
        List<Long> invAccountIds = new ArrayList<>();
        if (!invAccountingDTOs.isEmpty()) {
            invAccountIds = invAccountingDTOs.stream().map(InvAccountingDTO::getId).toList();
        }
        elements = coElementService.getByInvAccountIds(context, invAccountIds);
        log.info("---> [B3-GI] [B3g] syncErpGL() → {} accounting | {} coElements", invAccountingDTOs.size(), elements.size());
        syncErpGL(context, headerDTO, invAccountingDTOs, elements, postableAccountCodes);

        log.info("---> [B3-GI] GiSyncHandler.processSync() | DONE | invCode={}", headerDTO.getCode());
        log.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
        return result;
    }

    /**
     * Hoan tat serial GI_RET sau khi du lieu kho da duoc luu.
     * Che do thu cong chi giu DRAFT; che do tu dong tao va duyet trong cung transaction.
     */
    void processSerialAfterSync(
            RequestContext context,
            InvHeaderDTO header,
            TransactionType transactionType,
            boolean syncAuto
    ) {
        if (TransactionType.GI_RET != transactionType) {
            return;
        }
        serialFacade.create(context, header);
        if (syncAuto) {
            // Sync tu dong khong qua start-request, vi vay phai dong bang snapshot
            // Item truoc approve de GI-RET co cung bat bien voi luong thu cong.
            serialFacade.prepareForSubmission(context, header);
            serialFacade.approve(context, header);
        }
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, HeaderRequest request) {
        // Luu du lieu ItemWarehouse
        log.info("---> [B3-GI] saveBatchOtherAll() → save {} itemWarehouses", request.getItemWarehouses().size());
        itemWarehouseCustomRepo.processSaveAll(connection, context, request.getItemWarehouses());
    }

}
