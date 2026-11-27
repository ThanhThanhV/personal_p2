package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.response.InventoryAgeReportResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Deprecated(forRemoval = true)
@Service
@Slf4j
@RequiredArgsConstructor
public class InventoryAgeReportService {

    private final MdInventoryCatalog mdCatalog;

    private final InvHeaderRepo invHeaderRepo;

    private final LotMasterRepo lotMasterRepo;
    private final ConfigService configService;

    private static final List<String> AGE_GROUPS = Arrays.asList(
            "Tồn 1 – 30", "Tồn 31 – 60", "Tồn 61 – 90", "Tồn > 90"
    );

    public List<InventoryAgeReportResponse> getInventoryAgeReport(Long companyId) {
        int exScale = configService.getExScale(companyId);
        // 1. Lấy dữ liệu tồn đã phân nhóm (chỉ các nhóm có tồn thực tế)
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(RequestContext.of(companyId, "system"),
                invHeaderRepo.findLegacyReportDimensions(companyId));
        List<Object[]> ageDataRows = lotMasterRepo.findInventoryByAgeGroup(companyId);
        List<InventoryAgeReportResponse> result = new ArrayList<>();
        Set<String> presentAgeGroups = new HashSet<>();

        // 2. Chuyển các dòng có dữ liệu thành DTO và ghi nhận nhóm tuổi đã xuất hiện
        for (Object[] row : ageDataRows) {
            // SQL chỉ tổng hợp tồn theo ID; mã/tên lấy từ MD và gán sau query.
            SiteDTO site = row[0] == null ? null : references.getSites().get(((Number) row[0]).longValue());
            WarehouseDTO warehouse =
                    row[1] == null ? null : references.getWarehouses().get(((Number) row[1]).longValue());
            ItemDTO item = row[2] == null ? null : references.getItems().get(((Number) row[2]).longValue());
            String siteName = site == null ? null : site.getName();
            String warehouseName = warehouse == null ? null : warehouse.getName();
            String itemCode = item == null ? null : item.getCode();
            String itemName = item == null ? null : item.getName();
            String ageGroup = (String) row[3];
            Double totalAvailable = ((Number) row[4]).doubleValue();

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
