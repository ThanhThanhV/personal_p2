package com.xdp.inv.repository.custom;

import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ItemSiteCalculatedScopeTest {

    @Test
    void concurrentDatabaseScopeConflictKeepsCauseAndReturnsTheFriendlyConfigurationMessage() throws Exception {
        ConfigService config = mock(ConfigService.class);
        ItemSiteCustomRepo repo = new ItemSiteCustomRepo(config);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service");
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        SQLException conflict = new SQLException("private exclusion details", "23P01");
        when(statement.executeBatch()).thenThrow(conflict);
        ItemSiteDTO row = new ItemSiteDTO();
        row.setNew(true);
        row.setItemId(20L);
        row.setSiteId(30L);
        row.setUnit("EA");
        row.setAvailable(BigDecimal.ONE);
        assertThatThrownBy(() -> repo.processSaveAll(connection, RequestContext.of(137L, "test"), List.of(row)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.item_site_config_changed.getCode());
                    assertThat(failure).hasRootCause(conflict);
                    assertThat(failure.getMessage()).doesNotContain("private exclusion details");
                });
    }

    @ParameterizedTest
    @CsvSource({"true,0,true", "false,30,true", "false,40,true", "true,30,false", "false,0,false",
            "true,-1,false", "false,-1,false"})
    void generatedBucketMustMatchTheCurrentConfiguration(boolean company, long siteId, boolean valid) {
        ItemSiteDTO row = new ItemSiteDTO();
        row.setSiteId(siteId);
        row.setAvailable(BigDecimal.ZERO);
        if (valid) {
            assertThatCode(() -> ItemSiteCustomRepo.validateCalculatedScope(company, row)).doesNotThrowAnyException();
        } else {
            assertThatThrownBy(() -> ItemSiteCustomRepo.validateCalculatedScope(company, row))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                            .isEqualTo(ValidationCode.item_site_config_changed.getCode()));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsMissingSiteAndNegativeFinalStock(boolean company) {
        ItemSiteDTO row = new ItemSiteDTO();
        row.setAvailable(BigDecimal.ONE);
        assertThatThrownBy(() -> ItemSiteCustomRepo.validateCalculatedScope(company, row))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.item_site_config_changed.getCode()));
        row.setSiteId(company ? 0L : 30L);
        row.setAvailable(new BigDecimal("-0.000001"));
        assertThatThrownBy(() -> ItemSiteCustomRepo.validateCalculatedScope(company, row))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.item_site_stock_insufficient.getCode()));
    }
}
