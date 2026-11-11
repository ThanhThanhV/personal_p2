package com.xdp.scm_inv.sdk.dto.condition;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

// Contract/SQL danh mục cũ; caller mới dùng DTO điều kiện và API tìm kiếm tại MD.
@Deprecated(forRemoval = true)
public class ConditionConstants {

    public static final Map<DataType, Set<Operator>> OPERATOR_ALLOWED =
            Map.of(
                    DataType.STRING,
                    Set.of(
                            Operator.EQ,
                            Operator.NE,
                            Operator.IN
                    ),

                    DataType.NUMBER,
                    Set.of(
                            Operator.EQ,
                            Operator.NE,
                            Operator.GT,
                            Operator.GTE,
                            Operator.LT,
                            Operator.LTE,
                            Operator.IN
                    ),

                    DataType.DATE,
                    Set.of(
                            Operator.EQ,
                            Operator.BETWEEN
                    )
            );

    public enum Scope {
        ITEM("item_attribute", "item_id"),
        WAREHOUSE("warehouse_attribute", "warehouse_id");

        public final String table;
        public final String fk;

        Scope(String table, String fk) {
            this.table = table;
            this.fk = fk;
        }
    }

    public enum DataType {
        STRING,
        NUMBER,
        DATE,
        BOOLEAN,
        ENUM
    }

    @Getter
    public enum Operator {
        EQ("="),
        NE("!="),
        GT(">"),
        LT("<"),
        GTE(">="),
        LTE("<="),
        IN("IN"),
        BETWEEN("BETWEEN");

        private final String symbol;

        Operator(String symbol) {
            this.symbol = symbol;
        }

        public String sql() {
            return symbol;
        }

        public static Operator from(String op) {
            if (op == null) {
                throw new IllegalArgumentException("Operator is null");
            }

            return Arrays.stream(values())
                    .filter(o ->
                            o.symbol.equalsIgnoreCase(op)
                                    || o.name().equalsIgnoreCase(op)
                    )
                    .findFirst()
                    .orElseThrow(() ->
                            new IllegalArgumentException("---> Unsupported operator: " + op)
                    );
        }
    }

}
