package com.xdp.scm_inv.sdk.dto.pos;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * Spring ApplicationEvent nội bộ để cập nhật trạng thái DoHeader sau khi transaction hoàn thành.
 * <p>
 * Publish bởi: PosInvService (warehouse flow)
 * Nhận bởi: PosStatusUpdateService.handleStatusEvent() (@TransactionalEventListener AFTER_COMPLETION)
 * <p>
 * Dùng event thay vì gọi trực tiếp để đảm bảo update chạy SAU khi TX cha commit/rollback,
 * không bị rollback theo TX cha, không tốn thêm connection pool.
 */
@Getter
public class PosStatusEvent extends ApplicationEvent {

    private final Long companyId;
    private final String billId;
    private final DoField field;
    private final String status;
    private final String errorMessage;

    public PosStatusEvent(Object source, Long companyId, String billId, DoField field, String status, String errorMessage) {
        super(source);
        this.companyId = companyId;
        this.billId = billId;
        this.field = field;
        this.status = status;
        this.errorMessage = errorMessage;
    }
}
