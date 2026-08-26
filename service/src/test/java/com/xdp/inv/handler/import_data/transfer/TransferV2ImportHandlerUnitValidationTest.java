package com.xdp.inv.handler.import_data.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TransferV2ImportHandlerUnitValidationTest {

    @Test
    void acceptsAndNormalizesAnActiveExchangeUnit() {
        ItemExchangeDTO exchange = ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12")).build();
        exchange.setStatus(1);
        InvTransactionDTO line = line(" box ");
        ImportErrors errors = new ImportErrors();

        new ExposedHandler().validate(line, references(exchange), errors);

        assertThat(errors.hasError()).isFalse();
        assertThat(line.getUnit()).isEqualTo("BOX");
        assertThat(line.getUnitBase()).isEqualTo("EA");
    }

    @Test
    void rejectsAnInactiveExchangeUnit() {
        ItemExchangeDTO exchange = ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12")).build();
        exchange.setStatus(0);
        InvTransactionDTO line = line("BOX");
        ImportErrors errors = new ImportErrors();

        new ExposedHandler().validate(line, references(exchange), errors);

        assertThat(errors.getTransactions().get(line.getCheckId()))
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("unit"));
    }

    private InvTransactionDTO line(String unit) {
        return InvTransactionDTO.builder()
                .id(10L)
                .checkId(10L)
                .itemCode("ITEM-1")
                .unit(unit)
                .quantity(BigDecimal.ONE)
                .siteCode("SITE-1")
                .warehouseCode("WH-SOURCE")
                .toWarehouseCode("WH-TARGET")
                .build();
    }

    private RefTransactionResponse references(ItemExchangeDTO exchange) {
        RefTransactionResponse response = new RefTransactionResponse();
        response.getItemDTOMap().put("ITEM-1", ItemDTO.builder()
                .id(100L).code("ITEM-1").stock(true).unit("EA")
                .exchanges(List.of(exchange)).build());
        response.getSiteDTOMap().put("SITE-1", SiteDTO.builder()
                .id(200L).code("SITE-1").isLocation(false).build());
        response.getWarehouseDTOMap().put("WH-SOURCE", WarehouseDTO.builder()
                .id(300L).code("WH-SOURCE").siteId(200L).siteCode("SITE-1").build());
        return response;
    }

    private static class ExposedHandler extends TransferV2ImportHandler {
        ExposedHandler() {
            super(null);
        }

        void validate(
                InvTransactionDTO line,
                RefTransactionResponse response,
                ImportErrors errors
        ) {
            validateImportRecord(
                    InvHeaderDTO.builder().transaction("TRANSFER").build(),
                    line,
                    response,
                    errors
            );
        }
    }
}
