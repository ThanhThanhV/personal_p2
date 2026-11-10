package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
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
    final MdItemExchangeService mdItemExchangeService;

    final MdInventoryCatalog mdCatalog;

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

        Set<Long> rawItemIds = DTOs.stream()
                .filter(dto -> org.apache.commons.lang3.StringUtils.isBlank(dto.getItemCode()))
                .map(SoTransactionDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> rawWarehouseIds = DTOs.stream()
                .filter(dto -> org.apache.commons.lang3.StringUtils.isBlank(dto.getWarehouseCode()))
                .map(SoTransactionDTO::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> rawSiteIds = DTOs.stream()
                .filter(dto -> org.apache.commons.lang3.StringUtils.isBlank(dto.getSiteCode()))
                .map(SoTransactionDTO::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // ID được giữ nguyên khi chuyển danh mục; cả giữ và hoàn giữ tồn đều tra MD.
        Map<String, WarehouseDTO> warehouseDTOMap = mdCatalog.warehousesByCodes(context, rawWarehouseCodes);
        Map<String, SiteDTO> siteDTOMap = mdCatalog.sitesByCodes(context, rawSiteCodes);
        Map<Long, WarehouseDTO> warehouseDTOByIdMap = mdCatalog.warehousesByIds(context, rawWarehouseIds);
        Map<Long, SiteDTO> siteDTOByIdMap = mdCatalog.sitesByIds(context, rawSiteIds);
        Map<Long, ItemDTO> itemDTOByIdMap = mdCatalog.itemsWithExchangesByIds(context, rawItemIds);

        Set<String> itemCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> refCodes = new HashSet<>();

        List<LotTransaction> lotTransactions = new ArrayList<>();

        Set<String> rawItemCodes = DTOs.stream()
                .map(SoTransactionDTO::getItemCode)
                .filter(org.apache.commons.lang3.StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        Map<String, ItemDTO> itemDTOMap = mdCatalog.itemsWithExchangesByCodes(context, rawItemCodes);

        DTOs.forEach(dto -> {
            ItemDTO item = org.apache.commons.lang3.StringUtils.isNotBlank(dto.getItemCode())
                    ? itemDTOMap.get(dto.getItemCode())
                    : itemDTOByIdMap.get(dto.getItemId());
            WarehouseDTO warehouse = org.apache.commons.lang3.StringUtils.isNotBlank(dto.getWarehouseCode())
                    ? warehouseDTOMap.get(dto.getWarehouseCode())
                    : warehouseDTOByIdMap.get(dto.getWarehouseId());
            SiteDTO site = org.apache.commons.lang3.StringUtils.isNotBlank(dto.getSiteCode())
                    ? siteDTOMap.get(dto.getSiteCode())
                    : siteDTOByIdMap.get(dto.getSiteId());

            if (item != null) {
                dto.setItemId(item.getId());
                dto.setItemCode(item.getCode());
                itemDTOMap.put(item.getCode(), item);
            }
            if (warehouse != null) {
                dto.setWarehouseId(warehouse.getId());
                dto.setWarehouseCode(warehouse.getCode());
                warehouseDTOMap.put(warehouse.getCode(), warehouse);
            }
            if (site != null) {
                dto.setSiteId(site.getId());
                dto.setSiteCode(site.getCode());
                siteDTOMap.put(site.getCode(), site);
            }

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
                BigDecimal baseQuantity = mdItemExchangeService.convertQuantity(
                        context, dto.getItemCode(), dto.getUnit(),
                        itemDTO.getUnit(), dto.getQuantity(), itemDTO
                );
                // dto.setUnitBase(item.getUnit());
                dto.setQuantity(baseQuantity);
            }

            WarehouseDTO warehouse = warehouseDTOMap.get(dto.getWarehouseCode());
            SiteDTO site = siteDTOMap.get(dto.getSiteCode());

            String key = StringUtils.buildMultiKey(
                    dto.getUnit(), itemDTO.getId(),
                    site == null ? null : site.getId(),
                    warehouse == null ? null : warehouse.getId(), null);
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
