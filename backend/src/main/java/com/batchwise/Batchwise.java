package com.batchwise;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class Batchwise {
    public static void main(String[] args) {
        SpringApplication.run(Batchwise.class, args);
    }
}
