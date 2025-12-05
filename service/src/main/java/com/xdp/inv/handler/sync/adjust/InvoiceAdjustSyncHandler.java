package com.xdp.inv.handler.sync.adjust;

import com.xdp.inv.dto.erp.TransCoaDTO;
import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ApplicationConstants.TransactionType;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvoiceAdjustSyncHandler extends BaseSyncHandler {

    final ItemExchangeService itemExchangeService;
    final LotService lotService;

    @Override
    public List<TransactionType> getTypes() {
        return List.of(TransactionType.ADJ_IN, TransactionType.ADJ_OUT);
    }

    @Override
    @Transactional
    public Object processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        String refHeaderCode = headerDTO.getCode();
        copyHeader(context, headerDTO);
        headerDTO.setType(ApplicationConstants.AdjustType.INVOICE.getValue());
        if (ObjectUtils.isEmpty(headerDTO.getTransaction())) {
            headerDTO.setTransaction(headerDTO.getTransType());
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        Set<Long> siteIds = new HashSet<>();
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

            copyTransaction(context, headerDTO, transaction, refHeaderCode, true);
            transaction.setRefHeaderCode(refHeaderCode);

            // Hoa don nhan don gia tu Unit Cost
            transaction.setTotalAmount(BigDecimal.valueOf(transaction.getUnitCost()));
            totalAmount = totalAmount.add(transaction.getTotalAmount());
            invTransactionDTOs.add(transaction);

            siteIds.add(transaction.getSiteId());
            itemIds.add(transaction.getItemId());
        }
        headerDTO.setSiteId(siteIds.stream().findFirst().orElse(0L));
        headerDTO.setTotalAmount(totalAmount.doubleValue());

        // Luu y: Tim kiem xong du lieu itemIds se bi xoa di ---> Vi the khong mang itemIds di tim kiem cai khac duoc
        Set<Long> filterItemIds = new HashSet<>(itemIds);
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByID(context, filterItemIds);

        Map<Long, LotMasterDTO> lotMasterDTOByMap = lotService.getLotMasterByRefIds(context, refIds)
                .collect(Collectors.toMap(LotMasterDTO::getInvTransactionRefId, Function.identity(), (a, b) -> a));

        Map<Long, LotTransactionDTO> lotTransactionDTOByMap = new HashMap<>();

        // Lay thong tin tai khoan tu ERP
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());

        invTransactionDTOs.forEach(transaction -> {
            transaction.setAdjustDiffAmount(BigDecimal.valueOf(transaction.getUnitCost()));

            ItemDTO itemDTO = itemDTOByMap.getOrDefault(transaction.getItemId(), new ItemDTO());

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

            double remainQuantity = lotService.processUpdateLotForInvoice(
                    context, transaction, baseUnit, baseQty, headerDTO,
                    lotMasterDTOByMap, lotTransactionDTOByMap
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

        Map<String, Object> result = new HashMap<>();
        try {
            result = getCalculationHandlerFactory()
                    .calculateSync(context, TransactionType.ADJ.getValue(), request, false);
        } catch (Exception e) {
            result.put("status", "error");
            result.put("messages", e.getMessage());
            throw new BusinessException(e.getMessage());
        }

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Day du lieu tai khoan sang GL
        syncErpGL(context, headerDTO, invAccountingDTOs);

        return result;
    }

}
