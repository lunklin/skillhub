package com.iflytek.skillhub.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iflytek.skillhub.support.PostgresTestImage;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

class ManagedV132MigrationTest {
    private static final String DEFAULT = "classpath:db/migration";
    private static final String MANAGED = "classpath:db/managed-v132";
    private static final String HISTORY = "SELECT * FROM flyway_schema_history ORDER BY installed_rank";

    @Test
    void preservesBothV132HistoriesAndExistingReviewMarkers() {
        try (var postgres = new PostgreSQLContainer<>(PostgresTestImage.name())) {
            postgres.start();
            var admin = new JdbcTemplate(dataSource(postgres, postgres.getDatabaseName()));
            admin.execute("CREATE DATABASE managed_release");
            admin.execute("CREATE DATABASE default_release");

            var managedTail = verifyUpgrade(dataSource(postgres, "managed_release"), MANAGED, DEFAULT,
                    "132", "V132__managed_skill_submission.sql", 541678036, true);
            var defaultTail = verifyUpgrade(dataSource(postgres, "default_release"), DEFAULT, MANAGED,
                    "134", "V132__governance_asset_version_relations.sql", 1457683211, false);
            assertThat(managedTail).isEqualTo(defaultTail);
        }
    }

    private static List<Map<String, Object>> verifyUpgrade(
            DriverManagerDataSource source, String location, String wrongLocation,
            String oldTarget, String oldScript, int checksum, boolean managed) {
        var jdbc = new JdbcTemplate(source);
        Flyway.configure().dataSource(source).locations(location).target(oldTarget).load().migrate();
        List<Map<String, Object>> previous = jdbc.queryForList(HISTORY);
        assertThat(previous.get(131)).containsEntry("version", "132").containsEntry("script", oldScript)
                .containsEntry("checksum", checksum).containsEntry("success", true);

        long review = insertReview(jdbc);
        if (managed) {
            jdbc.update("UPDATE review_task SET managed_submission=true WHERE id=?", review);
        }

        var wrong = Flyway.configure().dataSource(source).locations(wrongLocation).load();
        assertThatThrownBy(wrong::migrate).isInstanceOf(FlywayValidateException.class)
                .hasMessageContaining("Migration checksum mismatch for migration version 132");
        assertThat(jdbc.queryForList(HISTORY)).isEqualTo(previous);

        var upgrade = Flyway.configure().dataSource(source).locations(location).target("135").load();
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(managed ? 4 : 1);
        upgrade.validate();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        List<Map<String, Object>> history = jdbc.queryForList(HISTORY);
        assertThat(history.subList(0, previous.size())).isEqualTo(previous);
        if (managed) {
            assertThat(history.get(132)).containsEntry("version", "132.1").containsEntry("checksum", 1457683211);
        }

        var latest = Flyway.configure().dataSource(source).locations(location).load();
        latest.migrate();
        latest.validate();
        assertThat(latest.info().pending()).isEmpty();
        assertThat(latest.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForList(HISTORY).subList(0, history.size())).isEqualTo(history);
        var tail = jdbc.queryForList("""
                SELECT version, script, checksum FROM flyway_schema_history
                WHERE installed_rank > ? ORDER BY installed_rank
                """, history.getLast().get("installed_rank"));
        assertThat(tail).extracting(row -> row.get("version"))
                .startsWith("135.1", "135.2", "135.3", "135.4", "135.5", "135.6", "135.7", "135.8", "136")
                .contains("159");
        assertThat(jdbc.queryForObject("SELECT managed_submission FROM review_task WHERE id=?", Boolean.class, review))
                .isEqualTo(managed);
        assertThat(jdbc.queryForObject("SELECT to_regclass('governance_asset_version_edge')::text", String.class))
                .isEqualTo("governance_asset_version_edge");
        assertThat(jdbc.queryForObject("SELECT to_regclass('governance_deleted_skill_version')::text", String.class))
                .isEqualTo("governance_deleted_skill_version");
        return tail;
    }

    private static long insertReview(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO user_account(id,display_name) VALUES ('migration-owner','Migration owner')");
        long namespace = jdbc.queryForObject("""
                INSERT INTO namespace(slug,display_name,type,created_by)
                VALUES ('migration-team','Migration team','TEAM','migration-owner') RETURNING id
                """, Long.class);
        long skill = jdbc.queryForObject("""
                INSERT INTO skill(namespace_id,slug,owner_id,display_name,summary,visibility)
                VALUES (?,'migration-skill','migration-owner','Migration skill','Before upgrade','NAMESPACE_ONLY')
                RETURNING id
                """, Long.class, namespace);
        long version = jdbc.queryForObject("""
                INSERT INTO skill_version(skill_id,version,status) VALUES (?,'1.0.0','PENDING_REVIEW') RETURNING id
                """, Long.class, skill);
        return jdbc.queryForObject("""
                INSERT INTO review_task(skill_version_id,skill_id,skill_version,namespace_id,subject_type,subject_id,
                                        subject_version_id,subject_version,submitted_by)
                VALUES (?,?,'1.0.0',?,'SKILL_VERSION',?,?,'1.0.0','migration-owner') RETURNING id
                """, Long.class, version, skill, namespace, skill, version);
    }

    private static DriverManagerDataSource dataSource(PostgreSQLContainer<?> postgres, String database) {
        return new DriverManagerDataSource("jdbc:postgresql://%s:%d/%s".formatted(
                postgres.getHost(), postgres.getMappedPort(5432), database), postgres.getUsername(), postgres.getPassword());
    }
}
