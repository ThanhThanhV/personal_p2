package com.xdp.inv.observer.event;

import com.xdp.inv.model.Item;
import lombok.Getter;
import lombok.Setter;
import org.springframework.context.ApplicationEvent;

@Getter
@Setter
@Deprecated(forRemoval = true)
public class ItemChangeEvent extends ApplicationEvent {

    private Item item;


    public ItemChangeEvent(Object source, Item item) {
        super(source);
        this.item = item;
    }
}
