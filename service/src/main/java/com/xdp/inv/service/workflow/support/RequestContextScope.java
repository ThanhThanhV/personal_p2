package com.xdp.inv.service.workflow.support;

import com.xdp.lib.dto.RequestContext;

import java.time.Instant;

/**
 * Phạm vi audit cho đoạn xử lý đồng bộ có callback JPA đọc RequestContext.current trên thread hiện tại.
 * <p><b>Khi mở:</b> giữ lại company/requester/requestTime đang có, gắn giá trị của request đang xử lý;
 * requestTime thiếu thì dùng thời điểm hiện tại. Khi close, khôi phục đúng ba giá trị cũ.</p>
 * <p>Finish của Header/Audit mở scope bằng try-with-resources trước transaction và chỉ đóng sau
 * commit/rollback, kể cả log kết quả của Audit. Nhờ vậy dữ liệu audit còn hiệu lực lúc JPA flush cuối transaction, và request
 * tiếp theo trên thread tái sử dụng không bị giữ nhầm context của request trước.</p>
 * <p>Mỗi invocation có scope riêng, hỗ trợ scope lồng nhau. Class không xóa toàn bộ ThreadLocal,
 * không giữ request trên singleton và không tự truyền context sang executor/thread bất đồng bộ.</p>
 * <p>Company ở đây phục vụ audit/điều kiện truy vấn, không thay tenant datasource. HTTP filter của
 * thư viện quản lý tenant; caller Kafka/job phải chuẩn bị tenant trước khi mở transaction/connection.</p>
 */
public final class RequestContextScope implements AutoCloseable {

    private final RequestContext threadContext;
    private final Long previousCompanyId;
    private final String previousRequester;
    private final Instant previousRequestTime;

    private RequestContextScope(RequestContext request) {
        threadContext = RequestContext.current();
        previousCompanyId = threadContext.getCompanyId();
        previousRequester = threadContext.getRequester();
        previousRequestTime = threadContext.getRequestTime();
        threadContext.setCompanyId(request.getCompanyId());
        threadContext.setRequester(request.getRequester());
        threadContext.setRequestTime(request.getRequestTime() != null ? request.getRequestTime() : Instant.now());
    }

    /**
     * Mở scope trên chính thread gọi; caller dùng try-with-resources để luôn khôi phục audit context khi thành công hoặc lỗi.
     */
    public static RequestContextScope open(RequestContext request) {
        return new RequestContextScope(request);
    }

    @Override
    public void close() {
        // Khôi phục đúng context của caller, kể cả khi callback/commit thất bại hoặc scope lồng nhau.
        threadContext.setCompanyId(previousCompanyId);
        threadContext.setRequester(previousRequester);
        threadContext.setRequestTime(previousRequestTime);
    }
}
