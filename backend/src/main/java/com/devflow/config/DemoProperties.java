package com.devflow.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Demo seed settings ({@code devflow.demo}).
 *
 * <p>Only the {@code dev} profile switches this on. The point of the seed is that
 * {@code ./mvnw spring-boot:run} produces an app with something in it - six
 * repositories, forty-odd pull requests, real analyses and a few weeks of rolled-up
 * history - with no Docker, no Postgres, no GitHub app and no API keys. An empty
 * dashboard cannot be evaluated, and "click these fourteen things first" is not an
 * evaluation either.
 *
 * <p>The three email addresses are the cast, and they are matched by value against
 * the authors in {@code MockGitHubClient}'s fixtures: whoever wrote the mock pull
 * requests becomes a real {@code User} row, and these three of them get the three
 * roles the UI distinguishes. Changing an address here without changing
 * {@code mock-data/authors.json} produces a working app whose seeded admin has
 * authored nothing - not broken, just duller.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "devflow.demo")
public class DemoProperties {

    /**
     * Whether to seed on startup. Off unless a profile turns it on, so
     * {@code prod} can never write demo rows into a real database.
     */
    private boolean enabled = false;

    /** The seeded ADMIN - sees every repository in the organisation, plus the audit log. */
    private String adminEmail = "admin@devflow.dev";

    /** The seeded DEVELOPER - can connect repositories and trigger analyses. */
    private String developerEmail = "dev@devflow.dev";

    /** The seeded VIEWER - read-only, which is worth having a login for to check the gates. */
    private String viewerEmail = "viewer@devflow.dev";

    /**
     * The password every seeded account shares.
     *
     * <p>A fixture rather than a secret, and the login screen prints it on purpose:
     * these accounts only exist in an in-memory database that is discarded when the
     * process stops. It is a property rather than a constant so that the value the
     * seeder encodes and the value the UI advertises come from one place. The reason
     * it is safe to have a default at all - unlike {@code devflow.ai.api-key}, which
     * deliberately has none - is that a default here unlocks nothing: it is only ever
     * used to hash a password for a row this same code just invented.
     */
    private String password = "password123";

    /**
     * How many of the mock repositories to connect. Capped by however many the
     * fixtures actually contain, so a larger number is a ceiling and not an error.
     */
    private int repositories = 6;

    /**
     * How many pull requests to import in total, across the repositories.
     *
     * <p>A budget rather than a target: the fixtures hold a fixed set, and this
     * stops the seed short when a smaller demo is wanted. Analysis is the expensive
     * part of the seed, so this is the knob that moves startup time.
     */
    private int pullRequests = 42;

    /**
     * Whether to run the analyzer over the imported pull requests.
     *
     * <p>On, because the scores, findings and vulnerability counts every screen is
     * built around come from it - with this off the app has data and no verdicts.
     * Worth turning off when the interest is startup time rather than the UI.
     */
    private boolean analyze = true;

    /**
     * Whether to backfill {@code developer_metrics} after analysis.
     *
     * <p>The Team and Analytics pages read rolled-up windows rather than live counts,
     * so without this they are empty next to a dashboard full of data - the confusing
     * state, which is why it defaults on.
     */
    private boolean rollup = true;
}
