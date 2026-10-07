package com.xdp.inv.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class ItemExchangePropertiesTest {
    @Test void everyEnvironmentDeclaresTheSameSafeDefaultsUnderNspace() {
        for (String profile : List.of("dev", "beta", "qas", "prod", "stavian")) {
            var yaml = new YamlMapFactoryBean();
            yaml.setResources(new ClassPathResource("application-" + profile + ".yml"));
            var root = yaml.getObject();
            var nspace = (Map<?, ?>) root.get("nspace");
            var exchange = (Map<?, ?>) nspace.get("item-exchange");
            assertThat(exchange.get("bidirectional-enabled")).isEqualTo(false);
            assertThat((List<?>) exchange.get("use-companies")).isEmpty();
        }
        var common = new YamlMapFactoryBean();
        common.setResources(new ClassPathResource("application.yml"));
        var commonRoot = common.getObject();
        assertThat(commonRoot).doesNotContainKey("inventory");
        // nspace còn chứa cấu hình tenant dùng chung; chỉ cấu hình quy đổi phải nằm ở từng môi trường.
        var commonNspace = (Map<?, ?>) commonRoot.get("nspace");
        if (commonNspace != null) {
            assertThat(commonNspace.containsKey("item-exchange")).isFalse();
        }
    }

    @Test void companyAllowlistBindsAndNeverImplicitlyEnablesAllTenants() {
        var source = new MapConfigurationPropertySource(Map.of(
                "nspace.item-exchange.bidirectional-enabled", "true",
                "nspace.item-exchange.use-companies[0]", "7",
                "nspace.item-exchange.use-companies[1]", "8"));
        var exchange = new Binder(source).bind("nspace", Bindable.of(ScmProperties.class)).get().getItemExchange();
        assertThat(exchange.isBidirectionalEnabledForCompany(7L)).isTrue();
        assertThat(exchange.isBidirectionalEnabledForCompany(8L)).isTrue();
        assertThat(exchange.isBidirectionalEnabledForCompany(9L)).isFalse();
        assertThat(exchange.isBidirectionalEnabledForCompany(null)).isFalse();
        exchange.getUseCompanies().clear();
        assertThat(exchange.isBidirectionalEnabledForCompany(7L)).isFalse();
        exchange.getUseCompanies().add(7L);
        exchange.setBidirectionalEnabled(false);
        assertThat(exchange.isBidirectionalEnabledForCompany(7L)).isFalse();
    }
}
