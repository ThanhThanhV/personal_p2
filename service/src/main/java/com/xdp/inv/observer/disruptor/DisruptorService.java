package com.xdp.inv.observer.disruptor;

import com.lmax.disruptor.RingBuffer;
import com.xdp.inv.observer.event.AbstractEvent;
import com.xdp.inv.observer.event.Event;
import com.xdp.lib.utils.MapperUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class DisruptorService {
    
    private final DisruptorFactory disruptorFactory;
    private final RingBufferRegistry registry;
    
    @Autowired
    public DisruptorService(DisruptorFactory disruptorFactory) {
        this.disruptorFactory = disruptorFactory;
        this.registry = disruptorFactory.getRegistry();
    }
    

    /**
     * Publish trực tiếp AbstractEvent object
     */
    public <T extends AbstractEvent> void publishEvent(T event) {
        try {
            String eventType = event.getEvent();
            RingBuffer<T> ringBuffer = disruptorFactory.getRingBufferByEventType(eventType);
            publishEventObjectToRingBuffer(ringBuffer, event, eventType);
        } catch (Exception e) {
            log.error("Lỗi khi publish event object: eventType={}, companyId={}", event.getEvent(), event.getCompanyId(), e);
            throw e;
        }
    }
    
    /**
     * Publish trực tiếp AbstractEvent object bất đồng bộ
     */
    public <T extends AbstractEvent> void publishEventAsync(T event) {
        try {
            publishEvent(event);
        } catch (Exception e) {
            log.error("Lỗi khi publish event object bất đồng bộ: eventType={}, companyId={}", 
                    event.getEvent(), event.getCompanyId(), e);
            // Không throw exception để không ảnh hưởng đến luồng chính
        }
    }
    
    /**
     * Publish trực tiếp AbstractEvent object theo ring buffer name
     */
    public <T extends AbstractEvent> void publishEvent(String ringBufferName, T event) {
        try {
            RingBuffer<T> ringBuffer = disruptorFactory.getRingBuffer(ringBufferName);
            publishEventObjectToRingBuffer(ringBuffer, event, event.getEvent());
        } catch (Exception e) {
            log.error("Lỗi khi publish event object theo ring buffer: ringBufferName={}, eventType={}", 
                    ringBufferName, event.getEvent(), e);
            throw e;
        }
    }
    
    /**
     * Publish trực tiếp AbstractEvent object theo ring buffer name bất đồng bộ
     */
    public <T extends AbstractEvent> void publishEventAsync(String ringBufferName, T event) {
        try {
            publishEvent(ringBufferName, event);
        } catch (Exception e) {
            log.error("Lỗi khi publish event object theo ring buffer bất đồng bộ: ringBufferName={}, eventType={}", 
                    ringBufferName, event.getEvent(), e);
            // Không throw exception để không ảnh hưởng đến luồng chính
        }
    }
    
    // ==================== DIRECT DATA PUBLISHING ====================
    
    /**
     * Publish trực tiếp data object vào ring buffer theo event type
     */
    public <T extends Event> void publishDirectData(String eventType, T data) {
        try {
            RingBuffer<T> ringBuffer = disruptorFactory.getRingBufferByEventType(eventType);
            publishDataToRingBuffer(ringBuffer, data, eventType);
        } catch (Exception e) {
            log.error("Lỗi khi publish data object: eventType={}", eventType, e);
            throw e;
        }
    }
    
    /**
     * Publish trực tiếp data object vào ring buffer theo event type bất đồng bộ
     */
    public <T extends Event> void publishDirectDataAsync(String eventType, T data) {
        try {
            publishDirectData(eventType, data);
        } catch (Exception e) {
            log.error("Lỗi khi publish data object bất đồng bộ: eventType={}", eventType, e);
            // Không throw exception để không ảnh hưởng đến luồng chính
        }
    }
    
    /**
     * Publish trực tiếp data object vào ring buffer theo ring buffer name
     */
    public <T extends Event> void publishDirectDataByName(String ringBufferName, T data) {
        try {
            RingBuffer<T> ringBuffer = disruptorFactory.getRingBuffer(ringBufferName);
            publishDataToRingBuffer(ringBuffer, data, data.getEvent());
        } catch (Exception e) {
            log.error("Lỗi khi publish data object theo ring buffer: ringBufferName={}, eventType={}", 
                    ringBufferName, data.getEvent(), e);
            throw e;
        }
    }
    
    /**
     * Publish trực tiếp data object vào ring buffer theo ring buffer name bất đồng bộ
     */
    public <T extends Event> void publishDirectDataByNameAsync(String ringBufferName, T data) {
        try {
            publishDirectDataByName(ringBufferName, data);
        } catch (Exception e) {
            log.error("Lỗi khi publish data object theo ring buffer bất đồng bộ: ringBufferName={}, eventType={}", 
                    ringBufferName, data.getEvent(), e);
            // Không throw exception để không ảnh hưởng đến luồng chính
        }
    }
    
    /**
     * Publish trực tiếp data object vào ring buffer
     */
    private <T extends Event> void publishDataToRingBuffer(RingBuffer<T> ringBuffer, T data, String eventType) {
        try {
            // Lấy sequence number từ ring buffer
            long sequence = ringBuffer.next();
            
            try {
                // Lấy event data từ ring buffer
                T eventData = ringBuffer.get(sequence);
                
                // Copy trực tiếp data object vào event data
                copyEventData(data, eventData);
                
                log.debug("Đã publish data object vào Disruptor: eventType={}, sequence={}", 
                        eventType, sequence);
                        
            } finally {
                // Publish event
                ringBuffer.publish(sequence);
            }
            
        } catch (Exception e) {
            log.error("Lỗi khi publish data object vào RingBuffer: eventType={}", eventType, e);
            throw e;
        }
    }



    /**
     * Publish trực tiếp AbstractEvent object vào ring buffer
     */
    private <T extends AbstractEvent> void publishEventObjectToRingBuffer(RingBuffer<T> ringBuffer, T event, String eventType) {
        try {
            // Lấy sequence number từ ring buffer
            long sequence = ringBuffer.next();
            
            try {
                // Lấy event data từ ring buffer
                T eventData = ringBuffer.get(sequence);
                // Copy data từ event object vào event data
                copyEventData(event, eventData);
                log.debug("Đã publish event object vào Disruptor: eventType={}, sequence={}, companyId={}",
                        eventType, sequence, event.getCompanyId());
                        
            } finally {
                // Publish event
                ringBuffer.publish(sequence);
            }
            
        } catch (Exception e) {
            log.error("Lỗi khi publish event object vào RingBuffer: eventType={}", eventType, e);
            throw e;
        }
    }

    /**
     * Copy data từ source event vào target event
     */
    private <T extends Event> void copyEventData(T source, T target) {
        target.clear();
        target=MapperUtils.copy(source,target);
        // Validate event sau khi copy
        if (!target.isValid()) {
            log.warn("Event không hợp lệ sau khi copy: eventType={}", target.getEvent());
        }
    }

    // ==================== GENERIC METHODS ====================

    /**
     * Generic method để publish event vào ring buffer theo tên
     */
    private <T extends Event> void publishEvent(String ringBufferName, EventDataSetter<T> setter, String eventType) {
        try {
            RingBuffer<T> ringBuffer = disruptorFactory.getRingBuffer(ringBufferName);
            publishEventToRingBuffer(ringBuffer, setter, eventType);
        } catch (Exception e) {
            log.error("Lỗi khi publish event vào Disruptor: ringBufferName={}, eventType={}", ringBufferName, eventType, e);
            throw e;
        }
    }
    
    /**
     * Generic method để publish event vào ring buffer theo event type
     */
    public <T extends Event> void publishEventByType(String eventType, EventDataSetter<T> setter) {
        try {
            RingBuffer<T> ringBuffer = disruptorFactory.getRingBufferByEventType(eventType);
            publishEventToRingBuffer(ringBuffer, setter, eventType);
        } catch (Exception e) {
            log.error("Lỗi khi publish event vào Disruptor: eventType={}", eventType, e);
            throw e;
        }
    }
    
    /**
     * Generic method để publish event vào ring buffer
     */
    private <T extends Event> void publishEventToRingBuffer(RingBuffer<T> ringBuffer, EventDataSetter<T> setter, String eventType) {
        try {
            // Lấy sequence number từ ring buffer
            long sequence = ringBuffer.next();
            
            try {
                // Lấy event data từ ring buffer
                T eventData = ringBuffer.get(sequence);
                // Set data cho event
                setter.setData(eventData);
                log.debug("Đã publish event vào Disruptor: eventType={}, sequence={}", eventType, sequence);
            } finally {
                // Publish event
                ringBuffer.publish(sequence);
            }
            
        } catch (Exception e) {
            log.error("Lỗi khi publish event vào RingBuffer: eventType={}", eventType, e);
            throw e;
        }
    }
    
    /**
     * Functional interface để set data cho event
     */
    @FunctionalInterface
    public interface EventDataSetter<T extends Event> {
        void setData(T eventData);
    }
    
    // ==================== MONITORING ====================
    
    /**
     * Lấy thông tin tất cả ring buffers
     */
    public String getAllRingBufferInfo() {
        return registry.getAllRingBufferInfo();
    }
    
    /**
     * Lấy thông tin ring buffer cụ thể
     */
    public String getRingBufferInfo(String eventType) {
        try {
            RingBuffer<? extends Event> ringBuffer = disruptorFactory.getRingBufferByEventType(eventType);
            return String.format("%s RingBuffer - Remaining: %d, Cursor: %d", 
                    eventType, ringBuffer.remainingCapacity(), ringBuffer.getCursor());
        } catch (Exception e) {
            return "Unknown event type: " + eventType;
        }
    }
    
    /**
     * Lấy thông tin Disruptor Factory
     */
    public String getDisruptorFactoryInfo() {
        return disruptorFactory.getAllDisruptorInfo();
    }
    
    /**
     * Kiểm tra event type có được đăng ký không
     */
    public boolean hasEventType(String eventType) {
        return registry.hasEventType(eventType);
    }
    
    /**
     * Lấy tất cả event types
     */
    public java.util.Set<String> getAllEventTypes() {
        return registry.getAllEventTypes();
    }
    
    /**
     * Lấy tất cả ring buffer names
     */
    public java.util.Set<String> getAllRingBufferNames() {
        return registry.getAllRingBufferNames();
    }
} 