/**
 * MA NGUON CU DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG KHONG CON KHOI TAO HOAC SU DUNG LUONG NAY.
 *
package com.xdp.inv.observer.disruptor;

import com.lmax.disruptor.EventHandler;
import com.lmax.disruptor.RingBuffer;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.util.DaemonThreadFactory;
import com.xdp.inv.observer.event.Event;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Factory để tạo và quản lý Disruptors
 * /
@Component
@Slf4j
public class DisruptorFactory {

    private final RingBufferRegistry registry;
    private final Map<String, Disruptor<? extends Event>> disruptors = new ConcurrentHashMap<>();

    @Autowired
    public DisruptorFactory(RingBufferRegistry registry) {
        this.registry = registry;
    }

    /**
     * Tạo Disruptor với cấu hình cơ bản
     * /
    public <T extends Event> Disruptor<T> createDisruptor(
            String ringBufferName,
            String eventType,
            Class<T> eventClass,
            int bufferSize,
            int threadPoolSize,
            EventHandler<T>... handlers) {

        log.info("Tạo Disruptor: name={}, eventType={}, bufferSize={}, threadPoolSize={}",
                ringBufferName, eventType, bufferSize, threadPoolSize);

        // Tạo Disruptor
        Disruptor<T> disruptor = new Disruptor<>(
                () -> {
                    try {
                        return eventClass.getDeclaredConstructor().newInstance();
                    } catch (Exception e) {
                        throw new RuntimeException("Không thể tạo instance của " + eventClass.getSimpleName(), e);
                    }
                },
                bufferSize,
                DaemonThreadFactory.INSTANCE
        );

        // Đăng ký handlers
        if (handlers.length > 0) {
            disruptor.handleEventsWith(handlers);
        }
        disruptor.setDefaultExceptionHandler(new DisruptorExceptionHandler<T>());

        // Khởi động Disruptor
        disruptor.start();

        // Lấy RingBuffer và đăng ký vào registry
        RingBuffer<T> ringBuffer = disruptor.getRingBuffer();
        registry.registerRingBuffer(ringBufferName, eventType, ringBuffer);

        // Lưu Disruptor
        disruptors.put(ringBufferName, disruptor);

        log.info("Đã tạo và khởi động Disruptor thành công: name={}, eventType={}", ringBufferName, eventType);

        return disruptor;
    }

    /**
     * Tạo Disruptor với cấu hình mặc định
     * /
    public <T extends Event> Disruptor<T> createDisruptor(
            String ringBufferName,
            String eventType,
            Class<T> eventClass,
            EventHandler<T>... handlers) {

        return createDisruptor(ringBufferName, eventType, eventClass, 1024, 4, handlers);
    }

    /**
     * Lấy Disruptor theo tên
     * /
    @SuppressWarnings("unchecked")
    public <T extends Event> Disruptor<T> getDisruptor(String ringBufferName) {
        Disruptor<? extends Event> disruptor = disruptors.get(ringBufferName);
        if (disruptor == null) {
            throw new IllegalArgumentException("Disruptor không tồn tại: " + ringBufferName);
        }
        return (Disruptor<T>) disruptor;
    }

    /**
     * Lấy RingBuffer theo tên
     * /
    public <T extends Event> RingBuffer<T> getRingBuffer(String ringBufferName) {
        return registry.getRingBuffer(ringBufferName);
    }

    /**
     * Lấy RingBuffer theo event type
     * /
    public <T extends Event> RingBuffer<T> getRingBufferByEventType(String eventType) {
        return registry.getRingBufferByEventType(eventType);
    }

    /**
     * Kiểm tra Disruptor có tồn tại không
     * /
    public boolean hasDisruptor(String ringBufferName) {
        return disruptors.containsKey(ringBufferName);
    }

    /**
     * Lấy tất cả tên Disruptor
     * /
    public java.util.Set<String> getAllDisruptorNames() {
        return disruptors.keySet();
    }

    /**
     * Shutdown Disruptor
     * /
    public void shutdownDisruptor(String ringBufferName) {
        Disruptor<? extends Event> disruptor = disruptors.get(ringBufferName);
        if (disruptor != null) {
            disruptor.shutdown();
            disruptors.remove(ringBufferName);
            registry.removeRingBuffer(ringBufferName);
            log.info("Đã shutdown Disruptor: {}", ringBufferName);
        }
    }

    /**
     * Shutdown tất cả Disruptors
     * /
    public void shutdownAll() {
        for (String name : disruptors.keySet()) {
            shutdownDisruptor(name);
        }
        log.info("Đã shutdown tất cả Disruptors");
    }

    /**
     * Lấy thông tin tất cả Disruptors
     * /
    public String getAllDisruptorInfo() {
        StringBuilder info = new StringBuilder();
        info.append("=== Disruptor Factory Info ===\n");
        info.append("Total Disruptors: ").append(disruptors.size()).append("\n");

        for (String name : disruptors.keySet()) {
            Disruptor<? extends Event> disruptor = disruptors.get(name);
            RingBuffer<? extends Event> ringBuffer = disruptor.getRingBuffer();
            String eventType = registry.getEventTypeByRingBufferName(name);

            info.append(String.format("Disruptor: %s (EventType: %s) - BufferSize: %d, Remaining: %d, Cursor: %d\n",
                    name, eventType, ringBuffer.getBufferSize(), ringBuffer.remainingCapacity(), ringBuffer.getCursor()));
        }

        return info.toString();
    }

    /**
     * Lấy Registry
     * /
    public RingBufferRegistry getRegistry() {
        return registry;
    }
}
 */
