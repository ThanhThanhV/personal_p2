/**
package com.xdp.inv.observer.event;

import lombok.Getter;
import lombok.Setter;
import org.springframework.context.ApplicationEvent;

import java.util.List;

@Getter
@Setter
public class WarehouseSummaryEvent extends ApplicationEvent {
    Long companyId;
    List<Long> itemWareHouseHistoryIds;

    public WarehouseSummaryEvent(Object source, Long companyId, List<Long> itemWareHouseHistoryIds) {
        super(source);
        this.companyId = companyId;
        this.itemWareHouseHistoryIds = itemWareHouseHistoryIds;
    }
}
*/
