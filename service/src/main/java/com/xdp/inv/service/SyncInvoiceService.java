package com.xdp.inv.service;

import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Connection;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class SyncInvoiceService {

    final InvHeaderCustomRepo invHeaderCustomRepo;
    final InvTransactionCustomRepo invTransactionCustomRepo;
    final LotTransactionCustomRepo lotTransactionCustomRepo;
    final InvAccountingCustomRepo invAccountingCustomRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;
    final ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

    final ItemExchangeService itemExchangeService;
    final LotService lotService;
    final ItemWarehouseService itemWarehouseService;
    final CoElementService coElementService;
    final IntegrationService integrationService;
    final InvAccountingService invAccountingService;
    final ExecuteErpMdService executeErpMdService;
    final SupportService supportService;
    final ItemSiteService itemSiteService;
    final ConfigService configService;

    final ItemClient itemClient;

    @Transactional
    public Object processSync(EventRequest<Map<String, Object>> record) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        List<Map<String, Object>> payload = (List<Map<String, Object>>) record.getPayload();

        try {
            Set<Long> itemIds = new HashSet<>();
            Set<Long> refIds = new HashSet<>();
            Set<String> transCodes = new HashSet<>();

            for (Map<String, Object> mapHeader : payload) {
                InvHeaderDTO header = JsonObject.mapFrom(mapHeader).mapTo(InvHeaderDTO.class);

                List<Map<String, Object>> transactions = (List<Map<String, Object>>) mapHeader.get("transactions");

                if (ObjectUtils.isEmpty(transactions)) continue;

                for (Map<String, Object> mapTran : transactions) {
                    InvTransactionDTO tran = JsonObject.mapFrom(mapTran).mapTo(InvTransactionDTO.class);

                    if (tran.getItemId() != null) itemIds.add(tran.getItemId());
                    if (tran.getRefId() != null) refIds.add(tran.getRefId());
                }

                if (header.getTransCode() != null) transCodes.add(header.getTransCode());
            }

            Map<Long, ItemDTO> itemMap = itemClient.getMapByID(context, itemIds);
            Map<Long, LotMasterDTO> lotMasterMap = lotService.getLotMasterMapByRefIds(context, refIds);
            Map<String, TransCoaDTO> transCoaMap = new HashMap<>();
            for (String code : transCodes) {
                transCoaMap.put(code, executeErpMdService.getTransByCode(context, code));
            }

            // PROCESS PHASE
            Map<String, ItemWarehouseDTO> itemWarehouseMap = new HashMap<>();
            List<ItemWarehouseHistoryDTO> itemWarehouseHistories = new ArrayList<>();

            Map<String, ItemSiteDTO> itemSiteMap = new HashMap<>();
            List<ItemSiteHistoryDTO> itemSiteHistories = new ArrayList<>();

            Map<String, LotMasterDTO> lotMasterGlobalMap = new HashMap<>();
            List<LotHistoryDTO> lotHistories = new ArrayList<>();

            List<InvHeaderDTO> headers = new ArrayList<>();
            List<InvTransactionDTO> transactionsAll = new ArrayList<>();
            List<InvAccountingDTO> accountingsAll = new ArrayList<>();
            List<LotTransactionDTO> lotTransactionsAll = new ArrayList<>();

            Map<String, List<InvAccountingDTO>> accountingByHeader = new HashMap<>();

            for (Map<String, Object> mapHeader : payload) {
                InvHeaderDTO header = JsonObject.mapFrom(mapHeader).mapTo(InvHeaderDTO.class);
                copyHeader(context, header, false);
                header.setType(ApplicationConstants.AdjustType.INVOICE.getValue());

                BigDecimal totalAmount = BigDecimal.ZERO;

                List<InvTransactionDTO> transList = new ArrayList<>();
                List<InvAccountingDTO> accList = new ArrayList<>();
                Map<Long, LotTransactionDTO> lotTranMap = new HashMap<>();

                List<Map<String, Object>> rawTrans = (List<Map<String, Object>>) mapHeader.get("transactions");

                if (ObjectUtils.isNotEmpty(rawTrans)) {
                    for (Map<String, Object> mapTran : rawTrans) {
                        InvTransactionDTO tran = JsonObject.mapFrom(mapTran).mapTo(InvTransactionDTO.class);
                        copyTransaction(context, header, tran, header.getCode(), true);

                        totalAmount = totalAmount.add(
                                Optional.ofNullable(tran.getAdjustDiffAmount()).orElse(BigDecimal.ZERO)
                        );

                        transList.add(tran);

                        // BUSINESS
                        ItemDTO item = itemMap.get(tran.getItemId());
                        if (item == null)
                            throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found);

                        double qty = ObjectUtils.defaultIfNull(tran.getQuantity(), 0D);
                        String baseUnit = tran.getUnit();

                        if (item.getUnit() != null && !item.getUnit().equals(tran.getUnit()) && qty > 0) {
                            qty = itemExchangeService.convertQuantity(
                                    context, tran.getItemId(), tran.getUnit(), item.getUnit(), qty
                            );
                            baseUnit = item.getUnit();
                        }

                        lotService.processUpdateLotForInvoice(
                                context, tran, baseUnit, qty, header, lotMasterMap, lotTranMap
                        );

                        TransCoaDTO transCoa = transCoaMap.get(header.getTransCode());

                        invAccountingService.buildInvAccounting(
                                context, header, tran, item, transCoa, accList
                        );
                    }
                }

                header.setTotalAmount(totalAmount.doubleValue());

                accountingByHeader.put(header.getCode(), accList);

                // CALCULATION
                processCalculation(
                        context,
                        header,
                        new ArrayList<>(lotTranMap.values()),
                        itemWarehouseMap,
                        itemWarehouseHistories,
                        itemSiteMap,
                        itemSiteHistories,
                        lotMasterGlobalMap,
                        lotHistories,
                        configService.isCompany(context),
                        true
                );

                headers.add(header);
                transactionsAll.addAll(transList);
                accountingsAll.addAll(accList);
                lotTransactionsAll.addAll(lotTranMap.values());
            }

            // SAVE
            HeaderRequest request = HeaderRequest.builder()
                    .headers(headers)
                    .invTransactions(transactionsAll)
                    .invAccountings(accountingsAll)
                    .lotTransactions(lotTransactionsAll)
                    .itemWarehouses(new ArrayList<>(itemWarehouseMap.values()))
                    .itemWarehouseHistories(itemWarehouseHistories)
                    .itemSites(new ArrayList<>(itemSiteMap.values()))
                    .itemSiteHistories(itemSiteHistories)
                    .lotMasters(new ArrayList<>(lotMasterGlobalMap.values()))
                    .lotHistories(lotHistories)
                    .build();

            saveBatchOptionAll(context, request);

            // SYNC GL
            for (InvHeaderDTO header : headers) {
                List<InvAccountingDTO> invAccounts = accountingByHeader.get(header.getCode());

                List<Long> ids = invAccounts.stream().map(InvAccountingDTO::getId).toList();
                List<CoElement> elements = coElementService.getByInvAccountIds(context, ids);

                integrationService.syncErpGL(context, header, invAccounts, elements);
            }

            return Map.of("status", "success", "count", headers.size());

        } catch (Exception e) {
            log.error("processSync error", e);
            return Map.of("status", "error", "message", e.getMessage());
        }
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            List<LotTransactionDTO> lotTransactions,
            Map<String, ItemWarehouseDTO> itemWarehouseMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistories,
            Map<String, ItemSiteDTO> itemSiteMap,
            List<ItemSiteHistoryDTO> itemSiteHistories,
            Map<String, LotMasterDTO> lotMasterMap,
            List<LotHistoryDTO> lotHistories,
            boolean isCompany,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(lotTransactions)) {
            ValidateUtils.handleError(new HashMap<>(), ApplicationConstants.ValidationCode.not_found_data, isThrow);
            return;
        }

        // BUILD MAP (O(n))
        Map<String, List<LotTransactionDTO>> groupByItemSite = new HashMap<>();
        Map<String, LotTransactionDTO> lastTranMap = new HashMap<>();
        Map<String, String> pricingMethodMap = new HashMap<>();
        Map<String, Double> totalAvailableMap = new HashMap<>();

        Map<String, LotTransactionDTO> lotTranMap = new HashMap<>();

        for (LotTransactionDTO tran : lotTransactions) {
            // convert unit
            if (!Objects.equals(tran.getUnitBase(), tran.getUnit()) && tran.getUnitBase() != null) {
                double baseQty = itemExchangeService.convertQuantity(
                        context, tran.getItemId(), tran.getUnit(), tran.getUnitBase(), tran.getQuantity());
                tran.setUnit(tran.getUnitBase());
                tran.setQuantity(baseQty);
            }

            String itemSiteKey = tran.buildKeyItemSite(isCompany, tran);
            groupByItemSite.computeIfAbsent(itemSiteKey, k -> new ArrayList<>()).add(tran);

            lastTranMap.put(itemSiteKey, tran);
            pricingMethodMap.put(itemSiteKey, tran.getPricingMethod());

            // build lot key map
            lotTranMap.put(tran.buildKeyLotTransaction(tran), tran);
        }

        // FLAG
        boolean allowAdjust = Set.of(
                ApplicationConstants.AdjustType.AUDIT.getValue(),
                ApplicationConstants.AdjustType.DIRECT.getValue(),
                ApplicationConstants.AdjustType.INVOICE.getValue()
        ).contains(header.getType());

        boolean increase = ApplicationConstants.Command.INCREASE.name().equals(
                ApplicationConstants.AdjustmentType.fromCode(header.getTransaction())
                        .map(t -> t == ApplicationConstants.AdjustmentType.ADJ_IN
                                ? ApplicationConstants.Command.INCREASE.name()
                                : ApplicationConstants.Command.DECREASE.name())
                        .orElse(StringUtils.EMPTY)
        );

        // PROCESS LOT MASTER (O(n))
        for (LotMasterDTO lot : lotMasterMap.values()) {
            String key = lot.buildKeyLotMaster(lot);
            LotTransactionDTO tran = lotTranMap.get(key);

            if (tran == null) continue;

            LotMasterDTO old = LotMasterDTO.copy(lot);

            double adjustQty = ObjectUtils.defaultIfNull(tran.getQuantity(), 0D);
            double adjustCost = ObjectUtils.defaultIfNull(tran.getUnitCost(), 0D);

            if (adjustCost > 0) {
                lot.setUnitCost(adjustCost);
            }

            double newAvailable = lot.getAvailable() + (increase ? adjustQty : -adjustQty);

            if (newAvailable < 0) {
                ValidateUtils.handleError(new HashMap<>(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity,
                        isThrow);
                continue;
            }

            lot.setAvailable(newAvailable);

            if (newAvailable == 0) {
                lot.setStatus(ApplicationConstants.STATUS_INACTIVE);
            } else if (lot.getStatus() == null) {
                lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
            }

            lot.setTotalAmount(BigDecimal.valueOf(newAvailable * lot.getUnitCost()));

            // history
            lotHistories.add(
                    LotHistoryDTO.buildHistory(lot, old, header, tran,
                            increase ? "INCREASE" : "DECREASE")
            );

            // warehouse
            double adjustQtyWh = allowAdjust ? adjustQty : lot.getAvailable();

            String whKey = lot.buildKeyItemWarehouse(lot);

            ItemWarehouseDTO whDTO = ItemWarehouseDTO.processItemWarehouse(
                    whKey, header, lot, tran, adjustQtyWh,
                    itemWarehouseMap, itemWarehouseHistories, increase
            );

            itemWarehouseMap.put(whKey, whDTO);

            // item site available
            String itemSiteKey = lot.buildKeyItemSite(isCompany, lot);
            totalAvailableMap.merge(itemSiteKey, lot.getAvailable(), Double::sum);
        }

        // PROCESS ITEM SITE
        for (Map.Entry<String, List<LotTransactionDTO>> entry : groupByItemSite.entrySet()) {
            String itemSiteKey = entry.getKey();
            List<LotTransactionDTO> list = entry.getValue();

            ItemSiteDTO itemSiteDTO = processItemSiteForAdjust(
                    context,
                    header,
                    itemSiteKey,
                    itemSiteMap,
                    totalAvailableMap,
                    pricingMethodMap,
                    lastTranMap,
                    list,
                    itemSiteHistories,
                    increase
            );

            itemSiteMap.put(itemSiteKey, itemSiteDTO);
        }
    }

    public static ItemSiteDTO processItemSiteForAdjust(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, LotTransactionDTO> lastTransactionByMap,
            List<LotTransactionDTO> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase
    ) {
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);
        String key = itemKey.toKey();

        // CALC TOTAL
        double totalAdjustAmount = 0D;
        double totalAdjustQty = 0D;

        for (LotTransactionDTO r : transactions) {
            double qty = ObjectUtils.defaultIfNull(r.getQuantity(), 0D);
            double cost = ObjectUtils.defaultIfNull(r.getUnitCost(), 0D);

            if (Set.of(ApplicationConstants.AdjustType.IN.getValue(),
                            ApplicationConstants.AdjustType.AUDIT.getValue())
                    .contains(invHeaderDTO.getType())) {

                if (qty != 0) {
                    totalAdjustAmount += Math.abs(qty) * cost;
                }
            } else {
                totalAdjustAmount += Optional.ofNullable(r.getTotalAmount())
                        .map(BigDecimal::doubleValue)
                        .orElse(0D);
            }

            totalAdjustQty += qty;
        }

        // LOAD / CREATE
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(key);
        Map<String, Object> oldData = new HashMap<>();

        if (itemSiteDTO == null) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());

            itemSiteDTO.setAvailable(totalAvailableByMap.getOrDefault(key, 0D));
            itemSiteDTO.setDescription("AUTO CREATE FROM ADJUST");
        } else {
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);
        }

        // CALC COST
        double oldAvailable = ObjectUtils.defaultIfNull(itemSiteDTO.getAvailable(), 0D);
        double oldAvgCost = ObjectUtils.defaultIfNull(itemSiteDTO.getAverageCost(), 0D);

        double oldAmount = oldAvailable * oldAvgCost;

        double newQty = oldAvailable + (increase ? totalAdjustQty : -totalAdjustQty);
        double newAmount = oldAmount + (increase ? totalAdjustAmount : -totalAdjustAmount);

        double avgCost = newQty == 0 ? 0 :
                BigDecimal.valueOf(newAmount)
                        .divide(BigDecimal.valueOf(newQty), MathContext.DECIMAL128)
                        .doubleValue();

        itemSiteDTO.setAverageCost(avgCost);
        itemSiteDTO.setStandardCost(avgCost);
        itemSiteDTO.setAvailable(newQty);

        // COST METHOD
        LotTransactionDTO lastTran = lastTransactionByMap.get(key);
        String pricingMethod = pricingMethodByMap.get(key);

        if (ObjectUtils.isNotEmpty(lastTran)) {
            if (ObjectUtils.isNotEmpty(lastTran.getUnitCost())) {
                itemSiteDTO.setLastCost(lastTran.getUnitCost());
            }

            if (increase && ApplicationConstants.PricingMethod.SC.name().equals(pricingMethod)) {
                itemSiteDTO.setStandardCost(lastTran.getStandardCost());
            }
        }

        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setAverageCost(0D);
            itemSiteDTO.setStandardCost(0D);
        }

        // HISTORY
        ItemSiteHistoryDTO history = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, itemSiteDTO, oldData);
        history.setQuantity(totalAdjustQty);
        history.setTransactionIds(
                transactions.stream().map(LotTransactionDTO::getInvTransactionId).toList()
        );

        itemSiteHistoryDTOs.add(history);

        return itemSiteDTO;
    }

    private void copyHeader(RequestContext context, InvHeaderDTO header, boolean isKeepCode) {
        String uid = header.getCreateBy();
        if (ObjectUtils.isNotEmpty(uid)) context.setRequester(uid);
        header.setId(SnowflakeId.getInstance().nextId());
        header.setCode(isKeepCode ? header.getCode() : supportService.generateCode(context, ApplicationConstants.EntityType.inv_header, Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), header.getTransType())));
        header.setDocumentNo(supportService.generateCode(context, ApplicationConstants.EntityType.inv_header, "document_no"));
        header.setCurrency(Optional.ofNullable(header.getCurrency()).orElse("VND"));
        header.setExchangeRate(Objects.equals(header.getCurrency(), "VND") ? 1 : header.getExchangeRate());
        header.setNew(true);
        header.setVersion(0L);
        header.setApplication(ApplicationConstants.Application.scm_po_service.getValue());
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(uid);
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(uid);
        header.setStatus(header.isSyncAuto() ? ApplicationConstants.STATUS_APPROVED : ApplicationConstants.STATUS_NEW);
    }

    private void copyTransaction(RequestContext context, InvHeaderDTO header, InvTransactionDTO tran, String refHeaderCode, boolean keepRef) {
        if (!keepRef) {
            tran.setRefId(tran.getId());
            tran.setRefCode(tran.getCode());
        }
        tran.setRefHeaderCode(Optional.ofNullable(refHeaderCode).orElse(header.getCode()));
        tran.setId(SnowflakeId.getInstance().nextId());
        tran.setCode(null);
        tran.setInvHeaderId(header.getId());
        tran.setLocationId(Optional.ofNullable(tran.getLocationId()).orElse(tran.getWarehouseId()));
        tran.setTransDate(header.getTransDate());
        tran.setCreateDate(context.getRequestTime());
        tran.setCreateBy(header.getCreateBy());
        tran.setModifiedDate(context.getRequestTime());
        tran.setUpdateBy(header.getUpdateBy());
        tran.setNew(true);
        tran.setVersion(0L);
        tran.setTotalAmount(
                Optional.ofNullable(tran.getQuantity())
                        .map(BigDecimal::valueOf)
                        .orElse(BigDecimal.ZERO)
                        .multiply(
                                Optional.ofNullable(tran.getUnitCost())
                                        .map(BigDecimal::valueOf)
                                        .orElse(BigDecimal.ZERO)
                        )
        );
    }

    public static boolean isNoCost(Map<String, String> pricingMethodByMap, ItemSiteKey itemKey) {
        return Optional.ofNullable(pricingMethodByMap.get(itemKey.toKey()))
                .map(ApplicationConstants.PricingMethod::fromValue)
                .filter(ApplicationConstants.PricingMethod.NO_COST::equals)
                .isPresent();
    }

    public static ItemSiteKey convertItemKey(String itemSiteKey) {
        String[] parts = StringUtils.splitKey(itemSiteKey, 3);
        String unit = parts[0];
        Long itemId = Long.valueOf(parts[1]);
        Long siteId = Long.valueOf(parts[2]);

        return new ItemSiteKey(unit, itemId, siteId);
    }

    public record ItemSiteKey(
            String unit,
            Long itemId,
            Long siteId
    ) {
        public String toKey() {
            return StringUtils.buildMultiKey(unit, String.valueOf(itemId), String.valueOf(siteId));
        }
    }

    private void saveBatchOptionAll(RequestContext context, HeaderRequest req) {
        Connection conn = null;
        DataSource ds = null;
        try {
            ds = getDataSource(context);
            conn = DataSourceUtils.getConnection(ds);
            conn.setAutoCommit(false);

            // Save InvTransaction
            invTransactionCustomRepo.processSaveAll(conn, context, req.getInvTransactions());

            // Save LotTransaction
            lotTransactionCustomRepo.processSaveAll(conn, context, req.getLotTransactions());

            // Save InvAccounting
            invAccountingCustomRepo.processSaveAll(conn, context, req.getInvAccountings());

            // Save LotMaster
            lotMasterCustomRepo.processSaveAll(conn, context, req.getLotMasters());

            // Save LotHistory
            lotHistoryCustomRepo.processSaveAll(conn, context, req.getLotHistories());

            // Save ItemWarehouse
            itemWarehouseCustomRepo.processSaveAll(conn, context, req.getItemWarehouses());

            // Save ItemWarehouseHistory
            itemWarehouseHistoryCustomRepo.processSaveAll(conn, context, req.getItemWarehouseHistories());

            // Save ItemSite
            itemSiteCustomRepo.processSaveAll(conn, context, req.getItemSites());

            // Save ItemSiteHistory
            itemSiteHistoryCustomRepo.processSaveAll(conn, context, req.getItemSiteHistories());

            // Save Header
            invHeaderCustomRepo.processSaveAll(conn, context, req.getHeaders());

            conn.commit();
        } catch (Exception e) {
            log.error("---> saveBatchOptionAll error", e);
            try {
                if (conn != null) conn.rollback();
            } catch (Exception ex) {
            }
            throw new BusinessException(e.getMessage(), e);
        } finally {
            DataSourceUtils.releaseConnection(conn, ds);
        }
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> SyncInvoiceService.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
    }

}