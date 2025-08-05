package com.xdp.inv;

import com.xdp.aot.build.BaseRuntimeHintRegister;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import com.xdp.lib.annotation.EnableStringTrim;
import com.xdp.lib.annotation.GlobalException;

@SpringBootApplication(scanBasePackages = "com.xdp")
@EnableScheduling
@EnableStringTrim
@GlobalException
@EnableAsync
@EnableJpaRepositories("com.xdp")
@EntityScan(basePackages = "com.xdp")
@ImportRuntimeHints(BaseRuntimeHintRegister.class)
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
