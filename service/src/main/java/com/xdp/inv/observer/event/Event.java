package com.xdp.inv.observer.event;

/**
 * Interface cơ sở cho tất cả các loại event data trong Disruptor
 */
public interface Event {

    /**
     * Lấy loại event
     */
    String getEvent();

    Long getCompanyId();

    /**
     * Clear dữ liệu để tái sử dụng object
     */
    void clear();

    /**
     * Validate dữ liệu event
     */
    boolean isValid();

}
