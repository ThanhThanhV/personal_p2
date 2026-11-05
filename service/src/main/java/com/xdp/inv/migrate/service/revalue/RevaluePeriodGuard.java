package com.xdp.inv.migrate.service.revalue;

import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Kiểm kỳ bằng contract batch; không gọi MD theo từng phiếu hoặc từng movement. */
@Service
@RequiredArgsConstructor
public class RevaluePeriodGuard {

    private final ExecuteErpMdService masterData;

    void validate(RequestContext context, List<Instant> dates) {
        // Đọc ALL riêng để kết quả INV không override mất kỳ ALL đã đóng trong helper legacy.
        Map<String, CheckPeriodDTO> all;
        Map<String, CheckPeriodDTO> inventory;
        try {
            all = masterData.getCheckPeriodByMap(context, "ALL", dates);
            inventory = masterData.getCheckPeriodByMap(context, "INV", dates);
        } catch (RuntimeException failure) {
            throw RevalueRows.error("PERIOD_SOURCE_UNAVAILABLE", "master_data", null,
                    "Không xác nhận được kỳ ALL/INV từ Master Data. Chưa ghi dữ liệu; kiểm tra kết nối/quyền MD rồi check lại.",
                    failure);
        }
        List<String> formatted = DateUtils.formatDates(dates);
        for (String date : formatted) {
            if (all == null || inventory == null || all.get(date) == null || inventory.get(date) == null
                    || !all.get(date).isOpen() || !inventory.get(date).isOpen()) {
                throw RevalueRows.error("PERIOD_CLOSED", "inv_header", null,
                        "Ngày " + date + " chưa được MD xác nhận mở kỳ ALL và INV. "
                                + "Không được sửa ngầm kỳ đã chốt; đối soát kỳ rồi chạy check lại.");
            }
        }
    }
}
