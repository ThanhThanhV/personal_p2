package com.xdp.inv.service.summary;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.Offset.offset;

class MonthlyWarehouseValuationTest {

    @Test
    void demonstratesOpeningMovementAndClosingValueForOneBucket() {
        MonthlyWarehouseValuation.Result result = MonthlyWarehouseValuation.calculate(
                bd("10"), bd("100000"), bd("20"), bd("400000"), bd("12"));

        assertThat(result.averageCost()).isEqualByComparingTo("16666.66666666666666666666666666667");
        assertThat(result.decreaseAmount()).isCloseTo(bd("200000"), offset(bd("0.000000000000000000000000001")));
        assertThat(result.closingQty()).isEqualByComparingTo("18");
        assertThat(result.closingAmount()).isCloseTo(bd("300000"), offset(bd("0.000000000000000000000000001")));
    }

    @Test
    void warehouseAndLocationAreIndependentBuckets() {
        MonthlyWarehouseValuation.Result warehouse = MonthlyWarehouseValuation.calculate(
                bd("0"), bd("0"), bd("10"), bd("100000"), bd("10"));
        MonthlyWarehouseValuation.Result location = MonthlyWarehouseValuation.calculate(
                bd("0"), bd("0"), bd("20"), bd("400000"), bd("5"));

        assertThat(warehouse.averageCost()).isEqualByComparingTo("10000");
        assertThat(warehouse.closingQty()).isZero();
        assertThat(warehouse.closingAmount()).isZero();
        assertThat(location.averageCost()).isEqualByComparingTo("20000");
        assertThat(location.closingQty()).isEqualByComparingTo("15");
        assertThat(location.closingAmount()).isEqualByComparingTo("300000");
    }

    @Test
    void nextMonthUsesPreviousClosingWithoutLosingValue() {
        MonthlyWarehouseValuation.Result january = MonthlyWarehouseValuation.calculate(
                bd("0"), bd("0"), bd("10"), bd("100000"), bd("4"));
        MonthlyWarehouseValuation.Result february = MonthlyWarehouseValuation.calculate(
                january.closingQty(), january.closingAmount(), bd("4"), bd("80000"), bd("5"));

        assertThat(january.closingQty()).isEqualByComparingTo("6");
        assertThat(january.closingAmount()).isEqualByComparingTo("60000");
        assertThat(february.averageCost()).isEqualByComparingTo("14000");
        assertThat(february.closingQty()).isEqualByComparingTo("5");
        assertThat(february.closingAmount()).isEqualByComparingTo("70000");
    }

    @Test
    void rejectsAMonthThatWouldMakeTheBucketNegative() {
        assertThatThrownBy(() -> MonthlyWarehouseValuation.calculate(
                bd("2"), bd("20000"), bd("3"), bd("30000"), bd("6")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("vượt tồn có thể xuất");
    }

    @Test
    void supplierReturnRemovesOriginalReceiptValueAndRestoresPreviousAverage() {
        MonthlyWarehouseValuation.Result result = MonthlyWarehouseValuation.calculate(
                bd("10"), bd("100000"),
                bd("10"), bd("200000"),
                bd("0"), bd("10"), bd("200000"));

        assertThat(result.averageCost()).isEqualByComparingTo("15000");
        assertThat(result.decreaseAmount()).isEqualByComparingTo("200000");
        assertThat(result.closingQty()).isEqualByComparingTo("10");
        assertThat(result.closingAmount()).isEqualByComparingTo("100000");
        assertThat(result.closingAverageCost()).isEqualByComparingTo("10000");
    }

    @Test
    void cancelledIssueReturnsTheOriginalIssueValueAsAnIncrease() {
        MonthlyWarehouseValuation.Result result = MonthlyWarehouseValuation.calculate(
                bd("4"), bd("40000"),
                bd("6"), bd("60000"),
                bd("0"), bd("0"), bd("0"));

        assertThat(result.averageCost()).isEqualByComparingTo("10000");
        assertThat(result.closingQty()).isEqualByComparingTo("10");
        assertThat(result.closingAmount()).isEqualByComparingTo("100000");
    }

    @Test
    void transferCarriesTheExactSourceValueIntoTheTargetBucket() {
        MonthlyWarehouseValuation.Result source = MonthlyWarehouseValuation.calculate(
                bd("10"), bd("100000"), bd("0"), bd("0"), bd("4"));
        MonthlyWarehouseValuation.Result target = MonthlyWarehouseValuation.calculate(
                bd("2"), bd("40000"), bd("4"), source.decreaseAmount(), bd("0"));

        assertThat(source.closingQty()).isEqualByComparingTo("6");
        assertThat(source.closingAmount()).isEqualByComparingTo("60000");
        assertThat(target.averageCost()).isEqualByComparingTo("13333.33333333333333333333333333333");
        assertThat(target.closingQty()).isEqualByComparingTo("6");
        assertThat(target.closingAmount()).isEqualByComparingTo("80000");
    }

    @Test
    void standardCostLayersCloseWithoutNegativeValueWhenActualPricesAreMuchHigher() {
        // Giá thực tế có thể là hàng triệu nhưng summary Standard Cost chỉ dùng
        // cost layer 10.000 và 12.000, nên nhập/xuất luôn ở cùng một hệ giá.
        BigDecimal openingQty = bd("10");
        BigDecimal openingStandardAmount = bd("100000");
        BigDecimal receiptQty = bd("5");
        BigDecimal receiptStandardAmount = bd("60000");
        BigDecimal issuedQty = bd("12");
        BigDecimal issuedLayerAmount = bd("124000");

        MonthlyWarehouseValuation.Result result = MonthlyWarehouseValuation.calculate(
                openingQty, openingStandardAmount,
                receiptQty, receiptStandardAmount,
                BigDecimal.ZERO, issuedQty, issuedLayerAmount);

        assertThat(result.decreaseAmount()).isEqualByComparingTo("124000");
        assertThat(result.closingQty()).isEqualByComparingTo("3");
        assertThat(result.closingAmount()).isEqualByComparingTo("36000");
        assertThat(result.closingAverageCost()).isEqualByComparingTo("12000");
    }

    @Test
    void manualCogsDoesNotChangeInventoryValueWhenOriginalLotCostIsUsedForSummary() {
        // COGS thủ công 2 x 60.000 được lưu riêng; summary chỉ giảm tồn 2 x 10.000.
        MonthlyWarehouseValuation.Result result = MonthlyWarehouseValuation.calculate(
                bd("10"), bd("100000"),
                BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, bd("2"), bd("20000"));

        assertThat(result.closingQty()).isEqualByComparingTo("8");
        assertThat(result.closingAmount()).isEqualByComparingTo("80000");
        assertThat(result.closingAverageCost()).isEqualByComparingTo("10000");
    }

    @Test
    void cancelledReceiptPairContributesNoMovement() {
        MonthlyWarehouseValuation.Result result = MonthlyWarehouseValuation.calculate(
                bd("7"), bd("70000"), bd("0"), bd("0"), bd("0"));

        assertThat(result.closingQty()).isEqualByComparingTo("7");
        assertThat(result.closingAmount()).isEqualByComparingTo("70000");
    }

    private BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
