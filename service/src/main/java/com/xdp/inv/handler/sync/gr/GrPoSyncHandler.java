package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.dto.LogSyncDataRecord;
import com.xdp.inv.dto.erp.TransCoaDTO;
import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ApplicationConstants.TransactionType;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Component
public class GrPoSyncHandler extends BaseSyncHandler {

    @Override
    public List<ApplicationConstants.TransactionType> getTypes() {
        return List.of(TransactionType.GR_PO);
    }

    @Override
    @Transactional
    public Object processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        copyHeader(context, headerDTO);
        BigDecimal totalAmount = BigDecimal.ZERO;

        Set<Long> itemIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);

            copyTransaction(context, headerDTO, transaction, false);

            totalAmount = totalAmount.add(transaction.getTotalAmount());
            invTransactionDTOs.add(transaction);

            itemIds.add(transaction.getItemId());
        }

        headerDTO.setTotalAmount(totalAmount.doubleValue());

        // Luu y: Tim kiem xong du lieu itemIds se bi xoa di ---> Vi the khong mang itemIds di tim kiem cai khac duoc
        Set<Long> filterItemIds = new HashSet<>(itemIds);
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByID(context, filterItemIds);

        // Lay thong tin tai khoan tu ERP
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());

        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.getOrDefault(transaction.getItemId(), new ItemDTO());
            transaction.setShelfLife(itemDTO.getShelfLife());

            // Build du lieu tai khoan
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);
        });

        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .build();

        // Xu ly chay vao luong phe duyet
        LogSyncDataRecord<Map<String, Object>> response = logSyncDataService.logProcess(
                context,
                headerDTO.getCode(),
                "GrPoSyncHandler ---> processSync() ---> getCalculationStrategyFactory() ---> calculateSync()",
                ApplicationConstants.STATE.APPROVED.name(),
                () -> getCalculationStrategyFactory().calculateSync(context, TransactionType.GR.getValue(), request, false),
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
