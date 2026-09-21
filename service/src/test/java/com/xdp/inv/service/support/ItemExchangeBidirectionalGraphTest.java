package com.xdp.inv.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class ItemExchangeBidirectionalGraphTest {
    @Test void infersReverseAndMultiStepWithoutMutatingConfiguration() {
        ItemDTO item = item(false, rule("BOX", "PACK", "4"), rule("PACK", "EA", "6"));
        var graph = ItemExchangeBidirectionalGraph.compile(item);
        assertThat(graph.convert("EA", "BOX", new BigDecimal("48"))).isEqualByComparingTo("2");
        assertThat(graph.convert("BOX", "EA", new BigDecimal("2"))).isEqualByComparingTo("48");
        assertThat(graph.convertToAll("EA", new BigDecimal("48"))).containsKeys("EA", "PACK", "BOX");
        assertThat(item.getExchanges()).hasSize(2);
    }
    @Test void acceptsExactReciprocalEvenWhenInverseIsRepeating() {
        var graph = ItemExchangeBidirectionalGraph.compile(item(false, rule("BOX", "EA", "3")));
        assertThat(graph.convert("EA", "BOX", new BigDecimal("6"))).isEqualByComparingTo("2");
        assertThatThrownBy(() -> graph.convert("EA", "BOX", BigDecimal.ONE)).isInstanceOf(BusinessException.class);
    }
    @Test void rejectsConflictingExplicitReverse() {
        assertThatThrownBy(() -> ItemExchangeBidirectionalGraph.compile(item(false,
                rule("BOX", "EA", "10"), rule("EA", "BOX", "0.2"))))
                .isInstanceOf(BusinessException.class);
    }
    @Test void acceptsConsistentExplicitReverseAndCycles() {
        var graph = ItemExchangeBidirectionalGraph.compile(item(false,
                rule("BOX", "EA", "10"), rule("EA", "BOX", "0.1"),
                rule("BOX", "PACK", "2"), rule("PACK", "EA", "5")));
        assertThat(graph.convert("BOX", "EA", BigDecimal.ONE)).isEqualByComparingTo("10");
    }
    @Test void rejectsConflictOnLongerPathAndDisconnectedComponent() {
        assertThatThrownBy(() -> ItemExchangeBidirectionalGraph.compile(item(false,
                rule("BOX", "EA", "12"), rule("BOX", "PACK", "5"), rule("PACK", "EA", "2"))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ItemExchangeBidirectionalGraph.compile(item(false,
                rule("EA", "EA", "1"), rule("AA", "BB", "2"), rule("BB", "AA", "2"))))
                .isInstanceOf(BusinessException.class);
    }
    @Test void rejectsDuplicateIdentityAndInvalidRates() {
        for (ItemDTO item : List.of(item(false, rule("EA", "EA", "2")),
                item(false, rule("BOX", "EA", "0")), item(false, rule("BOX", "EA", "-1")),
                item(false, rule("BOX", "EA", "2"), rule("BOX", "EA", "2")))) {
            assertThatThrownBy(() -> ItemExchangeBidirectionalGraph.compile(item)).isInstanceOf(BusinessException.class);
        }
    }
    @Test void ignoresInactiveRulesAndRejectsMissingPaths() {
        var inactive = rule("EA", "BOX", "7");
        inactive.setStatus(0);
        var graph = ItemExchangeBidirectionalGraph.compile(item(false, rule("BOX", "EA", "10"), inactive,
                rule("KG", "KG", "1")));
        assertThat(graph.convert("EA", "BOX", BigDecimal.TEN)).isEqualByComparingTo("1");
        assertThatThrownBy(() -> graph.convert("EA", "KG", BigDecimal.ONE)).isInstanceOf(BusinessException.class);
    }
    @Test void usesSourceStepAndRejectsFractionalSerialInBothDirections() {
        var measured = rule("KG", "KG", "1");
        measured.setQuantityStep(new BigDecimal("0.001"));
        var graph = ItemExchangeBidirectionalGraph.compile(item(false, measured));
        assertThat(graph.convert("KG", "KG", new BigDecimal("1.235"))).isEqualByComparingTo("1.235");
        assertThatThrownBy(() -> graph.convert("KG", "KG", new BigDecimal("1.2355"))).isInstanceOf(BusinessException.class);
        var serial = ItemExchangeBidirectionalGraph.compile(item(true, rule("BOX", "EA", "10")));
        assertThatThrownBy(() -> serial.convert("BOX", "EA", new BigDecimal("0.5"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> serial.convert("EA", "BOX", new BigDecimal("5"))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> serial.convertToAll("EA", new BigDecimal("5"))).isInstanceOf(BusinessException.class);
    }
    @Test void validatesEverySourceStepRegardlessOfChosenPath() {
        var first = rule("BOX", "EA", "10");
        var second = rule("BOX", "PACK", "2");
        second.setQuantityStep(new BigDecimal("2"));
        var graph = ItemExchangeBidirectionalGraph.compile(item(false, first, second));
        assertThatThrownBy(() -> graph.convert("BOX", "EA", BigDecimal.ONE)).isInstanceOf(BusinessException.class);
    }
    @Test void denseLayeredGraphDoesNotEnumerateExponentialPaths() {
        List<ItemExchangeDTO> rules = new ArrayList<>();
        for (int layer = 0; layer < 30; layer++) {
            for (String from : List.of("A", "B")) for (String to : List.of("A", "B")) {
                rules.add(rule(from + layer, to + (layer + 1), "1"));
            }
        }
        org.junit.jupiter.api.Assertions.assertTimeout(Duration.ofSeconds(5), () -> {
            var graph = ItemExchangeBidirectionalGraph.compile(item(false, rules.toArray(ItemExchangeDTO[]::new)));
            assertThat(graph.convert("A0", "A30", BigDecimal.TEN)).isEqualByComparingTo("10");
            assertThat(graph.convertToAll("A0", BigDecimal.TEN)).hasSize(62);
        });
    }
    @Test void rejectsRatesAndResultsOutsideSnapshotPrecision() {
        assertThatThrownBy(() -> ItemExchangeBidirectionalGraph.compile(item(false,
                rule("BOX", "EA", "0.0000000000001")))).isInstanceOf(BusinessException.class);
        var graph = ItemExchangeBidirectionalGraph.compile(item(false, rule("BOX", "EA", "10")));
        assertThatThrownBy(() -> graph.convert("BOX", "EA", new BigDecimal("10000000000000000000000000")))
                .isInstanceOf(BusinessException.class);
    }    @Test void findsShortestHopPathIncludingInferredReverseEdges() {
        var graph = ItemExchangeBidirectionalGraph.compile(item(false,
                rule("BOX", "PACK", "2"), rule("PACK", "EA", "5"), rule("BOX", "EA", "10")));
        assertThat(graph.shortestPath("BOX", "EA")).containsExactly("BOX", "EA");
        assertThat(graph.shortestPath("EA", "BOX")).containsExactly("EA", "BOX");
        assertThat(graph.shortestPath("EA", "EA")).containsExactly("EA");
        var multi = ItemExchangeBidirectionalGraph.compile(item(false,
                rule("BOX", "PACK", "2"), rule("PACK", "EA", "5")));
        assertThat(multi.shortestPath("EA", "BOX")).containsExactly("EA", "PACK", "BOX");
        assertThatThrownBy(() -> multi.shortestPath("EA", "KG")).isInstanceOf(BusinessException.class);
    }    private static ItemDTO item(boolean serial, ItemExchangeDTO... rules) {
        return ItemDTO.builder().id(10L).code("ITEM10").unit("EA").serialRequired(serial).exchanges(List.of(rules)).build();
    }
    private static ItemExchangeDTO rule(String from, String to, String rate) {
        return ItemExchangeDTO.builder().fromUnit(from).toUnit(to).rate(new BigDecimal(rate))
                .quantityStep(BigDecimal.ONE).status(1).build();
    }
}
