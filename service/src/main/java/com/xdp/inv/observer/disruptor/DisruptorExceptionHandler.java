/**
 * MA NGUON CU DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG KHONG CON KHOI TAO HOAC SU DUNG LUONG NAY.
 *
package com.xdp.inv.observer.disruptor;

import com.lmax.disruptor.ExceptionHandler;
import com.xdp.inv.observer.event.Event;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class DisruptorExceptionHandler<T extends Event> implements ExceptionHandler<T> {


    @Override
    public void handleEventException(Throwable ex, long sequence, Event event) {
        log.error("exception event {}", event.getEvent(), ex);
    }

    @Override
    public void handleOnStartException(Throwable ex) {
        log.error("exception on start", ex);
    }

    @Override
    public void handleOnShutdownException(Throwable ex) {
        log.error("exception on shutdown", ex);
    }
}
 */
