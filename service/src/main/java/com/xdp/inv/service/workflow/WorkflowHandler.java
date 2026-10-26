package com.xdp.inv.service.workflow;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;

/**
 * Hợp đồng chung cho gửi duyệt, thu hồi và nhận kết quả phê duyệt của chứng từ Inventory.
 * <p>Mỗi nghiệp vụ triển khai trực tiếp hợp đồng này; kiểu T giữ đúng đầu phiếu trả về,
 * không ép Header và Audit sang Object hoặc dùng một factory để chọn lại nghiệp vụ.</p>
 * <p>Hợp đồng chỉ thống nhất đầu vào, không mở transaction, lấy khóa hoặc lưu dữ liệu.
 * Header lấy khóa trước transaction; Audit dùng transaction Spring rồi khóa theo transaction.
 * Các ràng buộc đó do từng handler sở hữu và phải giữ đến commit/rollback.</p>
 * <p>Caller phải gọi bean do Spring quản lý để annotation transaction trên implementation có hiệu lực.
 * Callback riêng như updateAudit ở lại handler Audit, không đưa vào hợp đồng chung.</p>
 * <p>Tenant datasource được chuẩn bị tại biên HTTP/Kafka/job trước transaction; không suy tenant
 * từ company rồi ghi đè trong handler. Audit context của finish dùng RequestContextScope chung.</p>
 *
 * @param <T> kiểu đầu phiếu thuộc nghiệp vụ được xử lý
 */
public interface WorkflowHandler<T> {

    /**
     * Kiểm điều kiện và gửi duyệt, trả về đầu phiếu sau khi chốt trạng thái cuối của lệnh.
     */
    T start(RequestContext context, Long id);

    /**
     * Thu hồi yêu cầu theo trạng thái hiện tại; hoàn tài nguyên trước khi ghi đầu phiếu cuối.
     */
    T cancel(RequestContext context, Integer status, WorkflowRequest request);

    /**
     * Xử lý callback trong khóa/transaction của nghiệp vụ; lỗi phải truyền ra sau rollback hoặc lỗi commit.
     */
    void finish(RequestContext context, Integer status, WorkflowRequest request);
}
