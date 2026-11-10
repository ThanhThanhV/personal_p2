package com.xdp.inv.service.stock;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.function.Function;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** SDK double cho các SQL test opt-in; dữ liệu fixture đóng vai response MD, không gọi dịch vụ ngoài. */
public final class StockCatalogTestFixture {

    private StockCatalogTestFixture() {
    }

    public static MdInventoryCatalog emptyCatalog() {
        return new MdInventoryCatalog(mock(CategorySharedService.class), mock(ItemSharedService.class),
                mock(SiteSharedService.class), mock(WarehouseSharedService.class),
                mock(WarehouseLocationSharedService.class));
    }

    /** Chỉ fixture PostgreSQL riêng: các bảng seed mô phỏng response SDK, không phải nguồn đọc của code migrate. */
    public static MdInventoryCatalog migrationCatalog(NamedParameterJdbcTemplate jdbc) {
        CategorySharedService categories = mock(CategorySharedService.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        when(items.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(
                migrationRows(jdbc, call.getArgument(0), call.getArgument(2), "item", "id", ItemDTO.class),
                ItemDTO::getId));
        when(items.findMapByCodes(anyLong(), anyString(), anySet(), eq(true))).thenAnswer(call -> {
            Set<String> codes = call.getArgument(2);
            Set<String> normalized = codes.stream().map(code -> code.toUpperCase(Locale.ROOT))
                    .collect(Collectors.toSet());
            return index(migrationRows(jdbc, call.getArgument(0), normalized, "item", "UPPER(code)", ItemDTO.class),
                    ItemDTO::getCode);
        });
        when(categories.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(
                migrationRows(jdbc, call.getArgument(0), call.getArgument(2), "category", "id", CategoryDetailsDTO.class),
                CategoryDetailsDTO::getId));
        when(items.findExchangeMapByItemIds(anyLong(), anyString(), anySet())).thenAnswer(call -> {
            List<ItemExchangeDTO> rows = migrationRows(jdbc, call.getArgument(0), call.getArgument(2),
                    "item_exchange", "item_id", ItemExchangeDTO.class);
            Map<Long, List<ItemExchangeDTO>> result = new LinkedHashMap<>();
            for (ItemExchangeDTO row : rows) {
                result.computeIfAbsent(row.getItemId(), ignored -> new ArrayList<>()).add(row);
            }
            return result;
        });
        when(sites.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(
                migrationRows(jdbc, call.getArgument(0), call.getArgument(2), "site", "id", SiteDTO.class),
                SiteDTO::getId));
        when(warehouses.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(
                migrationRows(jdbc, call.getArgument(0), call.getArgument(2), "warehouse", "id", WarehouseDTO.class),
                WarehouseDTO::getId));
        when(locations.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(
                migrationRows(jdbc, call.getArgument(0), call.getArgument(2), "warehouse_location", "id",
                        WarehouseLocationDTO.class), WarehouseLocationDTO::getId));
        return new MdInventoryCatalog(categories, items, sites, warehouses, locations);
    }

    private static <T> List<T> migrationRows(NamedParameterJdbcTemplate jdbc, Long companyId, Set<?> ids,
            String table, String key, Class<T> type) {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        List<String> payloads = jdbc.queryForList("SELECT to_jsonb(source)::text FROM scm_inv_service."
                + table + " source WHERE company_id=:companyId AND " + key + " IN (:ids)",
                Map.of("companyId", companyId, "ids", ids), String.class);
        List<T> result = new ArrayList<>();
        for (String payload : payloads) {
            try {
                T row = mapper.readValue(payload, type);
                if (row instanceof CategoryDetailsDTO category) {
                    category.setInfo(mapper.readValue(payload, CategoryInfoDTO.class));
                }
                result.add(row);
            } catch (JsonProcessingException failure) {
                throw new IllegalStateException("Không đọc được dữ liệu SDK MD của fixture.", failure);
            }
        }
        return result;
    }

    public static MdInventoryCatalog catalog(NamedParameterJdbcTemplate jdbc, String schema) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalArgumentException("Invalid fixture schema");
        }
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        when(items.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(jdbc.query(
                "SELECT id, code, name, unit, stock FROM " + schema + ".item WHERE company_id = :companyId AND id IN (:ids)",
                Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)),
                (row, number) -> ItemDTO.builder().id(row.getLong("id")).code(row.getString("code"))
                        .name(row.getString("name")).unit(row.getString("unit"))
                        .stock((Boolean) row.getObject("stock")).build()), ItemDTO::getId));
        when(items.findExchangeMapByItemIds(anyLong(), anyString(), anySet())).thenAnswer(call -> {
            List<ItemExchangeDTO> rules = jdbc.query("SELECT * FROM " + schema + ".item_exchange"
                            + " WHERE company_id = :companyId AND item_id IN (:ids)",
                    Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)), (row, number) ->
                            ItemExchangeDTO.builder().id(row.getLong("id")).itemId(row.getLong("item_id"))
                                    .fromUnit(row.getString("from_unit")).toUnit(row.getString("to_unit"))
                                    .rate(row.getBigDecimal("rate")).status((Integer) row.getObject("status"))
                                    .modifiedDate(row.getTimestamp("modified_date") == null ? null
                                            : row.getTimestamp("modified_date").toInstant()).build());
            Map<Long, List<ItemExchangeDTO>> result = new LinkedHashMap<>();
            for (ItemExchangeDTO rule : rules) {
                result.computeIfAbsent(rule.getItemId(), ignored -> new ArrayList<>()).add(rule);
            }
            return result;
        });
        when(sites.list(anyLong(), anyString(), any())).thenAnswer(call -> jdbc.query(
                "SELECT id, code FROM " + schema + ".site WHERE company_id = :companyId",
                Map.of("companyId", call.getArgument(0)),
                (row, number) -> SiteDTO.builder().id(row.getLong("id")).code(row.getString("code")).build()));
        when(sites.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(jdbc.query(
                "SELECT id, code FROM " + schema + ".site WHERE company_id = :companyId AND id IN (:ids)",
                Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)),
                (row, number) -> SiteDTO.builder().id(row.getLong("id")).code(row.getString("code")).build()), SiteDTO::getId));
        when(warehouses.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(jdbc.query(
                "SELECT id, code FROM " + schema + ".warehouse WHERE company_id = :companyId AND id IN (:ids)",
                Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)),
                (row, number) -> WarehouseDTO.builder().id(row.getLong("id")).code(row.getString("code")).build()), WarehouseDTO::getId));
        when(locations.findMapByIds(anyLong(), anyString(), anySet())).thenAnswer(call -> index(jdbc.query(
                "SELECT id, code FROM " + schema + ".warehouse_location WHERE company_id = :companyId AND id IN (:ids)",
                Map.of("companyId", call.getArgument(0), "ids", call.getArgument(2)),
                (row, number) -> WarehouseLocationDTO.builder().id(row.getLong("id")).code(row.getString("code")).build()),
                WarehouseLocationDTO::getId));
        return new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
    }

    private static <K, T> Map<K, T> index(List<T> rows, Function<T, K> id) {
        Map<K, T> result = new LinkedHashMap<>();
        for (T row : rows) {
            result.put(id.apply(row), row);
        }
        return result;
    }
}
