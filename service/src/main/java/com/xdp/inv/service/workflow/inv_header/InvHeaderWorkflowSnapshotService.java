package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Chốt bản cấu hình WMS mà chứng từ sẽ dùng xuyên suốt từ gửi duyệt đến thực thi.
 * <p><b>Thứ tự nguồn:</b> loại marker snapshot đầu vào do payload có thể mang theo; ưu tiên cấu hình
 * của chứng từ gốc khi đảo, sau đó của request WMS nguồn. Chỉ lấy cấu hình mới khi phiếu thực sự
 * thuộc WMS hoặc được khai báo local WMS theo cơ chế hiện hữu.</p>
 * <p>Phiếu Core trực tiếp không được tự gắn snapshot WMS: marker sai có thể khiến approval chọn
 * nhánh giữ/nhả WMS và bỏ calculation Core. Snapshot và phiên bản thuộc quyền quản lý của server.</p>
 * <p>freeze có đọc nguồn/cấu hình nhưng chỉ sửa data của header trong RAM. Đây là snapshot cấu hình
 * trên phiếu, không tạo bảng dữ liệu mới và không gọi save; SubmissionService ghi cùng PENDING ở cuối.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderWorkflowSnapshotService {

    private final InvHeaderRepo repo;
    private final WmsRequestHeaderRepo wmsRequestHeaderRepo;
    private final ObjectProvider<WmsConfigService> wmsConfigService;

    /**
     * Kế thừa/chốt cấu hình và phiên bản trong header.data; caller sẽ lưu chung với trạng thái PENDING.
     */
    public void freeze(RequestContext context, InvHeader invHeader) {
        // Đóng băng cấu hình WMS theo nguồn để các bước duyệt/execution không đổi chính sách giữa chừng.
        Map<String, Object> snapshotSourceData = invHeader.getData() != null
                ? new LinkedHashMap<>(invHeader.getData())
                : new LinkedHashMap<>();
        // Snapshot do server quản lý; không tin marker cấu hình gửi từ payload tạo/sửa.
        snapshotSourceData.remove(WmsConfigService.SNAPSHOT_KEY);
        snapshotSourceData.remove(WmsConfigService.SNAPSHOT_VERSION_KEY);
        WmsRequestHeader sourceRequest = invHeader.isWmsRequestSource()
                && !StringUtils.isBlank(invHeader.getRefCode())
                ? wmsRequestHeaderRepo.findByCompanyIdAndCode(
                context.getCompanyId(),
                invHeader.getRefCode()
        ).orElse(null)
                : null;
        InvHeader sourceDocument = ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equals(invHeader.getRefType())
                && !StringUtils.isBlank(invHeader.getRefCode())
                ? repo.findByCompanyIdAndCode(
                context.getCompanyId(),
                invHeader.getRefCode()
        ).orElse(null)
                : null;
        if (sourceDocument != null
                && sourceDocument.getData() != null
                && sourceDocument.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)) {
            snapshotSourceData.put(
                    WmsConfigService.SNAPSHOT_KEY,
                    sourceDocument.getData().get(WmsConfigService.SNAPSHOT_KEY)
            );
            snapshotSourceData.put(
                    WmsConfigService.SNAPSHOT_VERSION_KEY,
                    sourceDocument.getData().get(WmsConfigService.SNAPSHOT_VERSION_KEY)
            );
            invHeader.setData(snapshotSourceData);
        } else if (sourceRequest != null
                && sourceRequest.getWmsConfigData() != null
                && sourceRequest.getWmsConfigData().containsKey(WmsConfigService.SNAPSHOT_KEY)) {
            Object inheritedSnapshot = sourceRequest.getWmsConfigData()
                    .get(WmsConfigService.SNAPSHOT_KEY);
            snapshotSourceData.put(WmsConfigService.SNAPSHOT_KEY, inheritedSnapshot);
            snapshotSourceData.put(
                    WmsConfigService.SNAPSHOT_VERSION_KEY,
                    sourceRequest.getWmsConfigVersion()
            );
            invHeader.setData(snapshotSourceData);
        } else if (!isWmsManagedDocument(invHeader, snapshotSourceData)) {
            // Chứng từ trực tiếp không có nguồn WMS không được tự ghi snapshot cấu hình.
            // Nếu ghi snapshot ở đây, các bước approve sau đó có thể hiểu nhầm là luồng
            // giữ/nhả của WMS và bỏ qua calculation Inventory Core.
            invHeader.setData(snapshotSourceData);
        } else {
            invHeader.setData(wmsConfigService.getObject().snapshot(
                    context,
                    snapshotSourceData,
                    invHeader.getDocumentDate()
            ));
        }

    }

    private boolean isWmsManagedDocument(
            InvHeader header,
            Map<String, Object> data
    ) {
        if (header == null) {
            return false;
        }
        if (header.isWmsRequestSource()) {
            return true;
        }
        Object mode = data != null
                ? data.get(WmsGiExecutionPolicyService.EXECUTION_MODE_KEY)
                : null;
        return mode != null
                && WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS.name()
                .equalsIgnoreCase(mode.toString().trim());
    }
}
