package com.devflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * DevFlow - AI-powered developer productivity and code review platform.
 *
 * <p>{@code @ConfigurationPropertiesScan} picks up the typed settings classes in
 * {@code com.devflow.config} without each one needing its own
 * {@code @EnableConfigurationProperties}. {@code @EnableScheduling} drives the
 * developer-metric rollup and the analysis worker's retry sweep.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class DevFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(DevFlowApplication.class, args);
    }
}
