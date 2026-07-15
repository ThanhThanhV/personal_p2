package com.xdp.inv.event.listener;

import com.xdp.inv.event.handler.PosStatusHandler;
import com.xdp.kafka.handler.Handler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Kafka consumer cho topic erp.pos.status.update.
 * Nhận kết quả xử lý từ các service khác (invoice-service, accounting-service)
 * và cập nhật trạng thái DoHeader tương ứng trong scm-inv-service.
 *
 * Consumer group: scm-inv-service (mỗi message chỉ được xử lý 1 lần bởi service này).
 */
@Service
public class PosStatusListener extends BaseListener {

    @Value("${nspace.sync-handler.topic-sync.pos.status:erp.pos.status.update}")
    private String topic;

    @Override
    protected String getTopic() {
        return topic;
    }

    @Override
    protected Handler<?> createHandler() {
        return new PosStatusHandler();
    }
}
