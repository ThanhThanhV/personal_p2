package com.xdp.inv.config;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
// Khong dung @Component ---> Khi da co @EnableConfigurationProperties(ScmProperties.class) ở @SpringBootApplication
@ConfigurationProperties(prefix = "nspace")
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ScmProperties {

    Calculate calculate;

    @Getter
    @Setter
    @FieldDefaults(level = lombok.AccessLevel.PRIVATE)
    public static class Calculate {
        String itemCost;
    }

}