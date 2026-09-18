/**
 * MA NGUON CU DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG KHONG CON KHOI TAO HOAC SU DUNG LUONG NAY.
 *
package com.xdp.inv.observer.disruptor;

import com.xdp.inv.observer.event.Event;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@Slf4j
public class DisruptorConfig {

    @Value("${taskcenter.metric.disruptor.buffer-size:1024}")
    private int metricBufferSize;

    @Value("${taskcenter.metric.disruptor.thread-pool-size:4}")
    private int metricThreadPoolSize;

    @Value("${taskcenter.notification.disruptor.buffer-size:512}")
    private int notificationBufferSize;

    @Value("${taskcenter.notification.disruptor.thread-pool-size:2}")
    private int notificationThreadPoolSize;

    @Value("${taskcenter.activity.disruptor.buffer-size:256}")
    private int activityBufferSize;

    @Value("${taskcenter.activity.disruptor.thread-pool-size:1}")
    private int activityThreadPoolSize;

    @Autowired
    private DisruptorFactory disruptorFactory;

    @Autowired
    private List<EventHandler> eventHandlers;

    @PostConstruct
    public void initializeDisruptors() {
        log.info("Khởi tạo Disruptors từ event handlers...");

        // Khởi tạo Disruptor cho từng event handler
        eventHandlers.forEach(eventHandler -> {
            try {
                createDisruptor(eventHandler);
                log.info("Đã khởi tạo Disruptor thành công cho handler: {}", eventHandler.getName());
            } catch (Exception e) {
                log.error("Lỗi khi khởi tạo Disruptor cho handler: {}", eventHandler.getName(), e);
            }
        });
        log.info("Đã khởi tạo tất cả Disruptors thành công. Tổng số: {}", eventHandlers.size());
    }

    /**
     * Tạo Disruptor cho một event handler
     * /
    private void createDisruptor(EventHandler eventHandler) {
        String ringBufferName = eventHandler.getName();
        String eventType = eventHandler.getEventType();
        Class<?> eventClass = eventHandler.getDataClass();

        log.info("Khởi tạo Disruptor: name={}, eventType={}, eventClass={}",ringBufferName, eventType, eventClass.getSimpleName());
        // Lấy cấu hình buffer size và thread pool size dựa trên event type
        int bufferSize = getBufferSizeForEventType(eventType);
        int threadPoolSize = getThreadPoolSizeForEventType(eventType);
        // Tạo Disruptor với generic type casting
        createDisruptorWithHandler(ringBufferName, eventType, eventClass, bufferSize, threadPoolSize, eventHandler);
    }

    /**
     * Helper method để tạo Disruptor với generic type casting
     * /
    @SuppressWarnings("unchecked")
    private <T extends Event> void createDisruptorWithHandler(String ringBufferName, String eventType,
                                                              Class<?> eventClass, int bufferSize,
                                                              int threadPoolSize, EventHandler eventHandler) {
        try {
            Class<T> typedEventClass = (Class<T>) eventClass;
            com.lmax.disruptor.EventHandler<T> typedHandler = (com.lmax.disruptor.EventHandler<T>) eventHandler;

            disruptorFactory.createDisruptor(
                    ringBufferName,
                    eventType,
                    typedEventClass,
                    bufferSize,
                    threadPoolSize,
                    typedHandler
            );
        } catch (ClassCastException e) {
            log.error("Lỗi casting type cho handler: {}", eventHandler.getClass().getName(), e);
        }
    }

    /**
     * Lấy buffer size cho event type
     * /
    private int getBufferSizeForEventType(String eventType) {
        switch (eventType.toUpperCase()) {
            case "METRIC_SUMMARY":
                return metricBufferSize;
            case "TASK_NOTIFICATION":
                return notificationBufferSize;
            case "USER_ACTIVITY":
                return activityBufferSize;
            default:
                return metricBufferSize; // default
        }
    }

    /**
     * Lấy thread pool size cho event type
     * /
    private int getThreadPoolSizeForEventType(String eventType) {
        switch (eventType.toUpperCase()) {
            case "METRIC_SUMMARY":
                return metricThreadPoolSize;
            case "TASK_NOTIFICATION":
                return notificationThreadPoolSize;
            case "USER_ACTIVITY":
                return activityThreadPoolSize;
            default:
                return metricThreadPoolSize; // default
        }
    }


}
 */
