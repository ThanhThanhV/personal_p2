package com.xdp.inv.observer.event;

import lombok.Data;

/**
 * Abstract class cơ sở cho tất cả các loại event data
 */
@Data
public abstract class AbstractEvent implements Event {

    protected Long companyId;
    @Override
    public abstract String getEvent();

    @Override
    public abstract void clear();

    @Override
    public abstract boolean isValid();

}
