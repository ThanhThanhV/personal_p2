package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.InventoryAgeReportResponse;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Service
@Slf4j
@RequiredArgsConstructor
public class InventoryAgeReportService {

    private final LotMasterRepo lotMasterRepo;
    private final ConfigService configService;

    private static final List<String> AGE_GROUPS = Arrays.asList(
            "Tồn 1 – 30", "Tồn 31 – 60", "Tồn 61 – 90", "Tồn > 90"
    );

    public List<InventoryAgeReportResponse> getInventoryAgeReport(Long companyId) {
        int exScale = configService.getExScale(companyId);
        // 1. Lấy dữ liệu tồn đã phân nhóm (chỉ các nhóm có tồn thực tế)
        List<Object[]> ageDataRows = lotMasterRepo.findInventoryByAgeGroup(companyId);
        List<InventoryAgeReportResponse> result = new ArrayList<>();
        Set<String> presentAgeGroups = new HashSet<>();

        // 2. Chuyển các dòng có dữ liệu thành DTO và ghi nhận nhóm tuổi đã xuất hiện
        for (Object[] row : ageDataRows) {
            // Thứ tự cột: siteId, siteName, warehouseId, warehouseName, itemCode, itemName, ageGroup, totalAvailable
            String siteName = (String) row[1];
            String warehouseName = (String) row[3];
            String itemCode = (String) row[4];
            String itemName = (String) row[5];
            String ageGroup = (String) row[6];
            Double totalAvailable = ((Number) row[7]).doubleValue();

            presentAgeGroups.add(ageGroup);

            InventoryAgeReportResponse dto = new InventoryAgeReportResponse();
            dto.setInventoryAgeGroup(ageGroup);
            dto.setItemCode(itemCode);
            dto.setItemName(itemName);
            dto.setSiteName(siteName);
            dto.setWarehouseName(warehouseName);
            dto.setTotalAvailable(ConfigUtils.scaleDouble(totalAvailable, exScale));
            result.add(dto);
        }

        // 3. Thêm các dòng NULL cho những nhóm tuổi không có dữ liệu (giống với kết quả LEFT JOIN)
        for (String ageGroup : AGE_GROUPS) {
            if (!presentAgeGroups.contains(ageGroup)) {
                InventoryAgeReportResponse dto = new InventoryAgeReportResponse();
                dto.setInventoryAgeGroup(ageGroup);
                dto.setItemCode(null);
                dto.setItemName(null);
                dto.setSiteName(null);
                dto.setWarehouseName(null);
                dto.setTotalAvailable(0.0);
                result.add(dto);
            }
        }

        // 4. Sắp xếp theo số lượng tồn giảm dần (giống ORDER BY của query)
        result.sort((a, b) -> Double.compare(b.getTotalAvailable(), a.getTotalAvailable()));

        return result;
    }
}