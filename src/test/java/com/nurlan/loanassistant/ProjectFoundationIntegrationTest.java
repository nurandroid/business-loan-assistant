package com.nurlan.loanassistant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class ProjectFoundationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.12")
                    .withDatabaseName("business_loan_assistant")
                    .withUsername("test_user")
                    .withPassword("test_password");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void startsContextAndMigratesProjectMetadata() {
        String projectName = jdbcTemplate.queryForObject(
                "SELECT metadata_value FROM project_metadata WHERE metadata_key = ?",
                String.class,
                "project_name");

        assertThat(projectName).isEqualTo("business-loan-assistant");
        Integer metadataRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM project_metadata WHERE metadata_key = ?",
                Integer.class,
                "project_name");
        assertThat(metadataRows).isEqualTo(1);
    }
}
