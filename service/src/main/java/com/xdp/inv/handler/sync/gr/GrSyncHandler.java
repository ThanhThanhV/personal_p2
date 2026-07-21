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
        copyHeader(context, headerDTO, true);

        Set<Long> itemIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);

            copyTransaction(context, headerDTO, transaction, refHeaderCode, false);
            invTransactionDTOs.add(transaction);
        }

        validateTransactionIds(context, invTransactionDTOs);
        for (InvTransactionDTO transaction : invTransactionDTOs) {
            itemIds.add(transaction.getItemId());
        }

        if (Objects.equals(ApplicationConstants.TransactionType.ODOO.getValue(), headerDTO.getTransaction())) {
            headerDTO.setTransaction(ApplicationConstants.TransactionType.GR.getValue());
            headerDTO.setApplication(ApplicationConstants.Application.scm_so_service.getValue());
            if (ObjectUtils.isEmpty(headerDTO.getRelatedRef())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_related_ref);
            }
        }

        // Luu y: Tim kiem xong du lieu itemIds se bi xoa di ---> Vi the khong mang itemIds di tim kiem cai khac duoc
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByID(context, itemIds);

        // Lay thong tin tai khoan tu ERP
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());

        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());
            if (itemDTO == null || !Objects.equals(itemDTO.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            transaction.setItemCode(itemDTO.getCode());
            transaction.setShelfLife(itemDTO.getShelfLife());
            transaction.setUnitBase(itemDTO.getUnit());

            // Build du lieu tai khoan
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);
        });

        headerDTO.setTransactions(invTransactionDTOs);
        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .build();

        // Xu ly giu lieu nghiep vu
        Map<String, Object> result = handleProcess(context, syncAuto, TransactionType.GR, request);

        if ("error".equals(result.get("status"))) {
            return result;
        }
        List<CoElement> elements = new ArrayList<>();
        List<Long> invAccountIds = new ArrayList<>();
        if (!invAccountingDTOs.isEmpty()) {
            invAccountIds = invAccountingDTOs.stream().map(InvAccountingDTO::getId).toList();
        }
        elements = coElementService.getByInvAccountIds(context, invAccountIds);

        // Day du lieu tai khoan sang GL
        syncErpGL(context, headerDTO, invAccountingDTOs, elements);

        return result;
    }

}
