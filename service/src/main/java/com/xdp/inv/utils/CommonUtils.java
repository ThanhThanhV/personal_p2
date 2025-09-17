package com.xdp.inv.utils;

import com.xdp.inv.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;

@Slf4j
public class CommonUtils {

    @FunctionalInterface
    public interface ThrowingConsumer<T, E extends Exception> {
        void accept(T t) throws E;
    }

    public static <E extends Exception> void saveBatch(
            String label,
            int size,
            ThrowingConsumer<Connection, E> action,
            Connection connection,
            RequestContext context
    ) throws E {
        log.info("---> saveBatch [{}] ---> uid: {}, size: {}", label, context.getRequester(), size);
        action.accept(connection);
    }

}
