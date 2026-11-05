package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
public class CommonUtils {

    /**
     * Phân biệt vị trí thực với alias cấp kho theo contract hiện hữu.
     * Có locationId luôn là vị trí; locationCode bằng warehouseCode chỉ biểu diễn cấp kho.
     * Helper thuần, không resolve master-data hoặc chọn bucket thay caller.
     */
    public static boolean hasWarehouseLocation(Long locationId, String locationCode, String warehouseCode) {
        return locationId != null || (StringUtils.isNotBlank(locationCode)
                && !Objects.equals(locationCode, warehouseCode));
    }

    @Deprecated(forRemoval = true)
    public static String warehouseLabel(WarehouseDTO warehouse) {
        return warehouse == null ? StringUtils.displayOrPlaceholder(null)
                : StringUtils.displayCodeAndName(warehouse.getCode(), warehouse.getName());
    }

    public static String mdWarehouseLabel(WarehouseDTO warehouse) {
        return warehouse == null ? StringUtils.displayOrPlaceholder(null)
                : StringUtils.displayCodeAndName(warehouse.getCode(), warehouse.getName());
    }

    public static String mdLocationLabel(Long locationId, Map<Long, WarehouseLocationDTO> locations) {
        if (locationId == null) {
            return StringUtils.displayOrPlaceholder(null);
        }
        WarehouseLocationDTO location = locations == null ? null : locations.get(locationId);
        return location == null ? "?" : StringUtils.displayCodeAndName(location.getCode(), location.getName());
    }

    /** Chỉ định dạng snapshot đã nạp; không truy vấn từng vị trí khi tạo thông báo lỗi. */
    @Deprecated(forRemoval = true)
    public static String locationLabel(Long locationId, Map<Long, WarehouseLocationDTO> locations) {
        if (locationId == null) {
            return StringUtils.displayOrPlaceholder(null);
        }
        WarehouseLocationDTO location = locations == null ? null : locations.get(locationId);
        return location == null ? "?" : StringUtils.displayCodeAndName(location.getCode(), location.getName());
    }

    public static Set<Long> normalizePositiveIds(Collection<Long> ids) {
        if (ids == null) {
            return Set.of();
        }
        return ids.stream()
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(Collectors.toUnmodifiableSet());
    }

    public static Set<String> normalizeReferenceCodes(Collection<String> codes) {
        if (codes == null) {
            return Set.of();
        }
        return codes.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isEmpty() && !code.equals("#"))
                .collect(Collectors.toUnmodifiableSet());
    }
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

    /**
     * Tự động sinh danh sách số Serial theo định dạng SN-[yyyyMMdd]-[SnowflakeId]
     */
    public static List<String> generateSerials(int qty, SnowflakeId snowflakeId) {
        List<String> serials = new ArrayList<>(qty);
        String dateStr = DateTimeFormatter.ofPattern("yyyyMMdd")
                .withZone(ZoneId.systemDefault())
                .format(Instant.now());
        for (int i = 0; i < qty; i++) {
            serials.add("SN-" + dateStr + "-" + snowflakeId.nextId());
        }
        return serials;
    }

}
