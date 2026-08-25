package com.devflow.ai;

import java.util.Map;

/**
 * What the reviewer knows about the fifteen security rules in
 * {@link com.devflow.analysis.rule.SecurityRuleCatalog}.
 *
 * <p>Split from {@link CodeInsights} the same way the rules themselves are split, and
 * for the same reason: security advice is written differently. A quality finding is a
 * suggestion, and the explanation can afford to hedge. A security finding is a
 * statement about what an attacker can do, so the text leads with the failure mode
 * and says plainly what has to happen first - which for a leaked credential is
 * rotation, not deletion.
 *
 * <p>Nothing here is a real credential. The examples use obviously-truncated shapes
 * because a realistic-looking key in a code sample is how a scanner ends up with a
 * false positive on its own documentation.
 */
final class SecurityInsights {

    private SecurityInsights() {
    }

    static void register(Map<String, RuleInsight> insights) {

        insights.put("DF-SEC-001", RuleInsight.of(
                """
                A live cloud key in source is not a weakness an attacker has to find a path \
                to - it is the path. Everyone with read access to the repository has it, and \
                so does every fork, every CI log that printed the file and every laptop \
                backup. Bots scrape public commits for exactly this string shape and act on \
                it in minutes, usually by starting compute somebody else pays for.""",
                """
                Treat the key as already compromised. Rotate it at the provider first, then \
                remove it from the source - removing it without rotating leaves a working \
                key in the git history, which is public too.""",
                """
                // before
                private static final String ACCESS_KEY = "AKIA…";
                private static final String SECRET = "wJalr…";

                // after - resolved at runtime, absent from the repository
                @Value("${aws.access-key}")
                private String accessKey;

                // better - no key at all. Let the SDK use the instance role:
                // DefaultCredentialsProvider picks up the IAM role on EC2/ECS/EKS.""",
                95));

        insights.put("DF-SEC-002", RuleInsight.of(
                """
                A private key is the whole of an identity, not one factor of it. Whoever \
                holds it can decrypt captured traffic, sign as this service or open a \
                session as it, and none of that appears in a log as a failed attempt, \
                because none of it fails. Git makes it permanent: deleting the file in a \
                later commit leaves it fully readable in history.""",
                """
                Generate a replacement, deploy that, revoke the old key, and only then \
                remove the file. Rewriting history afterwards is worth doing but it is not \
                the fix - anyone who already cloned has the key regardless.""",
                """
                # keep them out by default
                echo '*.pem'  >> .gitignore
                echo '*.key'  >> .gitignore
                echo 'id_rsa' >> .gitignore

                # supply the real one at runtime, never through the image or the repo
                docker run -v /run/secrets/tls:/secrets:ro …   # or a secrets manager""",
                97));

        insights.put("DF-SEC-003", RuleInsight.of(
                """
                The value being a development password is not much comfort: this is the line \
                that gets copied when the code is promoted. The pattern that causes real \
                incidents is rarely a deliberate leak - it is a placeholder nobody removed, \
                in a file nobody re-read, that quietly became the production value.""",
                """
                Read it from the environment or from configuration, with a local default \
                that is obviously not a secret. If this is a test fixture, move it into the \
                test source tree so the distinction is structural rather than a comment.""",
                """
                // before
                String password = "admin123";

                // after
                @Value("${devflow.db.password}")
                private String password;          // env: DEVFLOW_DB_PASSWORD""",
                80));

        insights.put("DF-SEC-004", RuleInsight.of(
                """
                The token carries whatever the issuing service granted it, for as long as \
                nobody notices - and tokens are usually granted generously, because at the \
                time it was easier than working out the minimum. Unlike a password there is \
                no user to notice a strange login.""",
                """
                Revoke it at the issuer, then remove it. Replace it with a value read at \
                runtime, and if the service supports scoped tokens, issue the replacement \
                with only the permissions this code path actually uses.""",
                """
                // before
                private static final String TOKEN = "ghp_…";

                // after
                private final String token;       // injected from configuration
                """,
                92));

        insights.put("DF-SEC-005", RuleInsight.of(
                """
                The database receives one string and has no way to tell which parts you \
                wrote from which parts arrived from outside. A value of `' OR '1'='1` \
                turns a single-row lookup into the entire table; a semicolon turns it into a \
                second statement of the caller's choosing. This is the most-exploited class \
                of web vulnerability there has ever been, and it is entirely prevented by \
                the fix - not mitigated, prevented.""",
                """
                Bind the value as a parameter so it stays a value whatever it contains. \
                Escaping by hand is not an alternative: the escaping rules differ per \
                database, per column type and per character set, and getting it right \
                everywhere is strictly harder than not doing it at all.""",
                """
                // before - the value becomes part of the statement
                String sql = "SELECT * FROM users WHERE email = '" + email + "'";
                stmt.executeQuery(sql);

                // after - the value stays a value
                String sql = "SELECT id, email FROM users WHERE email = ?";
                try (PreparedStatement ps = connection.prepareStatement(sql)) {
                    ps.setString(1, email);
                    …
                }

                // JPA, same principle
                em.createQuery("select u from User u where u.email = :email")
                  .setParameter("email", email);""",
                93));

        insights.put("DF-SEC-006", RuleInsight.of(
                """
                MD5 and SHA-1 both have practical collision attacks, so a matching digest no \
                longer proves the input was the same. For passwords they are worse than \
                broken, they are fast - and fast is precisely the wrong property. Commodity \
                hardware tries billions of candidates a second against them, so a leaked \
                table of MD5 password hashes is a leaked table of passwords.""",
                """
                For integrity, SHA-256 or better. For passwords, a deliberately slow salted \
                KDF - bcrypt, scrypt or Argon2 - and never a general-purpose hash, however \
                modern.""",
                """
                // passwords
                PasswordEncoder encoder = new BCryptPasswordEncoder(12);
                String stored = encoder.encode(raw);
                boolean ok = encoder.matches(raw, stored);

                // integrity
                MessageDigest.getInstance("SHA-256");""",
                92));

        insights.put("DF-SEC-007", RuleInsight.of(
                """
                ECB encrypts identical plaintext blocks to identical ciphertext blocks, so \
                the structure of the data survives encryption and is visible without any \
                key at all - the classic demonstration is an encrypted bitmap you can still \
                recognise. DES and RC4 fail differently: the key is too small, or the cipher \
                is simply broken.""",
                """
                AES-256 in GCM, or ChaCha20-Poly1305. Use a unique nonce per message, never \
                a fixed one, and keep the authentication tag - an unauthenticated ciphertext \
                can be modified in transit in ways that decrypt cleanly.""",
                """
                byte[] nonce = new byte[12];
                new SecureRandom().nextBytes(nonce);          // fresh every message

                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
                byte[] ciphertext = cipher.doFinal(plaintext);
                // store nonce alongside the ciphertext; it is not a secret""",
                93));

        insights.put("DF-SEC-008", RuleInsight.of(
                """
                A trust-everything manager turns TLS into an expensive no-op. The connection \
                is still encrypted - to whoever answered. Anyone on the path, a hostile \
                access point or a compromised proxy, can present their own certificate and \
                then read and rewrite every request and response. The usual reason this \
                appears is a self-signed certificate in staging, and the usual outcome is \
                that it ships.""",
                """
                Trust the one certificate rather than all of them: put the staging CA in a \
                truststore and point the client at that. The code stays honest and the \
                production path keeps its guarantees.""",
                """
                # import the staging CA once
                keytool -importcert -alias staging-ca -file staging-ca.pem \\
                        -keystore truststore.p12 -storetype PKCS12

                # then point the JVM at it - no code change, no disabled verification
                -Djavax.net.ssl.trustStore=truststore.p12 \\
                -Djavax.net.ssl.trustStoreType=PKCS12""",
                96));

        insights.put("DF-SEC-009", RuleInsight.of(
                """
                Handing a built string to a shell gives the caller the shell, not just the \
                command. `;`, `&&`, backticks and `$()` all mean something \
                before your program ever sees them, so one metacharacter in an input is \
                arbitrary code execution as the service account.""",
                """
                Do not involve a shell at all. Pass an argument array so the operating system \
                execs the binary directly and every argument stays one argument. Validate \
                anything that came from outside against an allow-list rather than trying to \
                strip dangerous characters.""",
                """
                // before - one semicolon and this is somebody else's command
                Runtime.getRuntime().exec("git log --author=" + author);

                // after - arguments stay arguments, no shell in the path
                new ProcessBuilder("git", "log", "--author=" + author)
                        .directory(repoDir)
                        .start();""",
                94));

        insights.put("DF-SEC-010", RuleInsight.of(
                """
                A wildcard origin combined with credentials asks the browser to hand a \
                logged-in user's cookies to any site that asks for them, and to let that \
                site read the reply. That is the mechanism behind the classic "followed a \
                link, money moved" bug: the request carries the real session, so every \
                authorisation check passes.""",
                """
                List the origins you actually serve, from configuration so they differ per \
                environment. If you genuinely need `*`, you must not also allow \
                credentials - the specification forbids the combination, and browsers \
                enforce it, so code that sets both is code that does not work.""",
                """
                CorsConfiguration config = new CorsConfiguration();
                config.setAllowedOrigins(properties.getAllowedOrigins());   // from config
                config.setAllowCredentials(true);
                // not: config.addAllowedOrigin("*") with credentials""",
                88));

        insights.put("DF-SEC-011", RuleInsight.of(
                """
                `java.util.Random` is a linear congruential generator with a 48-bit \
                seed: observe a couple of outputs and every future value is computable. \
                Behind a token, a password-reset link or a session id, that means an \
                attacker does not have to guess - they calculate.""",
                """
                `SecureRandom` for anything a user should not be able to predict. \
                `Random` is still right for jitter, sampling and test data, so this is \
                about which of the two, not about avoiding one.""",
                """
                byte[] raw = new byte[32];
                new SecureRandom().nextBytes(raw);
                String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);""",
                90));

        insights.put("DF-SEC-012", RuleInsight.of(
                """
                Deserialising bytes you do not control into an arbitrary type lets the input \
                choose which classes get constructed. Some classes do useful work while \
                being built or torn down, and chaining those together reaches code \
                execution. The payloads for common libraries are published tooling, not \
                research - this is a two-command attack.""",
                """
                Deserialise into one known target type and reject anything else. In Jackson \
                that means never enabling default typing on untrusted input; with Java \
                serialisation it means not using it across a trust boundary at all.""",
                """
                // before - the document decides what gets built
                mapper.enableDefaultTyping();
                Object payload = mapper.readValue(body, Object.class);

                // after - the code decides
                PayloadDto payload = mapper.readValue(body, PayloadDto.class);""",
                90));

        insights.put("DF-SEC-013", RuleInsight.of(
                """
                A filename that arrived from outside can contain `../`, and the \
                filesystem will walk out of the directory you meant without complaint. That \
                reads `/etc/passwd`, or - more usefully to an attacker - this \
                application's own configuration, including whatever secrets it holds.""",
                """
                Resolve and normalise the path, then check it is still inside the intended \
                root before opening it. Reject rather than sanitise: a stripped `../` \
                can be re-encoded, and the list of encodings is longer than it looks.""",
                """
                Path root = baseDir.toRealPath();
                Path target = root.resolve(userInput).normalize();
                if (!target.startsWith(root)) {
                    throw ApiException.badRequest("Path outside the allowed directory");
                }
                return Files.readAllBytes(target);""",
                88));

        insights.put("DF-SEC-014", RuleInsight.of(
                """
                Logs travel to places the data itself is not allowed: aggregation services, \
                support tickets, screenshots in chat, and retention windows measured in \
                years. A credential in a log line is a copy of the secret sitting in a \
                system built for broad read access and no rotation.""",
                """
                Log the identifier, never the credential. If you need to correlate across \
                lines, log a hash or the last four characters - enough to match, not enough \
                to use.""",
                """
                // before
                log.info("Login attempt {} / {}", email, password);

                // after
                log.info("Login attempt for {}", email);""",
                82));

        insights.put("DF-SEC-015", RuleInsight.of(
                """
                An XML parser with external entities enabled fetches whatever the document \
                tells it to - a local file, or a URL inside your network that is not \
                reachable from outside. From one parsed document that is both file \
                disclosure and a request forged from a trusted position.""",
                """
                Disable DTDs on every parser factory you construct. It is one feature flag \
                and it removes the entire class of attack, including the denial-of-service \
                variants that expand entities exponentially.""",
                """
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
                factory.setXIncludeAware(false);""",
                93));
    }
}
