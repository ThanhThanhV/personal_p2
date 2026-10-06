package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.AverageCostByFactoryResponse;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
public class AverageCostByFactoryService {

    final ItemSiteHistoryRepo itemSiteHistoryRepo;
    final ConfigService configService;

    public List<AverageCostByFactoryResponse> generateReport(Long companyId) {
        log.info("Fetching average cost for company: {}", companyId);
        List<Object[]> rawData = itemSiteHistoryRepo.getItemSiteHistory(companyId);
        return mapToDtoList(rawData, companyId);
    }

    private AverageCostByFactoryResponse mapToDto(Object[] row) {
        return AverageCostByFactoryResponse.builder()
                .siteName((String) row[0])
                .warehouseName((String) row[1])
                .itemCode((String) row[2])
                .itemName((String) row[3])
                .averageCost(row[4] != null ? ((Number) row[4]).doubleValue() : null)
                .createdDate(row[5] != null ? (java.time.Instant) row[5] : null)
                .transactionCode((String) row[6])
                .refCode((String) row[7])
                .refType((String) row[8])
                .build();
    }

    private List<AverageCostByFactoryResponse> mapToDtoList(List<Object[]> rawData, Long cid) {
        List<AverageCostByFactoryResponse> result = rawData.stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
        int scale = configService.getScale(cid);

        // normalized response
        for(AverageCostByFactoryResponse r : result) {
            r.setAverageCost(ConfigUtils.scaleDouble(r.getAverageCost(), scale));
        }
        return result;
    }
}
