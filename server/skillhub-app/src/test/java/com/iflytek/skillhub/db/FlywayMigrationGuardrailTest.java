package com.iflytek.skillhub.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class FlywayMigrationGuardrailTest {

    // V<major>__ or V<major>_<minor>__. Minor versions exist only where CHEERY placed upstream scripts
    // after Fork scripts that already shipped with the same major number (see docs/cheery).
    private static final Pattern VERSIONED_MIGRATION_PATTERN =
            Pattern.compile("^V(?<major>\\d+)(?:_(?<minor>\\d+))?__(?<description>.+)\\.(sql|java)$");

    /** First major version reserved for new Fork migrations (AGENTS.md, CHEERY section). */
    private static final int FORK_RANGE_START = 10000;

    @Test
    void versionedMigrations_mustUseUniqueVersions() throws IOException {
        Map<String, List<String>> versions = new LinkedHashMap<>();

        for (Path file : migrationFiles()) {
            Matcher matcher = VERSIONED_MIGRATION_PATTERN.matcher(file.getFileName().toString());
            if (!matcher.matches()) {
                continue;
            }
            String version = Integer.parseInt(matcher.group("major"))
                    + (matcher.group("minor") == null ? "" : "." + Integer.parseInt(matcher.group("minor")));
            versions.computeIfAbsent(version, ignored -> new ArrayList<>())
                    .add(relativeToRepo(file));
        }

        List<String> duplicates = versions.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> "V" + entry.getKey() + " -> " + entry.getValue())
                .toList();

        assertThat(duplicates).isEmpty();
    }

    @Test
    void versionedMigrations_mustRemainContiguous() throws IOException {
        List<Integer> sharedMajors = new ArrayList<>();
        List<Integer> forkMajors = new ArrayList<>();
        Map<Integer, List<Integer>> minors = new LinkedHashMap<>();
        for (Path file : migrationFiles()) {
            Matcher matcher = VERSIONED_MIGRATION_PATTERN.matcher(file.getFileName().toString());
            if (!matcher.matches()) {
                continue;
            }
            int major = Integer.parseInt(matcher.group("major"));
            if (matcher.group("minor") != null) {
                minors.computeIfAbsent(major, ignored -> new ArrayList<>()).add(Integer.parseInt(matcher.group("minor")));
            } else if (major >= FORK_RANGE_START) {
                forkMajors.add(major);
            } else {
                sharedMajors.add(major);
            }
        }

        List<String> gaps = new ArrayList<>();
        gaps.addAll(contiguityGaps("V", sharedMajors, 1));
        gaps.addAll(contiguityGaps("V", forkMajors, FORK_RANGE_START));
        minors.forEach((major, values) -> {
            if (!sharedMajors.contains(major) && !forkMajors.contains(major)) {
                gaps.add("V" + major + "_x has no V" + major + " base migration");
            }
            gaps.addAll(contiguityGaps("V" + major + "_", values, 1));
        });

        assertThat(gaps).isEmpty();
    }

    @Test
    void upstreamScriptsMovedBehindForkV135_mustKeepTheirOrder() throws IOException {
        List<String> moved = migrationFiles().stream()
                .map(path -> path.getFileName().toString())
                .map(VERSIONED_MIGRATION_PATTERN::matcher)
                .filter(Matcher::matches)
                .filter(match -> "135".equals(match.group("major")) && match.group("minor") != null)
                .sorted(Comparator.comparingInt(match -> Integer.parseInt(match.group("minor"))))
                .map(match -> match.group().substring(match.start("description")))
                .toList();

        assertThat(moved).containsExactly(
                "login_connection_secret_versions.sql",
                "explicit_namespace_token_grants.sql",
                "directory_connection_scim_users.sql",
                "skill_ownership_columns.sql",
                "skill_handover_request.sql",
                "application_ownership_revision.sql",
                "skill_ownership_conversion.sql",
                "close_finished_ownership_conversions.sql");
    }

    private static List<String> contiguityGaps(String prefix, List<Integer> values, int first) {
        List<Integer> sorted = values.stream().sorted().toList();
        List<String> gaps = new ArrayList<>();
        for (int index = 0; index < sorted.size(); index++) {
            int expected = first + index;
            if (sorted.get(index) != expected) {
                gaps.add("expected " + prefix + expected + " but found " + prefix + sorted.get(index));
            }
        }
        return gaps;
    }

    @Test
    void migrationFiles_mustMatchFlywayVersionedNaming() throws IOException {
        List<String> invalidFiles = migrationFiles().stream()
                .map(path -> path.getFileName().toString())
                .filter(name -> !VERSIONED_MIGRATION_PATTERN.matcher(name).matches())
                .sorted()
                .toList();

        assertThat(invalidFiles).isEmpty();
    }

    @Test
    void systemAccountMigration_mustNotPromoteUsersWithApiTokens() throws IOException {
        String migration = Files.readString(migrationPath("V43__user_account_system_account.sql"));

        assertThat(migration).contains("FROM api_token");
        assertThat(migration).contains("api_token.user_id = user_account.id");
    }

    @Test
    void systemAccountMigration_mustNotPromoteUsersWithRolesOrNamespaceMemberships() throws IOException {
        String migration = Files.readString(migrationPath("V43__user_account_system_account.sql"));

        assertThat(migration).contains("FROM user_role_binding");
        assertThat(migration).contains("user_role_binding.user_id = user_account.id");
        assertThat(migration).contains("FROM namespace_member");
        assertThat(migration).contains("namespace_member.user_id = user_account.id");
    }

    @Test
    void systemAccountMigration_mustPromoteLegacyBuiltinPublisherSafely() throws IOException {
        String migration = Files.readString(migrationPath("V43__user_account_system_account.sql"));

        assertThat(migration).contains("SkillHub Built-in Publisher");
        assertThat(migration).contains("builtin-skill-publisher@example.invalid");
        assertThat(migration).contains("legacy_namespace.slug = 'global'");
        assertThat(migration).contains("legacy_member.role = 'OWNER'");
        assertThat(migration).contains("bad_member.user_id = user_account.id");
        assertThat(migration).contains("bad_namespace.slug <> 'global'");
    }

    private List<Path> migrationFiles() throws IOException {
        Path mainSources = repoRoot().resolve("server/skillhub-app/src/main");
        List<Path> files = new ArrayList<>();
        addMigrationFiles(mainSources.resolve("resources/db/migration"), ".sql", files);
        addMigrationFiles(mainSources.resolve("java/db/migration"), ".java", files);
        return files;
    }

    private void addMigrationFiles(Path root, String suffix, List<Path> files) throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var stream = Files.list(root)) {
            stream.filter(path -> path.getFileName().toString().endsWith(suffix))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .forEachOrdered(files::add);
        }
    }

    private Path repoRoot() {
        return Path.of("").toAbsolutePath().getParent().getParent();
    }

    private String relativeToRepo(Path file) {
        return repoRoot().relativize(file).toString();
    }

    private Path migrationPath(String fileName) {
        return repoRoot()
                .resolve("server")
                .resolve("skillhub-app")
                .resolve("src/main/resources/db/migration")
                .resolve(fileName);
    }
}
