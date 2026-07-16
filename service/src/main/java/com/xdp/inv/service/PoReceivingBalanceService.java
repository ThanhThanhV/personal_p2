package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.PoReceivingBalance;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.PoReceivingBalanceRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.PoGrInvUsageDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PoReceivingBalanceService {

    final PoReceivingBalanceRepo poReceivingBalanceRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseService itemWarehouseService;
    final ItemExchangeService itemExchangeService;
    final SharedRefUsagePoAPI sharedRefUsagePoAPI;

    final SiteClient siteClient;
    final WarehouseClient warehouseClient;
    final ItemClient itemClient;
    final NamedParameterJdbcTemplate jdbcTemplate;

    @Value("${migrate.po-schema:scm_po_service}")
    String poSchema;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void syncFromGrHeaderCodes(
            RequestContext context,
            Set<String> grHeaderCodes
    ) {
        if (ObjectUtils.isEmpty(grHeaderCodes)) {
            return;
        }

        // Lay snapshot moi nhat tu PO
        List<PoGrInvUsageDTO> usageDTOs = sharedRefUsagePoAPI.getPoGrInvUsages(context, grHeaderCodes);
        processUsageDTOs(context, usageDTOs);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void syncFromPoTransactionIds(RequestContext context, Set<Long> poTransactionIds) {
        if (ObjectUtils.isEmpty(poTransactionIds)) {
            return;
        }

        String sql = """
                SELECT pt.id AS po_transaction_id, ph.code AS po_header_code,
                       pt.item_id AS po_item_id, pt.site_id AS po_site_id,
                       pt.warehouse_id AS po_warehouse_id, pt.unit AS po_unit,
                       pt.quantity AS po_quantity,
                       COALESCE((SELECT SUM(ru.base_quantity) FROM %1$s.ref_usage ru
                                 WHERE ru.company_id = pt.company_id AND ru.source_code = ph.code
                                   AND ru.source_trans_id = pt.id AND ru.source_type = 'PO'
                                   AND ru.target_type = 'GR' AND ru.status = 1), 0) AS gr_quantity,
                       COALESCE((SELECT SUM(gi.base_quantity) FROM %1$s.ref_usage pg
                                 JOIN %1$s.ref_usage gi ON gi.company_id = pg.company_id
                                  AND gi.source_type = 'GR' AND gi.target_type = 'INV-GR'
                                  AND gi.source_code = pg.target_code
                                  AND gi.source_trans_id = pg.target_trans_id AND gi.status = 1
                                 WHERE pg.company_id = pt.company_id AND pg.source_code = ph.code
                                   AND pg.source_trans_id = pt.id AND pg.source_type = 'PO'
                                   AND pg.target_type = 'GR' AND pg.status = 1), 0) AS inv_quantity
                FROM %1$s.po_transaction pt
                JOIN %1$s.po_header ph ON ph.id = pt.header_id
                WHERE pt.company_id = :companyId AND pt.id IN (:poTxIds)
                """.formatted(poSchema);

        List<PoGrInvUsageDTO> usageDTOs = jdbcTemplate.query(sql,
                Map.of("companyId", context.getCompanyId(), "poTxIds", poTransactionIds),
                (rs, rowNum) -> PoGrInvUsageDTO.builder()
                        .poTransactionId(rs.getLong("po_transaction_id"))
                        .poHeaderCode(rs.getString("po_header_code"))
                        .poItemId(rs.getLong("po_item_id"))
                        .poSiteId(rs.getLong("po_site_id"))
                        .poWarehouseId(rs.getLong("po_warehouse_id"))
                        .poUnit(rs.getString("po_unit"))
                        .poQuantity(rs.getBigDecimal("po_quantity"))
                        .grQuantity(rs.getBigDecimal("gr_quantity"))
                        .invQuantity(rs.getBigDecimal("inv_quantity"))
                        .build());
        processUsageDTOs(context, usageDTOs);
    }

    private void processUsageDTOs(RequestContext context, List<PoGrInvUsageDTO> usageDTOs) {
        if (ObjectUtils.isEmpty(usageDTOs)) {
            return;
        }

        Long cid = context.getCompanyId();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> poTransactionIds = new HashSet<>();

        for (PoGrInvUsageDTO dto : usageDTOs) {
            Optional.ofNullable(dto.getPoSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getPoWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(dto.getPoItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getPoTransactionId()).ifPresent(poTransactionIds::add);
        }

        if (ObjectUtils.isEmpty(poTransactionIds)) {
            return;
        }

        // Load du lieu cu
        Map<Long, PoReceivingBalance> oldBalanceMap = loadBalanceMap(cid, poTransactionIds);

        Map<Long, SiteDTO> siteDTOMap = siteClient.getMapByID(context, siteIds);
        Map<Long, WarehouseDTO> warehouseDTOMap = warehouseClient.getMapByID(context, warehouseIds);
        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByID(context, itemIds);

        // Load ton kho
        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByIdsMap(cid, itemIds, warehouseIds, siteIds);

        if (ObjectUtils.isEmpty(itemWarehouseMap)) {
            return;
        }

        List<PoReceivingBalance> balances = new ArrayList<>();
        Map<String, ItemWarehouse> updatedWarehouseMap = new HashMap<>();

        for (PoGrInvUsageDTO dto : usageDTOs) {
            if (dto.getPoTransactionId() == null) {
                continue;
            }

            ItemDTO item = itemDTOMap.get(dto.getPoItemId());
            SiteDTO site = siteDTOMap.get(dto.getPoSiteId());
            WarehouseDTO warehouse = warehouseDTOMap.get(dto.getPoWarehouseId());
            if (ObjectUtils.isEmpty(item) || ObjectUtils.isEmpty(site) || ObjectUtils.isEmpty(warehouse)) {
                continue;
            }

            PoReceivingBalance oldBalance = oldBalanceMap.get(dto.getPoTransactionId());

            // old = quantity da sync lan truoc cua PO transaction
            BigDecimal oldQuantity = oldBalance != null ? MapUtils.safe(oldBalance.getQuantity()) : BigDecimal.ZERO;

            // PO tu PO service la quantity/unit goc => quy doi ve item.unit
            BigDecimal poQuantity = convertPoQuantity(context, dto, item);

            // GR/INV tu PO service da la so da quy doi
            BigDecimal grQuantity = MapUtils.safe((dto.getGrQuantity()));
            BigDecimal invQuantity = MapUtils.safe((dto.getInvQuantity()));

            // So PO con treo kho
            BigDecimal newQuantity = poQuantity.subtract(invQuantity);

            // delta là phan chenh lech cong/tru vao itemWarehouse.quantityPo
            BigDecimal delta = newQuantity.subtract(oldQuantity);

            PoReceivingBalance balance = buildBalance(
                    context, oldBalance, dto, item, site.getId(), warehouse.getId(),
                    poQuantity, grQuantity, invQuantity, newQuantity
            );

            balances.add(balance);

            if (delta.abs().compareTo(ApplicationConstants.EPSILON) > 0) {
                updateWarehouseQuantityPo(
                        item.getUnit(), item.getId(), warehouse.getId(), null, site.getId(),
                        delta,
                        itemWarehouseMap,
                        updatedWarehouseMap
                );
            }
        }

        if (ObjectUtils.isNotEmpty(balances)) {
            poReceivingBalanceRepo.saveAll(balances);
        }

        if (ObjectUtils.isNotEmpty(updatedWarehouseMap)) {
            itemWarehouseRepo.saveAll(updatedWarehouseMap.values());
        }
    }

    private Map<Long, PoReceivingBalance> loadBalanceMap(
            Long cid,
            Set<Long> poTransactionIds
    ) {
        if (ObjectUtils.isEmpty(poTransactionIds)) {
            return Map.of();
        }

        try (Stream<PoReceivingBalance> stream =
                     poReceivingBalanceRepo.findByCompanyIdAndPoTransactionIdIn(cid, poTransactionIds)) {

            return stream.collect(Collectors.toMap(
                    PoReceivingBalance::getPoTransactionId,
                    Function.identity(),
                    (a, b) -> b
            ));
        }
    }

    private PoReceivingBalance buildBalance(
            RequestContext context,
            PoReceivingBalance oldBalance,
            PoGrInvUsageDTO dto,
            ItemDTO item,
            Long siteId,
            Long warehouseId,
            BigDecimal poQuantity,
            BigDecimal grQuantity,
            BigDecimal invQuantity,
            BigDecimal quantity
    ) {
        if (oldBalance == null) {
            return PoReceivingBalance.create(context, dto, item, siteId, warehouseId, poQuantity, grQuantity, invQuantity, quantity);
        }

        oldBalance.update(context, dto, item, siteId, warehouseId, poQuantity, grQuantity, invQuantity, quantity);

        return oldBalance;
    }

    private BigDecimal convertPoQuantity(
            RequestContext context,
            PoGrInvUsageDTO dto,
            ItemDTO item
    ) {
        BigDecimal quantity = MapUtils.safe(dto.getPoQuantity());

        if (quantity.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }

        if (Objects.equals(item.getUnit(), dto.getPoUnit())) {
            return quantity;
        }

        BigDecimal converted = itemExchangeService.convertQuantity(
                context,
                item.getCode(),
                item.getUnit(),
                dto.getPoUnit(),
                quantity
        );

        return MapUtils.safe(converted);
    }

    private void updateWarehouseQuantityPo(
            String unit,
            Long itemId,
            Long warehouseId,
            Long locationId,
            Long siteId,
            BigDecimal delta,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemWarehouse> updatedWarehouseMap
    ) {
        String key = itemWarehouseService.buildItemWarehouseKey(
                unit, itemId, siteId, warehouseId, locationId
        );

        ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);
        if (ObjectUtils.isEmpty(itemWarehouse)) {
            return;
        }

        itemWarehouse.setQuantityPo(MapUtils.safe(itemWarehouse.getQuantityPo()).add(delta));
        updatedWarehouseMap.put(key, itemWarehouse);
    }

}
