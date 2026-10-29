package com.xdp.inv.service.stock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.stock.HistoricalStockValidator.Document;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HistoricalStockValidatorTest {
    @ParameterizedTest
    @CsvSource({"GI,GI-OTHER,true", "GI,GI-MATERIAL,true", "TRANSFER,TRANSFER,true", "ADJ,ADJ-OUT,true",
            "ADJ-OUT,ADJ-OUT,true", "ADJ,ADJ-IN,false", "ADJ,ADJ-COST,false", "GR,GR-PROD,false"})
    void onlyPhysicalIssuesRequireHistoricalStock(String transaction, String transType, boolean required) {
        Document document = new Document(1L, "TEST", transaction, transType, null, Instant.EPOCH);
        assertThat(document.consumesStock()).isEqualTo(required);
        assertThat(new Document(1L, "TEST", transaction, transType, "DOCUMENT-CANCEL", Instant.EPOCH)
                .consumesStock()).isFalse();
    }

    @Test
    void receiptsDoNotAddADatabaseRead() {
        DataSource source = mock(DataSource.class);
        HistoricalStockValidator validator = new HistoricalStockValidator(source, new ObjectMapper());
        validator.validate(RequestContext.of(137L, "test"),
                new Document(1L, "GR-1", "GR", "GR-PROD", null, Instant.EPOCH));
        verifyNoInteractions(source);
    }

    @Test
    void missingTransDateFailsBeforeReadingDatabaseInsteadOfUsingDocumentDateOrCurrentTime() {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        HistoricalStockValidator validator = new HistoricalStockValidator(source, new ObjectMapper());
        assertThatThrownBy(() -> validator.validate(connection, RequestContext.of(137L, "test"),
                List.of(new Document(1L, "GI-1", "GI", "GI-OTHER", null, null))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.inv_header_validate_required_trans_date.getCode()));
        verifyNoInteractions(source, connection);
    }

    @Test
    void sqlFailureKeepsItsCauseAndDoesNotExposeSqlInTheBusinessError() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(connection.prepareStatement(anyString())).thenThrow(new SQLException("private SQL details", "42703"));
        HistoricalStockValidator validator = new HistoricalStockValidator(source,
                new ObjectMapper().findAndRegisterModules());
        assertThatThrownBy(() -> validator.validate(connection, RequestContext.of(137L, "test"),
                List.of(new Document(1L, "GI-1", "GI", "GI-OTHER", null, Instant.EPOCH))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_datasource_unavailable.getCode());
                    assertThat(failure.getMessage()).doesNotContain("private SQL", "SELECT ");
                    assertThat(failure.getCause()).isNotNull();
                });
    }
}
