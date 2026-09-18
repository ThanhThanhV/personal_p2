/**
 * MA NGUON CU DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG KHONG CON KHOI TAO HOAC SU DUNG LUONG NAY.
 *
package com.xdp.inv.observer.disruptor;

import com.xdp.inv.observer.event.Event;

/**
 * Interface cho tất cả event handlers
 * Định nghĩa các method cần thiết để khởi tạo Disruptor
 * /
public interface EventHandler<T extends Event> extends com.lmax.disruptor.EventHandler<T> {

    /**
     * Lấy tên của handler (sẽ được dùng làm ring buffer name)
     * /
    String getName();

    /**
     * Lấy event type mà handler này xử lý
     * /
    String getEventType();

    /**
     * Lấy class của event data mà handler này xử lý
     * /
    Class<? extends Event> getDataClass();
}
 */
