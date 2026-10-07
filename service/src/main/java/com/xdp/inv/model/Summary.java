/*
package com.xdp.inv.model;

import com.xdp.inv.dto.report.request.TransactionRequest;

import java.math.BigDecimal;

public class Summary {
    public BigDecimal inbound = BigDecimal.ZERO; // Nhập hàng
    public BigDecimal outbound = BigDecimal.ZERO; // Xuất hàng
    public BigDecimal increase = BigDecimal.ZERO; // tăng
    public BigDecimal decrease = BigDecimal.ZERO; // giảm
    public BigDecimal TransferIn = BigDecimal.ZERO; // Điều chuyển tăng
    public BigDecimal TransferOut = BigDecimal.ZERO; // Điều chuyển giảm
    public BigDecimal LotCreated = BigDecimal.ZERO; // Lô tách mới
    public BigDecimal LotReduced = BigDecimal.ZERO; // Tách lô giảm
    public BigDecimal MergedLotIncreased = BigDecimal.ZERO; // Gộp lô tăng
    public BigDecimal MergedLotReduced = BigDecimal.ZERO; // Gộp lô giảm

    public void add(TransactionRequest g){
        BigDecimal q = g.getQuantity();

        switch (g.getTransactionType()){
            case "Nhập hàng" -> inbound=inbound.add(q);
            case "Xuất hàng" -> outbound=outbound.add(q);
            case "Điều chỉnh tăng" -> increase=increase.add(q);
            case "Điều chỉnh giảm" -> decrease=decrease.add(q);
            case "Điều chuyển đến" -> TransferIn=TransferIn.add(q);
            case "Điều chuyển từ" -> TransferOut=TransferOut.add(q);
            case "Lô tách mới" -> LotCreated=LotCreated.add(q);
            case "Tách lô giảm" -> LotReduced=LotReduced.add(q);
            case "Gộp lô tăng" -> MergedLotIncreased=MergedLotIncreased.add(q);
            case "Gộp lô giảm" -> MergedLotReduced=MergedLotReduced.add(q);
        }
    }

    public Summary merge(Summary o){
        inbound=inbound.add(o.inbound);
        outbound=outbound.add(o.outbound);
        increase=increase.add(o.increase);
        decrease=decrease.add(o.decrease);
        TransferIn=TransferIn.add(o.TransferIn);
        TransferOut=TransferOut.add(o.TransferOut);
        LotCreated=LotCreated.add(o.LotCreated);
        LotReduced=LotReduced.add(o.LotReduced);
        MergedLotIncreased=MergedLotIncreased.add(o.MergedLotIncreased);
        MergedLotReduced=MergedLotReduced.add(o.MergedLotReduced);
        return this;
    }

    public BigDecimal ton(){
        return inbound
                .subtract(outbound)
                .add(increase)
                .subtract(decrease)
                .add(TransferIn)
                .subtract(TransferOut)
                .add(LotCreated)
                .subtract(LotReduced)
                .add(MergedLotIncreased)
                .subtract(MergedLotReduced);
    }
}
*/
