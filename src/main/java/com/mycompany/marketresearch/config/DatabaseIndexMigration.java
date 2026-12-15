package com.mycompany.marketresearch.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class DatabaseIndexMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DatabaseIndexMigration.class);
    private final JdbcTemplate jdbcTemplate;

    public DatabaseIndexMigration(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.statistics "
                    + "WHERE table_schema = DATABASE() "
                    + "AND table_name = 'market_research_items' "
                    + "AND index_name = 'uk_mr_provider_url_hash'",
                    Integer.class);
            if (count != null && count > 0) {
                jdbcTemplate.execute("ALTER TABLE market_research_items DROP INDEX uk_mr_provider_url_hash");
                log.info("Dropped legacy unique index uk_mr_provider_url_hash on market_research_items");
            }
        } catch (Exception ex) {
            log.debug("Index migration skipped or already applied: {}", ex.getMessage());
        }
    }
}
