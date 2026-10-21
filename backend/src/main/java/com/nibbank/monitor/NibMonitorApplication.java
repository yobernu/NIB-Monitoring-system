package com.nibbank.monitor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class NibMonitorApplication {

    public static void main(String[] args) {
        SpringApplication.run(NibMonitorApplication.class, args);
    }
}
