package com.ezpay;

import com.ezpay.common.config.EzPayProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(EzPayProperties.class)
public class EzPayApplication {

    public static void main(String[] args) {
        SpringApplication.run(EzPayApplication.class, args);
    }
}
