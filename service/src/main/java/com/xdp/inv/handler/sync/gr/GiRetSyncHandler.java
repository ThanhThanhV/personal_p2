package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.dto.LogSyncDataRecord;
import com.xdp.inv.dto.erp.TransCoaDTO;
import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ApplicationConstants.TransactionType;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Component
@RequiredArgsConstructor
public class GiRetSyncHandler extends BaseSyncHandler {

    private final ItemSiteService itemSiteService;
    private final ItemExchangeService itemExchangeService;
    private final LotService lotService;
    private final ScmProperties scmProperties;

    @Override
    public List<ApplicationConstants.TransactionType> getTypes() {
        return List.of(TransactionType.GI_RET);
    }

    @Override
    @Transactional
    public Object processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        copyHeader(context, headerDTO);

        boolean isCompany = scmProperties.getCalculate().isCompany(context.getCompanyId());

        BigDecimal totalAmount = BigDecimal.ZERO;
        Set<Long> siteIds = new HashSet<>();
        // Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> refIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);

            if (ObjectUtils.isNotEmpty(transaction.getRefId())) {
                refIds.add(transaction.getRefId());
            }

            copyTransaction(context, headerDTO, transaction, false);

            totalAmount = totalAmount.add(transaction.getTotalAmount());
            invTransactionDTOs.add(transaction);

            siteIds.add(transaction.getSiteId());
            // warehouseIds.add(transaction.getWarehouseId());
            itemIds.add(transaction.getItemId());
        }

        headerDTO.setTotalAmount(totalAmount.doubleValue());

        // Luu y: Tim kiem xong du lieu itemIds se bi xoa di ---> Vi the khong mang itemIds di tim kiem cai khac duoc
        Set<Long> filterItemIds = new HashSet<>(itemIds);
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByID(context, filterItemIds);

        Map<String, ItemSiteDTO> itemSiteDTOByMap =
                isCompany ? itemSiteService.getItemSiteDTOByMap(context, itemIds)
                        : itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);

        List<LotMasterDTO> lotMasterDTOs = lotService.getLotMasterByRefIds(context, refIds).toList();
        // List<LotMasterDTO> lotMasterDTOs = lotService.getLotMasterDTOs(context, Set.of(-1L), itemIds, siteIds, warehouseIds);
        Map<Long, LotTransactionDTO> lotTransactionDTOByMap = new HashMap<>();

        // Lay thong tin tai khoan tu ERP
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());

        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.getOrDefault(transaction.getItemId(), new ItemDTO());
            String pricingMethod = itemDTO.getPricingMethod();

            Double baseQty = Optional.ofNullable(transaction.getQuantity()).orElse(0.0);
            String baseUnit = transaction.getUnit();
            if (!Objects.equals(transaction.getUnit(), itemDTO.getUnit()) && baseQty > 0) {
                baseQty = itemExchangeService.convertQuantity(
                        context,
                        transaction.getItemId(),
                        transaction.getUnit(),
                        itemDTO.getUnit(),
                        transaction.getQuantity()
                );
                baseUnit = itemDTO.getUnit();
            }

            double remainQuantity = lotService.processUpdateLot(
                    context, transaction, pricingMethod, baseUnit, baseQty, headerDTO,
                    lotMasterDTOs, itemSiteDTOByMap, lotTransactionDTOByMap
            );

            if (remainQuantity == -1) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            }
            if (remainQuantity > 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }

            // Build du lieu tai khoan
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);
        });

        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .lotTransactions(lotTransactionDTOByMap.values().stream().toList())
                .build();

        LogSyncDataRecord<Map<String, Object>> response = logSyncDataService.logProcess(
                context,
                headerDTO.getCode(),
                "GiRetSyncHandler ---> processSync() ---> getCalculationStrategyFactory() ---> calculateSync()",
                ApplicationConstants.STATE.APPROVED.name(),
                () -> getCalculationStrategyFactory().calculateSync(context, TransactionType.GI.getValue(), request, false),
                false
        );

        boolean isError = response.result().get("status").equals("error");
        if (isError) {
            return response.result();
        }

        // Day du lieu tai khoan sang GL
        syncErpGL(context, headerDTO, invAccountingDTOs);

        return response.result();
    }

}
