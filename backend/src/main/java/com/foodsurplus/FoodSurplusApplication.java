package com.foodsurplus;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.foodsurplus.matching.MatchingProperties;

@SpringBootApplication
@EnableConfigurationProperties(MatchingProperties.class)
public class FoodSurplusApplication {

    public static void main(String[] args) {
        // PostgreSQL JDBC sends the JVM time zone when it opens a connection.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(FoodSurplusApplication.class, args);
    }
}
