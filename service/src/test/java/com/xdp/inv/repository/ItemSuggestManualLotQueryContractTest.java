package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.Query;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class ItemSuggestManualLotQueryContractTest {

    private static final List<String> POLICY_COLUMNS = List.of(
            "i.use_manual_lot",
            "i.lot_managed",
            "i.serial_required",
            "i.serial_supplier_required",
            "i.expiry_managed",
            "i.expiry_calculation_method",
            "i.expiry_days",
            "i.expiry_policy_version"
    );

    @Test
    void everyItemSuggestProjectionQueryReturnsLotAndSerialFlags() throws IOException {
        String source = Files.readString(Path.of(
                "src/main/java/com/xdp/inv/repository/ItemRepo.java"));

        int suggestProjectionQueries = Pattern.compile(
                        "(?:Stream|Page|List|Optional)<Item(?:Warehouse)?SuggestResponse>")
                .matcher(source)
                .results()
                .toList()
                .size();

        assertThat(suggestProjectionQueries).isEqualTo(12);
        assertThat(occurrencesIgnoringCase(source, "as useManualLot"))
                .isEqualTo(suggestProjectionQueries);
        assertThat(occurrencesIgnoringCase(source, "as lotManaged"))
                .isEqualTo(suggestProjectionQueries);
        assertThat(occurrencesIgnoringCase(source, "as serialRequired"))
                .isEqualTo(suggestProjectionQueries);
        assertThat(occurrencesIgnoringCase(source, "as serialSupplierRequired"))
                .isEqualTo(suggestProjectionQueries);
        assertThat(source).doesNotContain("systemSerial", "system_serial");
        for (String camelCaseColumn : List.of(
                "useManualLot", "lotManaged", "serialRequired", "serialSupplierRequired")) {
            assertThat(occurrencesIgnoringCase(
                    source, "COALESCE(i." + camelCaseColumn + ", false)"))
                    .as("JPQL projection default for %s", camelCaseColumn)
                    .isEqualTo(3);
        }
        for (String snakeCaseColumn : List.of(
                "use_manual_lot", "lot_managed", "serial_required", "serial_supplier_required")) {
            assertThat(occurrencesIgnoringCase(
                    source, "COALESCE(i." + snakeCaseColumn + ", FALSE)"))
                    .as("native projection default for %s", snakeCaseColumn)
                    .isEqualTo(9);
        }
    }

    // Kiểm tra riêng từng query để không bỏ sót cột HSD khi bổ sung projection.
    @ParameterizedTest(name = "{0}: GROUP BY đủ cấu hình lô, serial và HSD")
    @ValueSource(strings = {
            "getItemWithInfoExchanges",
            "getSuggest",
            "getAll",
            "streamAllByCompanyIdForSyncCouchDB",
            "getByIdForSyncCouchDB"
    })
    void aggregateNativeQueriesGroupEveryLotSerialAndExpiryPolicyColumn(String methodName) {
        Method method = List.of(ItemRepo.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        String sql = method.getAnnotation(Query.class).value()
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
        int groupBy = sql.lastIndexOf(" group by ");

        assertThat(groupBy)
                .as("%s must have an outer GROUP BY", methodName)
                .isGreaterThanOrEqualTo(0);
        String groupedColumns = sql.substring(groupBy).split(" order by ")[0];
        assertThat(List.of(groupedColumns.substring(" group by ".length()).trim().split(",\\s*")))
                .as("%s must group every projected lot/serial/expiry policy column", methodName)
                .containsAll(POLICY_COLUMNS);
    }

    private static int occurrencesIgnoringCase(String source, String value) {
        return Pattern.compile(Pattern.quote(value), Pattern.CASE_INSENSITIVE)
                .matcher(source)
                .results()
                .toList()
                .size();
    }
}
