package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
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
    final ItemRepo itemRepo;

    final ItemService itemService;
    final ItemWarehouseService itemWarehouseService;
    final ItemExchangeService itemExchangeService;
    final WarehouseService warehouseService;
    final SiteService siteService;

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

        Set<Long> rawWarehouseIds = DTOs.stream()
                .map(SoTransactionDTO::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> rawSiteIds = DTOs.stream()
                .map(SoTransactionDTO::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, WarehouseDTO> warehouseByIdMap = warehouseService.getMapByIds(context, rawWarehouseIds);
        Map<Long, SiteDTO> siteByIdMap = siteService.getMapByIds(context, rawSiteIds);

        Set<String> itemCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> refCodes = new HashSet<>();

        List<LotTransaction> lotTransactions = new ArrayList<>();

        DTOs.forEach(dto -> {
            if (ObjectUtils.isNotEmpty(dto.getItemCode())) {
                itemCodes.add(dto.getItemCode());
            }
            if (dto.getWarehouseId() != null && warehouseByIdMap.containsKey(dto.getWarehouseId())) {
                warehouseCodes.add(warehouseByIdMap.get(dto.getWarehouseId()).getCode());
            }
            if (dto.getSiteId() != null && siteByIdMap.containsKey(dto.getSiteId())) {
                siteCodes.add(siteByIdMap.get(dto.getSiteId()).getCode());
            }
            refCodes.add(dto.getCode());
        });

        // Lay thong tin Hang hoa
        Map<String, Item> itemByByMap = itemRepo.findAllByCompanyIdAndCodeIn(context.getCompanyId(), itemCodes)
                .stream()
                .collect(Collectors.toMap(Item::getCode, i -> i, (a, b) -> a));

        // Lay thong tin Ton kho
        Map<String, ItemWarehouse> itemWarehouseByMap = itemWarehouseService.getItemWarehouseByMap(context, siteCodes, warehouseCodes, itemCodes);

        DTOs.forEach(dto -> {
            Long id = dto.getId();

            Item item = itemByByMap.get(dto.getItemCode());
            if (ObjectUtils.isEmpty(item)) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ApplicationConstants.ValidationCode.lot_transaction_not_blank_item_id
                );
                return;
            }

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(item.getUnit(), dto.getUnit())) {
                BigDecimal baseQuantity = itemExchangeService.convertQuantity(context, dto.getItemCode(), item.getUnit(), dto.getUnit(), BigDecimal.valueOf(dto.getQuantity()));
                // dto.setUnitBase(item.getUnit());
                dto.setQuantity(baseQuantity.doubleValue());
            }

            String warehouseCode = dto.getWarehouseId() != null && warehouseByIdMap.containsKey(dto.getWarehouseId())
                    ? warehouseByIdMap.get(dto.getWarehouseId()).getCode()
                    : null;
            String siteCode = dto.getSiteId() != null && siteByIdMap.containsKey(dto.getSiteId())
                    ? siteByIdMap.get(dto.getSiteId()).getCode()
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
            BigDecimal quantity = BigDecimal.valueOf(dto.getQuantity()); // xuat di 30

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

                LotTransaction lotTransaction = LotTransaction.build(context, dto, item, itemWarehouse);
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
