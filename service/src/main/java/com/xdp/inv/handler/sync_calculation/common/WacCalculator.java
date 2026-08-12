package com.xdp.inv.handler.sync_calculation.common;

import java.math.BigDecimal;
import java.math.MathContext;

/** One source of truth for moving weighted-average inventory value calculations. */
public final class WacCalculator {
    private WacCalculator() {
    }

    public record State(BigDecimal quantity, BigDecimal amount, BigDecimal averageCost) {
    }

    public static State opening(BigDecimal quantity, BigDecimal averageCost) {
        BigDecimal safeQuantity = safe(quantity);
        BigDecimal safeAverage = safe(averageCost);
        return state(safeQuantity, safeQuantity.multiply(safeAverage));
    }

    public static State increase(State current, BigDecimal quantity, BigDecimal unitCost) {
        BigDecimal movementQuantity = positive(quantity);
        return increaseAmount(current, movementQuantity, movementQuantity.multiply(safe(unitCost)));
    }

    public static State decrease(State current, BigDecimal quantity, BigDecimal unitCost) {
        BigDecimal movementQuantity = positive(quantity);
        BigDecimal safeUnitCost = safe(unitCost);
        if (safeUnitCost.compareTo(current.averageCost()) == 0) {
            BigDecimal remaining = current.quantity().subtract(movementQuantity);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Inventory quantity would become negative: current="
                        + current.quantity() + ", decrease=" + movementQuantity);
            }
            if (remaining.compareTo(BigDecimal.ZERO) == 0) {
                return new State(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
            }
            return new State(remaining, remaining.multiply(current.averageCost()), current.averageCost());
        }
        return decreaseAmount(current, movementQuantity, movementQuantity.multiply(safeUnitCost));
    }

    public static State increaseAmount(State current, BigDecimal quantity, BigDecimal movementAmount) {
        BigDecimal movementQuantity = nonNegative(quantity);
        return state(current.quantity().add(movementQuantity), current.amount().add(safe(movementAmount).abs()));
    }

    public static State decreaseAmount(State current, BigDecimal quantity, BigDecimal movementAmount) {
        BigDecimal movementQuantity = nonNegative(quantity);
        BigDecimal remaining = current.quantity().subtract(movementQuantity);
        if (remaining.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Inventory quantity would become negative: current="
                    + current.quantity() + ", decrease=" + movementQuantity);
        }
        if (remaining.compareTo(BigDecimal.ZERO) == 0) {
            // Closing inventory is an exact invariant, not rounding: no quantity means no
            // inventory value or average cost can flow into the next movement. This also
            // closes a receipt cancellation at original cost after WAC has changed.
            return new State(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        BigDecimal decreaseAmount = safe(movementAmount).abs();
        BigDecimal amount = current.amount().subtract(decreaseAmount);
        if (amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Inventory value would become negative: current="
                    + current.amount() + ", decrease=" + decreaseAmount);
        }
        return state(remaining, amount);
    }

    private static State state(BigDecimal quantity, BigDecimal amount) {
        BigDecimal average = quantity.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO : amount.divide(quantity, MathContext.DECIMAL128);
        return new State(quantity, amount, average);
    }

    private static BigDecimal positive(BigDecimal value) {
        BigDecimal result = nonNegative(value);
        if (result.compareTo(BigDecimal.ZERO) == 0) {
            throw new IllegalArgumentException("Movement quantity must be greater than zero");
        }
        return result;
    }

    private static BigDecimal nonNegative(BigDecimal value) {
        BigDecimal result = safe(value);
        if (result.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Movement quantity must not be negative: " + result);
        }
        return result;
    }

    private static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
