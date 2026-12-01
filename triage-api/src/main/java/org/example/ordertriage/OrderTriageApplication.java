package org.example.ordertriage;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class OrderTriageApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderTriageApplication.class, args);
    }

    @Bean
    Clock deliveryClock(@Value("${triage.clock.fixed-instant:}") String fixedInstant) {
        ZoneId zone = ZoneId.of("Europe/Kyiv");
        return fixedInstant.isBlank() ? Clock.system(zone) : Clock.fixed(Instant.parse(fixedInstant), zone);
    }
}
