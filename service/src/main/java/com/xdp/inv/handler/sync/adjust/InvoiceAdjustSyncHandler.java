package com.xdp.inv.handler.sync.adjust;

import com.xdp.inv.handler.sync.BaseSyncHandler;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvoiceAdjustSyncHandler extends BaseSyncHandler {

    final ItemExchangeService itemExchangeService;
    final LotService lotService;
    final CoElementService coElementService;
    final SerialFacade serialFacade;

    public static JsonObject getPeriod(RequestContext context, Instant date) throws Exception {
        return StaticContextAccessor.getBean(MasterDataService.class).fetchPeriod(context, date);
    }

    @Override
    public List<TransactionType> getTypes() {
        return List.of(TransactionType.ADJ_IN, TransactionType.ADJ_OUT);
    }

    @Override
    @Transactional
    public Map<String, Object> processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        boolean syncAuto = headerDTO.getSyncAuto();
        String refHeaderCode = headerDTO.getCode();
        copyHeader(context, headerDTO, false);
        headerDTO.setApplication(ApplicationConstants.Application.scm_invoice_service.getValue());
        headerDTO.setType(ApplicationConstants.AdjustType.INVOICE.getValue());
        if (ObjectUtils.isEmpty(headerDTO.getTransaction())) {
            headerDTO.setTransaction(headerDTO.getTransType());
        }

        try {
            JsonObject period = getPeriod(context, headerDTO.getTransDate());
            String code = period.getString("code");
            headerDTO.setPeriod(code);
        } catch (Exception e) {
            log.error("---> InvoiceAdjustSyncHandler.processSync() ---> Not found period for date: {}, error: {}", headerDTO.getTransDate(), e.getMessage());
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_found_period);
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        Set<Long> itemIds = new HashSet<>();
        Set<Long> refIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        List<InvTransactionDTO> invTransactionDTOs = new ArrayList<>();
        List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

        for (Object object : jsonArray) {
            JsonObject data = JsonObject.mapFrom(object);
            InvTransactionDTO transaction = data.mapTo(InvTransactionDTO.class);

            if (ObjectUtils.isNotEmpty(transaction.getRefId())) {
                refIds.add(transaction.getRefId());
            }
            Optional.ofNullable(transaction.getLotId()).ifPresent(lotIds::add);

            copyTransaction(context, headerDTO, transaction, refHeaderCode, true);

            // Hoa don nhan don gia tu Unit Cost
            transaction.setTotalAmount(transaction.getAdjustDiffAmount());
            totalAmount = totalAmount.add(transaction.getTotalAmount());
            invTransactionDTOs.add(transaction);

        }
        validateTransactionIds(context, invTransactionDTOs);
        for (InvTransactionDTO transaction : invTransactionDTOs) {
            itemIds.add(transaction.getItemId());
        }
        headerDTO.setTotalAmount(totalAmount);

        Map<Long, ItemDTO> itemDTOByMap = itemService.getMapByIds(context, itemIds);

        Map<Long, LotMasterDTO> lotMasterDTOByMap = ObjectUtils.isNotEmpty(lotIds)
                ? lotService.getLotMasterDTOByIds(context, lotIds)
                : lotService.getLotMasterMapByRefIds(context, refIds);

        Map<Long, LotTransactionDTO> lotTransactionDTOByMap = new HashMap<>();

        // Lay thong tin tai khoan tu ERP
        TransCoaDTO transCoaDTO = executeErpMdService.getTransByCode(context, headerDTO.getTransCode());
        Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, "InvoiceAdjustSyncHandler.processSync");

        invTransactionDTOs.forEach(transaction -> {
            ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());
            if (itemDTO == null || !Objects.equals(itemDTO.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            transaction.setItemCode(itemDTO.getCode());
            transaction.setPricingMethod(itemDTO.getPricingMethod());
            transaction.setStandardCost(itemDTO.getStandardCost());

            BigDecimal baseQuantity = Optional.ofNullable(transaction.getQuantity())
                    .orElse(BigDecimal.ZERO);

            String baseUnit = transaction.getUnit();

            if (!Objects.equals(transaction.getUnit(), itemDTO.getUnit())
                    && baseQuantity.compareTo(BigDecimal.ZERO) > 0) {

                baseQuantity = itemExchangeService.convertQuantity(
                        context,
                        transaction.getItemId(),
                        transaction.getUnit(),
                        itemDTO.getUnit(),
                        baseQuantity
                );

                baseUnit = itemDTO.getUnit();
            }

            lotService.processUpdateLotForInvoice(
                    context, transaction, baseUnit, baseQuantity, headerDTO,
                    lotMasterDTOByMap, lotTransactionDTOByMap
            );

            // Luôn tạo biến động lô bằng giá thực tế trước, sau đó mới định giá chứng từ theo giá chuẩn.
            CalculationBusiness.validateStandardCostSnapshot(transaction);

            // Build du lieu tai khoan
            invAccountingService.buildInvAccounting(context, headerDTO, transaction, itemDTO, transCoaDTO, invAccountingDTOs);
            invAccountingService.validateTransactionPostingAccounts(
                    context, transaction, postableAccountCodes, "InvoiceAdjustSyncHandler.transaction");
        });

        headerDTO.setTransactions(invTransactionDTOs);
        headerDTO.setLotTransactions(lotTransactionDTOByMap.values().stream().toList());
        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .invTransactions(invTransactionDTOs)
                .invAccountings(invAccountingDTOs)
                .postableAccountCodes(postableAccountCodes)
                .lotTransactions(lotTransactionDTOByMap.values().stream().toList())
                .build();

        // Xu ly giu lieu nghiep vu
        Map<String, Object> result = handleProcess(context, syncAuto, TransactionType.ADJ, request);

        if ("error".equals(result.get("status"))) {
            return result;
        }

        // Sync thu cong tao DRAFT; sync tu dong tao va duyet trong cung transaction.
        // Vi du hoa don ADJ-OUT quantity=2 se giu dung 2 serial truoc khi commit.
        processSerialAfterSync(context, headerDTO, syncAuto);

        List<CoElement> elements = new ArrayList<>();
        List<Long> invAccountIds = new ArrayList<>();
        if (!invAccountingDTOs.isEmpty()) {
            invAccountIds = invAccountingDTOs.stream().map(InvAccountingDTO::getId).toList();
        }
        elements = coElementService.getByInvAccountIds(context, invAccountIds);
        List<InvAccounting> invAccountingS = invAccountingService.getByIds(context, invAccountIds);
        // Day du lieu tai khoan sang GL
        syncErpGL(context, headerDTO, invAccountingDTOs, elements, postableAccountCodes);

        return result;
    }

    /** Hoan tat serial dieu chinh sau khi du lieu chung tu da duoc ghi. */
    void processSerialAfterSync(
            RequestContext context,
            InvHeaderDTO header,
            boolean syncAuto
    ) {
        serialFacade.create(context, header);
        if (syncAuto) {
            // Sync tu dong khong qua start-request nen can dong bang cau hinh
            // serial truoc khi approve trong cung transaction.
            serialFacade.prepareForSubmission(context, header);
            serialFacade.approve(context, header);
        }
    }

}
