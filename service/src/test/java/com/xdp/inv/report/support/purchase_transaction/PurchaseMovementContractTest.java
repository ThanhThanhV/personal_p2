package com.xdp.inv.report.support.purchase_transaction;

import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementApiResponse;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class PurchaseMovementContractTest {
    @Test
    void swaggerDocumentsRawSnapshotContractAndRequiredDates() {
        Map<String, Schema> models = ModelConverters.getInstance().readAll(PurchaseMovementApiResponse.Batch.class);
        assertThat(models).containsKeys("PurchaseMovementSupportEnvelope", "PurchaseTransactionMovement");
        assertThat(models.get("PurchaseTransactionMovement").getProperties()).containsKeys(
                "transactionAmount", "quantity", "unitCost", "reversal", "sourceCount", "sourceGrCode", "sourceGrTransactionId",
                "glDocumentCode", "movementDirection", "warehouseCode", "warehouseName", "relatedWarehouseCode", "relatedWarehouseName");
        assertThat(models.get("PurchaseTransactionMovement").getProperties())
                .doesNotContainKeys("amount", "unitPrice", "itemId", "warehouseId", "relatedWarehouseId");
        Map<String, Schema> filters = ModelConverters.getInstance().readAll(PurchaseMovementRequest.class);
        assertThat(filters.get("PurchaseMovementRequest").getRequired()).contains("fromDate", "toDate");
        Schema types = (Schema) filters.get("PurchaseMovementRequest").getProperties().get("transactions");
        assertThat(types.getItems().getEnum()).containsExactly("GR", "ADJ-IN", "ADJ-OUT", "TRANSFER");
    }

    @Test
    void nativeResourceHintsIncludeTheNestedSupportSql() {
        RuntimeHints hints = new RuntimeHints();
        new PurchaseMovementRuntimeHints.Resources().registerHints(hints, getClass().getClassLoader());
        assertThat(RuntimeHintsPredicates.resource().forResource(
                "report/support/purchase_transaction/sql/purchase_movements.sql").test(hints)).isTrue();
    }
    @Test
    void supportErrorsHaveEnglishVietnameseAndLaoTranslations() {
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("language/message");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        for (String language : List.of("en", "vi", "lo")) {
            for (ValidationCode error : List.of(ValidationCode.support_purchase_movement_invalid_request, ValidationCode.support_purchase_movement_limit_exceeded)) {
                assertThat(messages.getMessage(error.getMsg(), null, Locale.forLanguageTag(language))).doesNotContain("support.purchase_movement");
            }
        }
    }
}
