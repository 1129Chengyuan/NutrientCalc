package com.engine.nutrition;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the Nutrition Calculation Service.
 * <p>
 * Spring Boot auto-configures:
 * <ul>
 *   <li>RabbitMQ connection via {@code spring.rabbitmq.*} properties</li>
 *   <li>PostgreSQL DataSource via {@code spring.datasource.*} properties</li>
 *   <li>Hibernate DDL auto-update for JPA entity schema management</li>
 * </ul>
 */
@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
