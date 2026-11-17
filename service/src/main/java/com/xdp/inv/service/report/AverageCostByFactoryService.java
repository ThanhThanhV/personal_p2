package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.AverageCostByFactoryResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;

import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
public class AverageCostByFactoryService {

    private final MdInventoryCatalog mdCatalog;

    private final InvHeaderRepo invHeaderRepo;

    final ItemSiteHistoryRepo itemSiteHistoryRepo;
    final ConfigService configService;

    public List<AverageCostByFactoryResponse> generateReport(Long companyId) {
        log.info("Fetching average cost for company: {}", companyId);
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(RequestContext.of(companyId, "system"),
                invHeaderRepo.findLegacyReportDimensions(companyId));
        List<Object[]> rawData = itemSiteHistoryRepo.getItemSiteHistory(companyId);
        return mapToDtoList(rawData, companyId, references);
    }

    private AverageCostByFactoryResponse mapToDto(Object[] row, MdInventoryCatalog.CatalogReferences references) {
        SiteDTO site = row[0] == null ? null : references.getSites().get(((Number) row[0]).longValue());
        WarehouseDTO warehouse = row[1] == null ? null : references.getWarehouses().get(((Number) row[1]).longValue());
        ItemDTO item = row[2] == null ? null : references.getItems().get(((Number) row[2]).longValue());
        return AverageCostByFactoryResponse.builder()
                .siteName(site == null ? null : site.getName())
                .warehouseName(warehouse == null ? null : warehouse.getName())
                .itemCode(item == null ? null : item.getCode())
                .itemName(item == null ? null : item.getName())
                .averageCost(row[3] != null ? ((Number) row[3]).doubleValue() : null)
                .createdDate(row[4] instanceof Instant instant ? instant
                        : row[4] instanceof Timestamp timestamp ? timestamp.toInstant() : null)
                .transactionCode((String) row[5])
                .refCode((String) row[6])
                .refType((String) row[7])
                .build();
    }

    private List<AverageCostByFactoryResponse> mapToDtoList(List<Object[]> rawData, Long cid,
                                                            MdInventoryCatalog.CatalogReferences references) {
        List<AverageCostByFactoryResponse> result = rawData.stream()
                .map(row -> mapToDto(row, references))
                .collect(Collectors.toList());
        int scale = configService.getScale(cid);

        // normalized response
        for(AverageCostByFactoryResponse r : result) {
            r.setAverageCost(ConfigUtils.scaleDouble(r.getAverageCost(), scale));
        }
        result.sort(
                Comparator.comparing(AverageCostByFactoryResponse::getSiteName, Comparator.nullsLast(String::compareTo))
                        .thenComparing(AverageCostByFactoryResponse::getWarehouseName,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(AverageCostByFactoryResponse::getItemName,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(AverageCostByFactoryResponse::getCreatedDate,
                                Comparator.nullsLast(Instant::compareTo)));
        return result;
    }
}
