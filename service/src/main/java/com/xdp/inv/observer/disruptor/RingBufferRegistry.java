/**
 * MA NGUON CU DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG KHONG CON KHOI TAO HOAC SU DUNG LUONG NAY.
 *
package com.xdp.inv.observer.disruptor;

import com.lmax.disruptor.RingBuffer;
import com.xdp.inv.observer.event.Event;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry để quản lý tất cả các RingBuffer
 * /
@Component
@Slf4j
public class RingBufferRegistry {

    private final Map<String, RingBuffer<? extends Event>> ringBuffers = new ConcurrentHashMap<>();
    private final Map<String, String> eventTypeToRingBufferName = new ConcurrentHashMap<>();

    /**
     * Đăng ký RingBuffer với tên và event type
     * /
    public <T extends Event> void registerRingBuffer(String ringBufferName, String eventType, RingBuffer<T> ringBuffer) {
        ringBuffers.put(ringBufferName, ringBuffer);
        eventTypeToRingBufferName.put(eventType, ringBufferName);
        log.info("Đã đăng ký RingBuffer: name={}, eventType={}", ringBufferName, eventType);
    }

    /**
     * Lấy RingBuffer theo tên
     * /
    @SuppressWarnings("unchecked")
    public <T extends Event> RingBuffer<T> getRingBuffer(String ringBufferName) {
        RingBuffer<? extends Event> ringBuffer = ringBuffers.get(ringBufferName);
        if (ringBuffer == null) {
            throw new IllegalArgumentException("RingBuffer không tồn tại: " + ringBufferName);
        }
        return (RingBuffer<T>) ringBuffer;
    }

    /**
     * Lấy RingBuffer theo event type
     * /
    @SuppressWarnings("unchecked")
    public <T extends Event> RingBuffer<T> getRingBufferByEventType(String eventType) {
        String ringBufferName = eventTypeToRingBufferName.get(eventType);
        if (ringBufferName == null) {
            throw new IllegalArgumentException("Event type không được đăng ký: " + eventType);
        }
        return getRingBuffer(ringBufferName);
    }

    /**
     * Kiểm tra RingBuffer có tồn tại không
     * /
    public boolean hasRingBuffer(String ringBufferName) {
        return ringBuffers.containsKey(ringBufferName);
    }

    /**
     * Kiểm tra event type có được đăng ký không
     * /
    public boolean hasEventType(String eventType) {
        return eventTypeToRingBufferName.containsKey(eventType);
    }

    /**
     * Lấy tất cả tên RingBuffer
     * /
    public java.util.Set<String> getAllRingBufferNames() {
        return ringBuffers.keySet();
    }

    /**
     * Lấy tất cả event types
     * /
    public java.util.Set<String> getAllEventTypes() {
        return eventTypeToRingBufferName.keySet();
    }

    /**
     * Lấy thông tin tất cả RingBuffer
     * /
    public String getAllRingBufferInfo() {
        StringBuilder info = new StringBuilder();
        info.append("=== RingBuffer Registry Info ===\n");

        for (Map.Entry<String, RingBuffer<? extends Event>> entry : ringBuffers.entrySet()) {
            String name = entry.getKey();
            RingBuffer<? extends Event> ringBuffer = entry.getValue();
            String eventType = getEventTypeByRingBufferName(name);

            info.append(String.format("RingBuffer: %s (EventType: %s) - Remaining: %d, Cursor: %d\n",
                    name, eventType, ringBuffer.remainingCapacity(), ringBuffer.getCursor()));
        }

        return info.toString();
    }

    /**
     * Lấy event type theo ring buffer name
     * /
    public String getEventTypeByRingBufferName(String ringBufferName) {
        for (Map.Entry<String, String> entry : eventTypeToRingBufferName.entrySet()) {
            if (entry.getValue().equals(ringBufferName)) {
                return entry.getKey();
            }
        }
        return "UNKNOWN";
    }

    /**
     * Xóa RingBuffer (chỉ dùng cho testing)
     * /
    public void removeRingBuffer(String ringBufferName) {
        RingBuffer<? extends Event> removed = ringBuffers.remove(ringBufferName);
        if (removed != null) {
            // Xóa mapping event type
            eventTypeToRingBufferName.entrySet().removeIf(entry -> entry.getValue().equals(ringBufferName));
            log.info("Đã xóa RingBuffer: {}", ringBufferName);
        }
    }

    /**
     * Clear tất cả (chỉ dùng cho testing)
     * /
    public void clear() {
        ringBuffers.clear();
        eventTypeToRingBufferName.clear();
        log.info("Đã clear tất cả RingBuffer registry");
    }
}
 */
