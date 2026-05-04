package com.xdp.inv;

import com.xdp.aot.build.BaseRuntimeHintRegister;
import com.xdp.inv.config.ScmProperties;
import com.xdp.lib.annotation.EnableStringTrim;
import com.xdp.lib.annotation.GlobalException;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(
        scanBasePackages = {"com.xdp"}
)
@EnableRetry
@EnableScheduling
@EnableStringTrim
@GlobalException
@EnableAsync
@EnableJpaRepositories({"com.xdp"})
@EntityScan(basePackages = {"com.xdp"})
@OpenAPIDefinition(info = @Info(title = "scm-inv-service", version = "0.0.1", description = "SCM INV Service"))
@ImportRuntimeHints(BaseRuntimeHintRegister.class)
@EnableConfigurationProperties(ScmProperties.class)
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

}
