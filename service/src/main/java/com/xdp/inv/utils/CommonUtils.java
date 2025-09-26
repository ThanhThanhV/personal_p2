package com.xdp.inv.utils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    /**
     * Làm tròn số thập phân với scale và mode mong muốn
     *
     * @param value giá trị cần làm tròn
     * @param scale số chữ số thập phân (vd: 2 = 2 số sau dấu phẩy)
     * @param mode  cách làm tròn (HALF_UP, FLOOR, CEILING...)
     * @return double đã làm tròn
     */
    public static double round(double value, int scale, RoundingMode mode) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0D;
        }
        return BigDecimal.valueOf(value).setScale(scale, mode).doubleValue();
    }

    /**
     * Làm tròn mặc định 2 chữ số thập phân, HALF_UP
     */
    public static double round(double value) {
        return round(value, 2, RoundingMode.HALF_UP);
    }

}
