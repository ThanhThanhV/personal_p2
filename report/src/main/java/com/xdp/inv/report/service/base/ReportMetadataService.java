package com.xdp.inv.report.service.base;

import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ReportMetadataService {

    final UnitSharedService unitSharedService;

    @Cacheable(
            value = "reportUnitNames",
            key = "#companyId",
            unless = "#result == null || #result.isEmpty()"
    )
    public Map<String, String> getUnitNames(Long companyId) {
        try {
            return unitSharedService.getAllUnitInfoByCompany(companyId, "all", 1).stream()
                    .collect(Collectors.toMap(
                            UnitInfo::getCode,
                            UnitInfo::getName,
                            (left, right) -> left
                    ));
        } catch (Exception exception) {
            log.warn("Cannot load unit names for report, companyId={}", companyId, exception);
            return Collections.emptyMap();
        }
    }
}
