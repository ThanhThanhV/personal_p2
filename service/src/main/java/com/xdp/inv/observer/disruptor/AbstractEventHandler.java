/**
 * MA NGUON CU DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG KHONG CON KHOI TAO HOAC SU DUNG LUONG NAY.
 *
package com.xdp.inv.observer.disruptor;

import com.xdp.inv.observer.event.Event;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

/**
 * Abstract handler cơ sở cho tất cả các event handlers
 * /
@Slf4j
public abstract class AbstractEventHandler<T extends Event> implements EventHandler<T> {

    @Override
    @Transactional
    public void onEvent(T event, long sequence, boolean endOfBatch) throws Exception {
        try {

            // Validate event trước khi xử lý
            if (!event.isValid()) {
                log.warn("Event không hợp lệ, bỏ qua: eventType={}, sequence={}", event.getEvent(), sequence);
                return;
            }
            StaticContextAccessor.getBean(TenantManager.class).setCurrentTenant(event.getCompanyId().toString());
            log.debug("Bắt đầu xử lý event: eventType={}, sequence={}", event.getEvent(), sequence);
            // Xử lý event cụ thể
            processEvent(event);

            log.debug("Hoàn thành xử lý event: eventType={}, sequence={}", event.getEvent(), sequence);

        } catch (Exception e) {
            log.error("Lỗi khi xử lý event: eventType={}, sequence={}", event.getEvent(), sequence, e);
            handleError(event, sequence, e);
        } finally {
            // Clear event data để tái sử dụng
            event.clear();
        }
    }

    /**
     * Xử lý event cụ thể - override trong các subclass
     * /
    protected abstract void processEvent(T event) throws Exception;

    public abstract String getName();

    public abstract String getEventType();

    public abstract Class<? extends Event> getDataClass();

    /**
     * Xử lý lỗi - có thể override để custom error handling
     * /
    protected void handleError(T event, long sequence, Exception e) {
        // Default error handling - log error và không throw exception
        log.error("Error handling cho event: eventType={}, sequence={}", event.getEvent(), sequence, e);
    }

    /**
     * Lấy tên handler để logging
     * /
    protected String getHandlerName() {
        return this.getClass().getSimpleName();
    }


}
 */
