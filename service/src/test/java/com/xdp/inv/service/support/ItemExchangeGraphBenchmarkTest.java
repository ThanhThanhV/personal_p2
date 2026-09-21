package com.xdp.inv.service.support;

import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.math.BigDecimal;
import java.util.ArrayList;
import static org.assertj.core.api.Assertions.assertThat;

/** Local CPU benchmark, independent of external services and databases. */
@EnabledIfEnvironmentVariable(named = "ITEM_EXCHANGE_BENCHMARK", matches = "true")
class ItemExchangeGraphBenchmarkTest {
    @Test void measuresBatchCompilationAndRepeatedConversions() {
        var rules = new ArrayList<ItemExchangeDTO>();
        for (int node = 0; node < 300; node++) {
            rules.add(ItemExchangeDTO.builder().fromUnit("U" + node).toUnit("U" + (node + 1))
                    .rate(BigDecimal.ONE).quantityStep(BigDecimal.ONE).status(1).build());
        }
        var item = ItemDTO.builder().id(10L).unit("U0").exchanges(rules).build();
        for (int warmup = 0; warmup < 100; warmup++) ItemExchangeBidirectionalGraph.compile(item);
        long start = System.nanoTime();
        for (int index = 0; index < 1000; index++) ItemExchangeBidirectionalGraph.compile(item);
        long compiled = System.nanoTime();
        var graph = ItemExchangeBidirectionalGraph.compile(item);
        BigDecimal total = BigDecimal.ZERO;
        for (int index = 0; index < 100000; index++) total = total.add(graph.convert("U300", "U0", BigDecimal.ONE));
        long converted = System.nanoTime();
        assertThat(total).isEqualByComparingTo("100000");
        org.slf4j.LoggerFactory.getLogger(getClass()).info(
                "Unit conversion CPU benchmark: nodes=301, edges=300, compile1000Ms={}, convert100000Ms={}",
                (compiled - start) / 1_000_000, (converted - compiled) / 1_000_000);
    }
}
