package com.xdp.inv.handler.sync.gi;

import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.LotService;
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
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;

@Component
@RequiredArgsConstructor
public class GiSyncHandler extends BaseSyncHandler {

    private final ItemSiteService itemSiteService;
    private final ItemExchangeService itemExchangeService;
    private final LotService lotService;
    private final CoElementService coElementService;

    @Override
    public List<ApplicationConstants.TransactionType> getTypes() {
        // GI_RET: Lenh xuat tra hang ben PO
        // SI: Xuat kho ban hang ben SO - ODOO
        // GI_SO: Xuat kho ban hang
        return List.of(TransactionType.GI_RET, TransactionType.GI_SO, TransactionType.SI);
    }

    @Override
    public Map<String, Object> processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        boolean syncAuto = headerDTO.getSyncAuto();
        String refHeaderCode = headerDTO.getCode();
        copyHeader(context, headerDTO, true);

        Set<Long> siteIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> refIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);

            if (ObjectUtils.isNotEmpty(transaction.getRefId())) {
                refIds.add(transaction.getRefId());
            }

            copyTransaction(context, headerDTO, transaction, refHeaderCode, false);
            invTransactionDTOs.add(transaction);

        }

        validateTransactionIds(context, invTransactionDTOs);
        for (InvTransactionDTO transaction : invTransactionDTOs) {
            siteIds.add(transaction.getSiteId());
            itemIds.add(transaction.getItemId());
            warehouseIds.add(transaction.getWarehouseId());
            Optional.ofNullable(transaction.getLotId()).ifPresent(lotIds::add);
        }

        if (Objects.equals(ApplicationConstants.TransactionType.ODOO.getValue(), headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GI.getValue());
            headerDTO.setApplication(ApplicationConstants.Application.scm_so_service.getValue());
        }

        /*if (Objects.equals(ApplicationConstants.TransactionType.GI_SO.getValue(), headerDTO.getTransType())) {
        }*/

        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByID(context, itemIds);

        // Lay du lieu ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds);

        // Lay du lieu ItemWarehouse (Chi lay khi la luong thu cong)
        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap = !syncAuto
                ? itemWarehouseService.getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, itemIds)
                : new HashMap<>();

        ApplicationConstants.TransactionType transactionType = ApplicationConstants.TransactionType.fromValue(headerDTO.getTransType());
        List<LotMasterDTO> lotMasterDTOs = switch (transactionType) {
            case GI_RET -> ObjectUtils.isNotEmpty(lotIds)
                    ? new ArrayList<>(lotService.getLotMasterDTOByIds(context, lotIds).values())
                    : lotService.getLotMasterListByRefIds(context, refIds);
            case SI, GI_SO -> lotService.getLotMasterDTOGroupByIds(context, itemIds, siteIds, warehouseIds)
                    .values().stream().flatMap(Collection::stream).toList();
            default -> Collections.emptyList();
        };

        Map<Long, LotTransactionDTO> lotTransactionDTOByMap = new HashMap<>();

        // Lay thong tin tai khoan tu ERP
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());

        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());
            if (itemDTO == null || !Objects.equals(itemDTO.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            transaction.setItemCode(itemDTO.getCode());
            String pricingMethod = itemDTO.getPricingMethod();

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
            }

            // Build du lieu Lot Transaction
            lotService.processUpdateLot(
                    context, isCompany, transaction, pricingMethod, baseUnit, baseQuantity, headerDTO,
                    lotMasterDTOs, itemSiteDTOByMap, lotTransactionDTOByMap
            );

            // Build du lieu tai khoan
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);

            // Build du lieu Ton kho
            if (!syncAuto) {
                itemWarehouseService.updateWarehouseQuantity(context, itemWarehouseDTOByMap, transaction, baseQuantity);
            }
        });

        headerDTO.setTransactions(invTransactionDTOs);
        headerDTO.setLotTransactions(lotTransactionDTOByMap.values().stream().toList());
        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .lotTransactions(lotTransactionDTOByMap.values().stream().toList())
                .itemWarehouses(itemWarehouseDTOByMap.values().stream().toList())
                .build();

        // Xu ly giu lieu nghiep vu
        Map<String, Object> result = handleProcess(context, syncAuto, TransactionType.GI, request);

        if ("error".equals(result.get("status"))) {
            return result;
        }
        List<CoElement> elements;
        List<Long> invAccountIds = new ArrayList<>();
        if (!invAccountingDTOs.isEmpty()) {
            invAccountIds = invAccountingDTOs.stream().map(InvAccountingDTO::getId).toList();
        }
        elements = coElementService.getByInvAccountIds(context, invAccountIds);

        // Day du lieu tai khoan sang GL
        syncErpGL(context, headerDTO, invAccountingDTOs, elements);

        return result;
    }

    @Override
    protected void saveBatchOtherAll(Connection connection, RequestContext context, HeaderRequest request) {
        // Luu du lieu ItemWarehouse
        itemWarehouseCustomRepo.processSaveAll(connection, context, request.getItemWarehouses());
    }

}
