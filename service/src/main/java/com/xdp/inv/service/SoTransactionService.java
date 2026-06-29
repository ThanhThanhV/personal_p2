package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@Slf4j
@RequiredArgsConstructor
public class SoTransactionService {

    final LotTransactionRepo lotTransactionRepo;
    final ItemWarehouseRepo itemWarehouseRepo;

    final ItemWarehouseService itemWarehouseService;
    final ItemExchangeService itemExchangeService;

    final SiteClient siteClient;
    final WarehouseClient warehouseClient;
    final ItemClient itemClient;

    public Map<Long, List<InfoMessageDTO>> processInventory(
            RequestContext context, TransactionRequest<SoTransactionDTO> request
    ) {
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        boolean showError = request.isShowError();
        boolean restore = request.isRestore();
        List<SoTransactionDTO> DTOs = request.getTransactions();

        if (ObjectUtils.isEmpty(DTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

        Set<String> rawWarehouseCodes = DTOs.stream()
                .map(SoTransactionDTO::getWarehouseCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<String> rawSiteCodes = DTOs.stream()
                .map(SoTransactionDTO::getSiteCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseDTO> warehouseDTOMap = warehouseClient.getMapByCodes(context, rawWarehouseCodes);
        Map<String, SiteDTO> siteDTOMap = siteClient.getMapByCodes(context, rawSiteCodes);

        Set<String> itemCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> refCodes = new HashSet<>();

        List<LotTransaction> lotTransactions = new ArrayList<>();

        DTOs.forEach(dto -> {
            if (ObjectUtils.isNotEmpty(dto.getItemCode())) {
                itemCodes.add(dto.getItemCode());
            }
            if (dto.getWarehouseCode() != null && warehouseDTOMap.containsKey(dto.getWarehouseCode())) {
                warehouseCodes.add(warehouseDTOMap.get(dto.getWarehouseCode()).getCode());
            }
            if (dto.getSiteCode() != null && siteDTOMap.containsKey(dto.getSiteCode())) {
                siteCodes.add(siteDTOMap.get(dto.getSiteCode()).getCode());
            }
            refCodes.add(dto.getCode());
        });

        // Lay thong tin Hang hoa
        Map<String, ItemDTO> itemDTOMap = itemClient.getMapByCodes(context, itemCodes);

        // Lay thong tin Ton kho
        Map<String, ItemWarehouse> itemWarehouseByMap = itemWarehouseService.getItemWarehouseByMap(context, siteCodes, warehouseCodes, itemCodes);

        DTOs.forEach(dto -> {
            Long id = dto.getId();

            ItemDTO itemDTO = itemDTOMap.get(dto.getItemCode());
            if (ObjectUtils.isEmpty(itemDTO)) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ApplicationConstants.ValidationCode.lot_transaction_not_blank_item_code
                );
                return;
            }

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(itemDTO.getUnit(), dto.getUnit())) {
                BigDecimal baseQuantity = itemExchangeService.convertQuantity(
                        context, dto.getItemCode(), itemDTO.getUnit(),
                        dto.getUnit(), dto.getQuantity()
                );
                // dto.setUnitBase(item.getUnit());
                dto.setQuantity(baseQuantity);
            }

            String warehouseCode = dto.getWarehouseCode() != null && warehouseDTOMap.containsKey(dto.getWarehouseCode())
                    ? warehouseDTOMap.get(dto.getWarehouseCode()).getCode()
                    : null;

            String siteCode = dto.getSiteCode() != null && siteDTOMap.containsKey(dto.getSiteCode())
                    ? siteDTOMap.get(dto.getSiteCode()).getCode()
                    : null;

            String key = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), siteCode, warehouseCode);
            ItemWarehouse itemWarehouse = itemWarehouseByMap.get(key);
            if (ObjectUtils.isEmpty(itemWarehouse)) {
                handleInfoMessages(
                        showError, infoMessages, id, "itemWarehouse",
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_found
                );
                return;
            }

            BigDecimal allocated = itemWarehouse.getAllocated(); // VD: dang co 20, 1 ong khac
            BigDecimal onHand = itemWarehouse.getOnHand(); // VD: dang co 50
            BigDecimal available = itemWarehouse.getAvailable(); // VD: dang co 30
            BigDecimal quantity = dto.getQuantity();// xuat di 30

            BigDecimal newAvailable = restore
                    ? available.add(quantity)
                    : available.subtract(quantity);

            if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
                handleInfoMessages(
                        showError, infoMessages, id, "itemWarehouse",
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough
                );
                return;
            }

            // Huy, xoa ---> Khoi phuc lai
            if (!restore) {
                allocated = allocated.add(quantity);

                LotTransaction lotTransaction = LotTransaction.build(context, dto, itemDTO, itemWarehouse);
                lotTransactions.add(lotTransaction);
            }

            // Xu ly cap nhap ton kho
            itemWarehouse.setAllocated(allocated);
            itemWarehouse.setAvailable(newAvailable);
            itemWarehouse.setOnHand(onHand);
            itemWarehouse.setUpdateBy(context.getRequester());
            itemWarehouse.setModifiedDate(context.getRequestTime());
            itemWarehouseByMap.put(key, itemWarehouse);

            // Phe duyet Xuat kho 30
            // allocated = 50 - 30 = 20
            // onHand = 50 - 30 = 20
            // available = 0
        });

        if (!restore) {
            lotTransactionRepo.saveAll(lotTransactions);
        } else {
            lotTransactionRepo.deleteByCompanyIdAndRefCodeIn(context.getCompanyId(), refCodes);
        }

        itemWarehouseRepo.saveAll(itemWarehouseByMap.values());

        return infoMessages;
    }

}
