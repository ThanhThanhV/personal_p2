package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.AverageCostByFactoryResponse;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AverageCostByFactoryService {

    final ItemSiteHistoryRepo itemSiteHistoryRepo;

    public List<AverageCostByFactoryResponse> generateReport(Long companyId) {
        log.info("Fetching average cost for company: {}", companyId);
        List<Object[]> rawData = itemSiteHistoryRepo.getItemSiteHistory(companyId);
        return mapToDtoList(rawData);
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

    private List<AverageCostByFactoryResponse> mapToDtoList(List<Object[]> rawData) {
        return rawData.stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());
    }
}
