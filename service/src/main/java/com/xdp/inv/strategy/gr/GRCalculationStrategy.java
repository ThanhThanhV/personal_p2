package com.xdp.inv.strategy.gr;

import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationResult;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * GR - Goods Receive: Nhap hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua Item tren ItemSite theo pricing method (AVG, FIFO, LIFO , FEFO)
 * - Phan nay chi tinh AVG (Gia trung binh)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GRCalculationStrategy
        extends AbstractCalculationStrategy
        implements CalculationStrategy<InvHeaderDTO> {


    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = InvHeaderValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        List<InvTransactionDTO> transactions = invTransactionRepo
                .getInvTransactionDTOsBy(context.getCompanyId(), header.getId(), true)
                .toList();

        if (transactions.isEmpty()) return validate;

        CalculationResult result = processCalculation(context, header, transactions, validate);

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        saveBatchAll(context, header, result, false);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request)) return null;

        InvHeaderDTO header = request.getHeader();
        List<InvTransactionDTO> transactions = request.getTransactions();

        Map<String, Object> validate = InvHeaderValidator.validate(
                header, 5, getType(), checkApprovedStatuses, isThrow
        );

        if (transactions.isEmpty()) return validate;

        CalculationResult result = processCalculation(context, header, transactions, validate);

        if ("error".equals(validate.get("status"))) return validate;

        saveBatchAll(context, header, result, true);

        return validate;
    }

    @Override
    public Map<String, Object> cancel(RequestContext context, Integer prevStatus, InvHeaderDTO invHeaderDTO, boolean isThrow) {
        return Map.of();
    }

    private CalculationResult processCalculation(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            List<InvTransactionDTO> invTransactions,
            Map<String, Object> validate
    ) {
        CalculationResult calculationResult = CalculationResult.builder().build();

        if (ObjectUtils.isEmpty(invTransactions)) {
            calculationResult.setValidate(validate);
            return calculationResult;
        }

        boolean isCompany = scmProperties.getCalculate().isCompany(context.getCompanyId());

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<InvTransactionDTO>> invTransactionDTOGroupByMap = new HashMap<>();
        Map<String, InvTransactionDTO> lastInvTransactionDTOByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();

        if (invTransactions.isEmpty()) {
            // return ValidateUtils.handleError(result, ApplicationConstants.ValidationCode.not_found_data, isThrow);
            return calculationResult;
        }

        // Luu y: Tim trong Cache xong no se xoa du lieu trong filterItemIds
        Set<Long> filterItemIds = invTransactions.stream().filter(Objects::nonNull).map(InvTransactionDTO::getItemId).collect(Collectors.toSet());
        Map<Long, ItemDTO> itemDTOMap = getItemDTOByMap(context, filterItemIds);

        for (InvTransactionDTO tranDTO : invTransactions) {
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);

            String lotCode = generateCode(context, Map.of("ITEM", tranDTO.getItemCode()));
            LotMasterDTO lotMasterDTO = InvHeaderBusiness.buildLotMasterDTO(tranDTO, lotCode);

            // Thong tin hang hoa
            ItemDTO itemDTO = itemDTOMap.getOrDefault(tranDTO.getItemId(), new ItemDTO());
            String unitBase = itemDTO.getUnit();
            String pricingMethod = itemDTO.getPricingMethod();

            if (ObjectUtils.isEmpty(unitBase)) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.item_validate_not_found_unit_base, false);
                continue;
            }
            if (ObjectUtils.isEmpty(pricingMethod)) {
                ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.item_validate_not_found_pricing_method, false);
                continue;
            }

            if (!Objects.equals(unitBase, tranDTO.getUnit())) {
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemId(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                lotMasterDTO.setQuantity(baseQuantity);
                lotMasterDTO.setAvailable(baseQuantity);
                lotMasterDTO.setUnit(unitBase);
                Double amount = CommonUtils.round(tranDTO.getTotalAmount().longValue() / baseQuantity);
                lotMasterDTO.setUnitCost(amount);
                // Gan cho TransactionDTO
                tranDTO.setUnit(unitBase);
                tranDTO.setQuantity(baseQuantity);
                tranDTO.setUnitCost(amount);
            }

            lotMasterDTO.setInvHeaderId(invHeaderDTO.getId());
            processLotMasters.add(lotMasterDTO);
            processLotHistories.add(InvHeaderBusiness.buildLotHistory(lotMasterDTO, invHeaderDTO,
                    ApplicationConstants.Command.INCREASE.name(), true));

            String itemSiteKey = isCompany
                    ? StringUtils.buildMultiKey(unitBase, tranDTO.getItemId(), 0)
                    : StringUtils.buildMultiKey(unitBase, tranDTO.getItemId(), tranDTO.getSiteId());

            // Gom group theo key
            invTransactionDTOGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, pricingMethod);

            // Cap nhap transaction cuoi cung theo ngay
            lastInvTransactionDTOByMap.put(itemSiteKey, tranDTO);

            // Gan LotId cho Transaction
            tranDTO.setLotId(lotMasterDTO.getId());
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = isCompany
                ? getItemSiteDTOByMap(context, itemIds)
                : getItemSiteDTOByMap(context, siteIds, itemIds);

        // Xu ly du lieu Tu LotMaster
        processLotMasters.forEach(dto -> {
            String key = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouse(
                    key, dto, itemWareHouseDTOByMap, processItemWarehouseHistories, false
            );
            itemWareHouseDTOByMap.put(key, itemWarehouseDTO);

            String itemSiteKey = isCompany
                    ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                    : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
            double newAvailable = Optional.ofNullable(dto.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Xu ly InvTransaction de tinh gia trung binh
        invTransactionDTOGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = InvHeaderBusiness.buildOrUpdateItemSiteBase(
                    context,
                    itemSiteKey,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastInvTransactionDTOByMap,
                    list,
                    processItemSiteHistories
            );
            processItemSites.add(itemSiteDTO);
        });

        return CalculationResult.builder()
                .validate(validate)
                .itemWarehouses(processItemWarehouses)
                .itemWarehouseHistories(processItemWarehouseHistories)
                .itemSites(processItemSites)
                .itemSiteHistories(processItemSiteHistories)
                .lots(processLotMasters)
                .lotHistories(processLotHistories)
                .invTransactions(invTransactions)
                .build();
    }



    private void saveBatchAll(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSync
    ) {
        DataSource dataSource=null;
        Connection connection = null;
        try {
            dataSource=getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            CommonUtils.saveBatch("ItemWarehouse", rs.getItemWarehouses().size(),
                    c -> itemWarehouseCustomRepo.processSaveAll(c, context, rs.getItemWarehouses()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemWarehouseHistory", rs.getItemWarehouseHistories().size(),
                    c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, rs.getItemWarehouseHistories()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemSite", rs.getItemSites().size(),
                    c -> itemSiteCustomRepo.processSaveAll(c, context, rs.getItemSites()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemSiteHistory", rs.getItemSiteHistories().size(),
                    c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, rs.getItemSiteHistories()),
                    connection, context
            );

            CommonUtils.saveBatch("LotMaster", rs.getLots().size(),
                    c -> lotMasterCustomRepo.processSaveAll(c, context, rs.getLots()),
                    connection, context
            );

            CommonUtils.saveBatch("LotHistory", rs.getLotHistories().size(),
                    c -> lotHistoryCustomRepo.processSaveAll(c, context, rs.getLotHistories()),
                    connection, context
            );

            if (isSync) {
                CommonUtils.saveBatch("InvTransaction", rs.getInvTransactions().size(),
                        c -> invTransactionCustomRepo.processSaveAll(c, context, rs.getInvTransactions()),
                        connection, context
                );

                invHeaderCustomRepo.processSave(connection, context, invHeaderDTO);
            } else {
                CommonUtils.saveBatch("InvTransaction", rs.getInvTransactions().size(),
                        c -> invTransactionCustomRepo.processUpdateByLot(c, context, rs.getInvTransactions()),
                        connection, context
                );

                invHeaderCustomRepo.updateStatus(connection, context, invHeaderDTO);
            }

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GRCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

}
