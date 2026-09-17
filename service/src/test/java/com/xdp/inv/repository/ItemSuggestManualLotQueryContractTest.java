package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class ItemSuggestManualLotQueryContractTest {

    private static final List<String> POLICY_COLUMNS = List.of(
            "i.use_manual_lot",
            "i.lot_managed",
            "i.serial_required",
            "i.supplier_serial_required",
            "i.system_serial"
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
        assertThat(occurrencesIgnoringCase(source, "as supplierSerialRequired"))
                .isEqualTo(suggestProjectionQueries);
        assertThat(occurrencesIgnoringCase(source, "as systemSerial"))
                .isEqualTo(suggestProjectionQueries);
        assertThat(occurrencesIgnoringCase(source, "COALESCE(i.systemSerial, true)"))
                .isEqualTo(3);
        assertThat(occurrencesIgnoringCase(source, "COALESCE(i.system_serial, TRUE)"))
                .isEqualTo(9);
        for (String camelCaseColumn : List.of(
                "useManualLot", "lotManaged", "serialRequired", "supplierSerialRequired")) {
            assertThat(occurrencesIgnoringCase(
                    source, "COALESCE(i." + camelCaseColumn + ", false)"))
                    .as("JPQL projection default for %s", camelCaseColumn)
                    .isEqualTo(3);
        }
        for (String snakeCaseColumn : List.of(
                "use_manual_lot", "lot_managed", "serial_required", "supplier_serial_required")) {
            assertThat(occurrencesIgnoringCase(
                    source, "COALESCE(i." + snakeCaseColumn + ", FALSE)"))
                    .as("native projection default for %s", snakeCaseColumn)
                    .isEqualTo(9);
        }
    }

    @Test
    void aggregateNativeQueriesGroupEveryLotAndSerialPolicyColumn() {
        List<String> aggregateMethods = List.of(
                "getItemWithInfoExchanges",
                "getSuggest",
                "getAll",
                "streamAllByCompanyIdForSyncCouchDB",
                "getByIdForSyncCouchDB"
        );

        for (String methodName : aggregateMethods) {
            Method method = List.of(ItemRepo.class.getDeclaredMethods()).stream()
                    .filter(candidate -> candidate.getName().equals(methodName))
                    .findFirst()
                    .orElseThrow();
            String sql = method.getAnnotation(Query.class).value()
                    .replaceAll("\\s+", " ")
                    .toLowerCase();
            int groupBy = sql.lastIndexOf(" group by ");

            assertThat(groupBy)
                    .as("%s must have an outer GROUP BY", methodName)
                    .isGreaterThanOrEqualTo(0);
            String groupedColumns = sql.substring(groupBy);
            assertThat(groupedColumns)
                    .as("%s must group every projected lot/serial policy column", methodName)
                    .contains(POLICY_COLUMNS.toArray(String[]::new));
        }
    }

    private static int occurrencesIgnoringCase(String source, String value) {
        return Pattern.compile(Pattern.quote(value), Pattern.CASE_INSENSITIVE)
                .matcher(source)
                .results()
                .toList()
                .size();
    }
}
