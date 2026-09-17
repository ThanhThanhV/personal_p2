package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class ItemSuggestManualLotQueryContractTest {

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
    }

    private static int occurrencesIgnoringCase(String source, String value) {
        return Pattern.compile(Pattern.quote(value), Pattern.CASE_INSENSITIVE)
                .matcher(source)
                .results()
                .toList()
                .size();
    }
}
