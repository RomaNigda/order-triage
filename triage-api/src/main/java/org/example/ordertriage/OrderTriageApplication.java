package org.example.ordertriage;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class OrderTriageApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderTriageApplication.class, args);
    }

    @Bean
    Clock deliveryClock() {
        return Clock.system(ZoneId.of("Europe/Kyiv"));
    }
}
