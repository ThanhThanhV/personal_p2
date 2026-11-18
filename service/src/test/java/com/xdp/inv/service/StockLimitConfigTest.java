package com.xdp.inv.service;

import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.model.Config;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockLimitConfigTest {
    @Test
    void defaultAndSwitchBetweenModesInSameTenantConfig() {
        RequestContext context = RequestContext.of(137L, "tester");
        ConfigRepo repo = mock(ConfigRepo.class);
        ConfigService service = new ConfigService(repo);
        when(repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(137L, "stock_limit", 1))
                .thenReturn(Optional.empty());
        assertThat(service.stockLimitMode(context)).isEqualTo(Mode.WARN);
        service.saveStockLimitMode(context, Mode.BLOCK);
        ArgumentCaptor<Config> saved = ArgumentCaptor.forClass(Config.class);
        verify(repo).save(saved.capture());
        Config config = saved.getValue();
        assertThat(config.getCompanyId()).isEqualTo(137L);
        assertThat(config.getConfig()).isEqualTo(Map.of("mode", "BLOCK"));
        when(repo.findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(137L, "stock_limit", 1))
                .thenReturn(Optional.of(config));
        assertThat(service.stockLimitMode(context)).isEqualTo(Mode.BLOCK);
        service.saveStockLimitMode(context, Mode.WARN);
        assertThat(service.stockLimitMode(context)).isEqualTo(Mode.WARN);
        assertThat(config.getConfig()).isEqualTo(Map.of("mode", "WARN"));
    }
}
