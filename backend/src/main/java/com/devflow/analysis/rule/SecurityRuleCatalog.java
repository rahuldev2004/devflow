package com.devflow.analysis.rule;

import com.devflow.analysis.AnalysisRule;
import com.devflow.entity.FindingCategory;
import com.devflow.entity.Severity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The security rules (blueprint section 8), declared as data.
 *
 * <p>Each {@code @Bean} here is one rule. The engine injects
 * {@code List<AnalysisRule>} and picks all of them up, so adding a check means
 * adding one method - and because they are ordinary beans, each is still
 * constructible in isolation for a test.
 *
 * <p>Three things are worth knowing before editing this file.
 *
 * <p><b>The patterns are detectors, not secrets.</b> {@code AKIA[0-9A-Z]{16}}
 * matches the <em>shape</em> of an AWS key id; there is no credential anywhere in
 * this file.
 *
 * <p><b>Exclusions matter as much as patterns.</b> A credential rule with no
 * exclusions fires on {@code password = request.getPassword()} and on every test
 * fixture in the repository, and a rule that cries wolf gets muted - at which
 * point it protects nothing. Every rule below that could plausibly match
 * legitimate code carries the exclusions that keep it honest, and
 * {@code pathExclusion} keeps the credential rules out of test trees.
 *
 * <p><b>Confidence is not decoration.</b> A rule that saw a private-key header is
 * certain; one that inferred SQL concatenation from a {@code +} next to the word
 * {@code select} is guessing, and says so. The UI sorts by it and the AI layer
 * hedges its wording accordingly, so an over-stated number does real damage.
 */
@Configuration
public class SecurityRuleCatalog {

    /**
     * Test trees, fixtures and samples. Credentials there are props, and
     * {@code password123} in a fixture is not an incident.
     */
    private static final Pattern NON_PRODUCTION_PATH = Pattern.compile(
            "(?i)(?:^|/)(?:test|tests|spec|specs|__tests__|__mocks__|fixtures?|mock-?data|examples?|samples?|demo)s?/");

    /**
     * Values that look like credentials but are placeholders: environment lookups,
     * template holes, and the words people write when they mean "fill this in".
     */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)(?:getenv|System\\.getenv|process\\.env|os\\.environ|\\$\\{|\\{\\{|@Value|<[^>]+>"
                    + "|changeme|change_me|placeholder|example|dummy|redacted|xxxx|\\*{3,}"
                    + "|your[_-]?(?:\\w+[_-])*(?:key|token|secret|password|id)"
                    + "|[_-]here\\b|todo|fixme|null|None|undefined)");

    @Bean
    public AnalysisRule hardcodedCloudCredentialRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-001")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("Hardcoded cloud access key")
                .title("Remove the hardcoded cloud credential")
                .message("`%s` has the shape of a live cloud access key. Anything committed to "
                        + "git is permanent: rewriting history does not remove it from forks, "
                        + "clones, or the platform's own caches.")
                .suggestion("Rotate this key now - assume it is compromised - then read it from "
                        + "the environment or a secrets manager (AWS Secrets Manager, Vault, "
                        + "GitHub Actions secrets) at runtime.")
                .patterns(List.of(
                        Pattern.compile("\\b(A(?:KIA|SIA|IDA|ROA|IPA|NPA|NVA)[0-9A-Z]{16})\\b"),
                        Pattern.compile("(?i)aws.{0,24}?(?:secret|private).{0,24}?['\"]([A-Za-z0-9/+=]{40})['\"]"),
                        Pattern.compile("(?i)\\b(AIza[0-9A-Za-z_-]{35})\\b"),
                        Pattern.compile("(?i)service_account.{0,40}?private_key")))
                .exclusions(List.of(PLACEHOLDER))
                .pathExclusion(NON_PRODUCTION_PATH)
                // Comments included: a commented-out key is in the history either way.
                .includeComments(true)
                .confidence(95)
                .effortMinutes(45)
                .cweId("CWE-798")
                .owaspCategory("A07:2021 Identification and Authentication Failures")
                .vulnerabilityType("Hardcoded credential")
                .cvssScore(9.1)
                .build());
    }

    @Bean
    public AnalysisRule committedPrivateKeyRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-002")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("Private key material in the repository")
                .title("Remove the committed private key")
                .message("This file contains a PEM private-key header (`%s`). Whoever can read "
                        + "the repository can now impersonate whatever this key authenticates.")
                .suggestion("Revoke and reissue the key pair, delete the file, and add its path "
                        + "to .gitignore. Keys belong in a secrets manager or in the deployment "
                        + "environment, never in version control.")
                .patterns(List.of(
                        Pattern.compile("(-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP |ENCRYPTED )?PRIVATE KEY-----)")))
                .includeComments(true)
                .confidence(99)
                .effortMinutes(60)
                .maxMatchesPerFile(1)
                .cweId("CWE-798")
                .owaspCategory("A02:2021 Cryptographic Failures")
                .vulnerabilityType("Exposed private key")
                .cvssScore(9.8)
                .build());
    }

    @Bean
    public AnalysisRule hardcodedPasswordRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-003")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("Password or secret assigned a literal value")
                .title("Move this secret out of the source")
                .message("A credential is assigned a literal value here (`%s`). Everyone with "
                        + "repository access has it, rotating it needs a deploy, and it will "
                        + "differ per environment sooner or later.")
                .suggestion("Read it from configuration - an environment variable, @Value, or a "
                        + "secrets manager - and keep the literal out of git entirely.")
                .patterns(List.of(
                        Pattern.compile("(?i)\\b(?:password|passwd|pwd|secret|api[_-]?key|apikey"
                                + "|access[_-]?token|auth[_-]?token|client[_-]?secret|private[_-]?key)"
                                + "\\s*[:=]\\s*[\"']([^\"'\\s]{6,})[\"']"),
                        Pattern.compile("(?i)\\b(?:setPassword|withPassword|setSecret)\\s*\\(\\s*[\"']([^\"']{6,})[\"']")))
                // PLACEHOLDER only. Exclusions for "assigned from a call" and "this is
                // a password check, not a password" were here and were removed once the
                // probe showed they could never fire: both patterns require a quoted
                // literal immediately after the assignment, which is precisely the case
                // those exclusions described the absence of. A dead exclusion is not
                // free - it is a suppression waiting to surprise whoever widens a
                // pattern later.
                .exclusions(List.of(PLACEHOLDER))
                .pathExclusion(NON_PRODUCTION_PATH)
                .includeComments(true)
                .confidence(70)
                .effortMinutes(30)
                .cweId("CWE-259")
                .owaspCategory("A07:2021 Identification and Authentication Failures")
                .vulnerabilityType("Hardcoded credential")
                .cvssScore(7.5)
                .build());
    }

    @Bean
    public AnalysisRule hardcodedApiTokenRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-004")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("Hardcoded third-party API token")
                .title("Revoke and remove the embedded API token")
                .message("`%s` matches a known token format issued by a third-party service. "
                        + "These are usually long-lived and often carry write access.")
                .suggestion("Revoke the token in the issuing service first, then re-read it from "
                        + "the environment. Revoking comes first: removing the line does not "
                        + "invalidate a token that is already in the git history.")
                .patterns(List.of(
                        // GitHub personal access / OAuth / app tokens.
                        Pattern.compile("\\b(gh[pousr]_[A-Za-z0-9]{36,})\\b"),
                        Pattern.compile("\\b(github_pat_[A-Za-z0-9_]{22,})\\b"),
                        // Slack.
                        Pattern.compile("\\b(xox[baprs]-[A-Za-z0-9-]{10,})\\b"),
                        // Stripe live keys - test keys are deliberately not matched.
                        Pattern.compile("\\b((?:sk|rk)_live_[A-Za-z0-9]{20,})\\b"),
                        // Anthropic / OpenAI style.
                        Pattern.compile("\\b(sk-(?:ant-)?[A-Za-z0-9_-]{24,})\\b"),
                        // A signed JWT sitting in source is a credential like any other.
                        Pattern.compile("\\b(eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,})\\b")))
                .exclusions(List.of(PLACEHOLDER))
                .pathExclusion(NON_PRODUCTION_PATH)
                .includeComments(true)
                .confidence(93)
                .effortMinutes(30)
                .cweId("CWE-798")
                .owaspCategory("A07:2021 Identification and Authentication Failures")
                .vulnerabilityType("Hardcoded credential")
                .cvssScore(8.6)
                .build());
    }

    @Bean
    public AnalysisRule sqlInjectionRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-005")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("SQL assembled by string concatenation")
                .title("Parameterise this query")
                .message("A SQL statement is being built by joining strings (`%s`). If any part "
                        + "of it comes from a request, a caller can end the string early and "
                        + "append their own SQL.")
                .suggestion("Use bound parameters: PreparedStatement with `?`, a named parameter "
                        + "in JPQL, or your ORM's query builder. Concatenation cannot be made "
                        + "safe by escaping - the driver has to know which part is data.")
                .patterns(List.of(
                        Pattern.compile("(?i)(?:executeQuery|executeUpdate|execute|createQuery"
                                + "|createNativeQuery|prepareStatement|rawQuery|query)\\s*\\(\\s*"
                                + "[\"'][^\"']*\\b(?:select|insert|update|delete)\\b[^\"']*[\"']\\s*\\+"),
                        Pattern.compile("(?i)[\"'][^\"']*\\b(?:select\\s+|insert\\s+into\\s+|update\\s+\\w+\\s+set"
                                + "|delete\\s+from\\s+)[^\"']*[\"']\\s*\\+\\s*\\w"),
                        // Template interpolation straight into SQL: Kotlin, JS, Python f-strings.
                        Pattern.compile("(?i)\\b(?:select|insert\\s+into|update|delete\\s+from)\\b[^;\"']*"
                                + "(?:\\$\\{\\w|\\{\\w+\\}|%s\\b)"),
                        Pattern.compile("(?i)\\bf[\"'][^\"']*\\b(?:select|insert|update|delete)\\b[^\"']*\\{")))
                .exclusions(List.of(
                        // A logged query string is a different (lesser) problem, and
                        // DF-SEC-014 covers it.
                        Pattern.compile("(?i)(?:log(?:ger)?|console)\\s*\\.\\s*\\w+\\s*\\("),
                        // Concatenating a compile-time constant is just line wrapping.
                        Pattern.compile("\\+\\s*[\"']")))
                .confidence(80)
                .effortMinutes(25)
                .cweId("CWE-89")
                .owaspCategory("A03:2021 Injection")
                .vulnerabilityType("SQL injection")
                .cvssScore(9.3)
                .build());
    }

    @Bean
    public AnalysisRule weakHashAlgorithmRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-006")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("Broken hash algorithm")
                .title("Replace the broken hash algorithm")
                .message("`%s` is used here. Both MD5 and SHA-1 have practical collision "
                        + "attacks, and neither is acceptable for signatures, integrity checks "
                        + "or password storage.")
                .suggestion("Use SHA-256 or SHA-3 for integrity. For passwords use a deliberately "
                        + "slow KDF - bcrypt, scrypt or Argon2 - because a fast hash is exactly "
                        + "what makes offline cracking cheap.")
                .patterns(List.of(
                        // Not \b after the algorithm name: the commonest real call is
                        // DigestUtils.md5Hex(...), and there is no word boundary between
                        // "5" and "H". Excluding a following digit is what keeps
                        // "SHA-256" and "sha1024" out.
                        Pattern.compile("(?i)(?:MessageDigest\\.getInstance|hashlib\\.|crypto\\.createHash"
                                + "|DigestUtils\\.)\\s*\\(?\\s*[\"']?(MD2|MD4|MD5|SHA-?1)(?![0-9])"),
                        Pattern.compile("(?i)\\b(md5|sha1)\\s*\\(\\s*(?:password|passwd|pwd|secret|token)")))
                .exclusions(List.of(
                        // Non-cryptographic uses of MD5 are legitimate and common.
                        Pattern.compile("(?i)(?:checksum|etag|cache[_-]?key|fingerprint|dedupe"
                                + "|bucket|shard|non[_-]?crypto|content[_-]?hash)")))
                .confidence(85)
                .effortMinutes(40)
                .cweId("CWE-327")
                .owaspCategory("A02:2021 Cryptographic Failures")
                .vulnerabilityType("Weak cryptographic hash")
                .cvssScore(7.4)
                .build());
    }

    @Bean
    public AnalysisRule weakCipherRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-007")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("Weak or misconfigured cipher")
                .title("Replace the weak cipher configuration")
                .message("`%s` selects a cipher that is no longer safe. DES and RC4 are broken "
                        + "outright; ECB mode encrypts identical blocks identically, so patterns "
                        + "in the plaintext survive into the ciphertext.")
                .suggestion("Use AES-256 in GCM mode - authenticated encryption, so tampering is "
                        + "detected as well as prevented - with a unique random IV per message.")
                .patterns(List.of(
                        Pattern.compile("(?i)Cipher\\.getInstance\\s*\\(\\s*[\"']([^\"']*(?:DES|DESede|RC2|RC4|ARCFOUR|Blowfish|/ECB/)[^\"']*)[\"']"),
                        Pattern.compile("(?i)[\"'](AES/ECB/[A-Za-z0-9]+)[\"']"),
                        Pattern.compile("(?i)\\b(SSLv2|SSLv3|TLSv1(?:\\.0|\\.1)?)\\b\\s*[\"')]")))
                .confidence(88)
                .effortMinutes(60)
                .cweId("CWE-327")
                .owaspCategory("A02:2021 Cryptographic Failures")
                .vulnerabilityType("Weak cipher")
                .cvssScore(7.5)
                .build());
    }

    @Bean
    public AnalysisRule disabledTlsVerificationRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-008")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("TLS certificate verification disabled")
                .title("Re-enable TLS certificate verification")
                .message("Certificate verification is switched off here (`%s`). The connection "
                        + "is still encrypted, but it will encrypt happily to an attacker - "
                        + "which is the entire threat TLS exists to prevent.")
                .suggestion("Remove the override. If the target uses a private CA, add that CA "
                        + "to the trust store instead; trusting everything to make one host work "
                        + "trusts every host.")
                .patterns(List.of(
                        Pattern.compile("(?i)(verify\\s*=\\s*False)"),
                        Pattern.compile("(?i)(rejectUnauthorized\\s*:\\s*false)"),
                        Pattern.compile("(?i)(InsecureSkipVerify\\s*:\\s*true)"),
                        Pattern.compile("(?i)(NODE_TLS_REJECT_UNAUTHORIZED\\s*[=:]\\s*[\"']?0)"),
                        Pattern.compile("(?i)(NoopHostnameVerifier|ALLOW_ALL_HOSTNAME_VERIFIER|trustAllCerts|TrustAllX509TrustManager)"),
                        Pattern.compile("(?i)setHostnameVerifier\\s*\\(\\s*(\\(\\s*\\w+\\s*,\\s*\\w+\\s*\\)\\s*->\\s*true)"),
                        Pattern.compile("(?i)curl\\b[^\"']*(--insecure|\\s-k\\b)")))
                .confidence(92)
                .effortMinutes(45)
                .cweId("CWE-295")
                .owaspCategory("A02:2021 Cryptographic Failures")
                .vulnerabilityType("Improper certificate validation")
                .cvssScore(8.1)
                .build());
    }

    @Bean
    public AnalysisRule commandInjectionRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-009")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("Shell command built from concatenated input")
                .title("Do not build shell commands from strings")
                .message("A command line is assembled by concatenation before being executed "
                        + "(`%s`). A value containing `;`, `&&` or a backtick becomes a second "
                        + "command, running with this process's privileges.")
                .suggestion("Pass the program and each argument as separate list elements - "
                        + "ProcessBuilder(\"git\", \"clone\", url) - so no shell parses the "
                        + "string. Where a shell is genuinely required, allow-list the input.")
                .patterns(List.of(
                        Pattern.compile("(?i)Runtime\\.getRuntime\\(\\)\\.exec\\s*\\([^)]*\\+"),
                        Pattern.compile("(?i)new\\s+ProcessBuilder\\s*\\([^)]*\\+"),
                        Pattern.compile("(?i)(?:os\\.system|os\\.popen|subprocess\\.(?:call|run|Popen|check_output|check_call))"
                                + "\\s*\\([^)]*(?:\\+|%\\s|\\.format\\(|f[\"'])"),
                        Pattern.compile("(?i)(?:child_process\\.)?(?:exec|execSync)\\s*\\(\\s*[`\"'][^`\"']*(?:\\$\\{|\"\\s*\\+)"),
                        Pattern.compile("(?i)shell\\s*=\\s*True")))
                .confidence(85)
                .effortMinutes(45)
                .cweId("CWE-78")
                .owaspCategory("A03:2021 Injection")
                .vulnerabilityType("OS command injection")
                .cvssScore(9.0)
                .build());
    }

    @Bean
    public AnalysisRule permissiveCorsRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-010")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("CORS open to any origin")
                .title("Restrict the allowed CORS origins")
                .message("Any origin is permitted here (`%s`). Combined with credentialed "
                        + "requests, that lets any website a signed-in user visits call this API "
                        + "as them and read the response.")
                .suggestion("List the origins that actually need access. Note that a wildcard "
                        + "plus allow-credentials is rejected by browsers anyway, so this "
                        + "configuration is usually both unsafe and non-functional.")
                .patterns(List.of(
                        Pattern.compile("(?i)setAllowedOrigins?\\s*\\(\\s*(?:List\\.of\\s*\\(\\s*|Arrays\\.asList\\s*\\(\\s*)?[\"'](\\*)[\"']"),
                        Pattern.compile("(?i)allowedOriginPatterns?\\s*\\(\\s*[\"'](\\*)[\"']"),
                        Pattern.compile("(?i)@CrossOrigin\\s*\\(\\s*origins\\s*=\\s*[\"'](\\*)[\"']"),
                        Pattern.compile("(?i)Access-Control-Allow-Origin[\"']?\\s*[,:]\\s*[\"'](\\*)[\"']"),
                        Pattern.compile("(?i)origin\\s*:\\s*[\"'](\\*)[\"']")))
                .confidence(85)
                .effortMinutes(20)
                .cweId("CWE-942")
                .owaspCategory("A05:2021 Security Misconfiguration")
                .vulnerabilityType("Overly permissive CORS policy")
                .cvssScore(7.1)
                .build());
    }

    @Bean
    public AnalysisRule insecureRandomnessRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-011")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("Predictable randomness used for a secret")
                .title("Use a cryptographically secure random source")
                .message("A security-relevant value is generated from a non-cryptographic "
                        + "generator (`%s`). These are seeded predictably and their sequence can "
                        + "be reconstructed from a few outputs, so the token is guessable.")
                .suggestion("Use SecureRandom in Java, secrets in Python, or crypto.randomBytes "
                        + "in Node. The general-purpose generators are for simulations and "
                        + "sampling, not for anything an attacker benefits from predicting.")
                .patterns(List.of(
                        Pattern.compile("(?i)\\b\\w*(?:token|secret|password|passwd|key|nonce|salt|otp"
                                + "|session|csrf|reset|verification)\\w*\\s*=\\s*[^;\\n]*"
                                + "(new\\s+Random\\s*\\(|Math\\.random\\s*\\(|random\\.(?:random|randint|choice)\\s*\\()"),
                        Pattern.compile("(?i)(new\\s+Random\\s*\\(\\s*\\))\\s*[^;]*\\.(?:nextBytes|nextLong)")))
                .confidence(78)
                .effortMinutes(25)
                .cweId("CWE-338")
                .owaspCategory("A02:2021 Cryptographic Failures")
                .vulnerabilityType("Insecure randomness")
                .cvssScore(7.4)
                .build());
    }

    @Bean
    public AnalysisRule unsafeDeserializationRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-012")
                .category(FindingCategory.SECURITY)
                .severity(Severity.CRITICAL)
                .description("Deserialization of untrusted data")
                .title("Do not deserialise untrusted input into arbitrary types")
                .message("`%s` reconstructs objects whose type the input chooses. With the right "
                        + "class on the classpath, that is remote code execution during "
                        + "deserialisation - before any of your own code sees the object.")
                .suggestion("Use a data format that does not carry types: JSON or Protobuf into "
                        + "a known class. Where Java serialisation cannot be avoided, apply a "
                        + "strict ObjectInputFilter allow-list.")
                .patterns(List.of(
                        Pattern.compile("(?i)(new\\s+ObjectInputStream)\\s*\\("),
                        Pattern.compile("(?i)(pickle\\.loads?)\\s*\\("),
                        Pattern.compile("(?i)(yaml\\.load)\\s*\\((?![^)]*(?:SafeLoader|Loader\\s*=\\s*yaml\\.Safe))"),
                        Pattern.compile("(?i)(enableDefaultTyping|activateDefaultTyping)\\s*\\("),
                        Pattern.compile("(?i)(new\\s+XStream)\\s*\\(")))
                .confidence(80)
                .effortMinutes(90)
                .cweId("CWE-502")
                .owaspCategory("A08:2021 Software and Data Integrity Failures")
                .vulnerabilityType("Insecure deserialization")
                .cvssScore(9.0)
                .build());
    }

    @Bean
    public AnalysisRule pathTraversalRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-013")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("File path taken directly from request input")
                .title("Validate this path before opening it")
                .message("A request value is used to build a file path (`%s`) with no "
                        + "normalisation. A value of `../../etc/passwd` reads outside the "
                        + "intended directory; on an upload path it writes outside it.")
                .suggestion("Resolve against a fixed base directory, call normalize(), and reject "
                        + "the result if it no longer starts with that base. Checking for \"..\" "
                        + "textually is not enough - URL and Unicode encodings get past it.")
                .patterns(List.of(
                        Pattern.compile("(?i)new\\s+File(?:InputStream|OutputStream|Reader|Writer)?"
                                + "\\s*\\([^)]*(request\\.getParameter|getParameter\\s*\\(|@PathVariable|@RequestParam)"),
                        Pattern.compile("(?i)(?:Paths\\.get|Path\\.of)\\s*\\([^)]*(request\\.|getParameter\\s*\\()"),
                        Pattern.compile("(?i)(?:open|readFile|readFileSync|sendFile|createReadStream)"
                                + "\\s*\\([^)]*(req\\.(?:query|params|body)|request\\.(?:args|form|files))")))
                .exclusions(List.of(
                        Pattern.compile("(?i)(?:normalize\\s*\\(|FilenameUtils\\.getName|sanitiz|validatePath|startsWith\\s*\\()")))
                .confidence(75)
                .effortMinutes(40)
                .cweId("CWE-22")
                .owaspCategory("A01:2021 Broken Access Control")
                .vulnerabilityType("Path traversal")
                .cvssScore(7.5)
                .build());
    }

    @Bean
    public AnalysisRule sensitiveDataLoggingRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-014")
                .category(FindingCategory.SECURITY)
                .severity(Severity.MEDIUM)
                .description("Sensitive value written to the log")
                .title("Do not log this value")
                .message("A credential or personal identifier is passed to a log statement "
                        + "(`%s`). Logs are aggregated, retained, and readable by people who have "
                        + "no access to the database the value came from.")
                .suggestion("Log an identifier instead of the value, or mask all but the last few "
                        + "characters. A password should never reach a log at any level - "
                        + "including DEBUG, which is exactly the level someone enables in "
                        + "production to investigate an incident.")
                .patterns(List.of(
                        Pattern.compile("(?i)(?:log(?:ger)?|console|System\\.out)\\s*\\.\\s*"
                                + "(?:info|debug|warn|error|log|trace|print(?:ln)?)\\s*\\([^)]*"
                                + "\\b(password|passwd|secret|api[_-]?key|access[_-]?token|authorization"
                                + "|credit[_-]?card|card[_-]?number|cvv|ssn|social[_-]?security)\\b")))
                .exclusions(List.of(
                        // Logging that a credential is absent, or a masked form, is fine.
                        Pattern.compile("(?i)(?:mask|redact|\\*{3,}|hidden|omitted|configured|missing"
                                + "|present|\\.length\\(\\)|!=\\s*null|==\\s*null|isEmpty|hasText"
                                + "|encoder|encrypt)")))
                .confidence(72)
                .effortMinutes(15)
                .cweId("CWE-532")
                .owaspCategory("A09:2021 Security Logging and Monitoring Failures")
                .vulnerabilityType("Sensitive data exposure in logs")
                .cvssScore(5.3)
                .build());
    }

    @Bean
    public AnalysisRule xmlExternalEntityRule() {
        return new PatternRule(PatternRuleSpec.builder()
                .ruleId("DF-SEC-015")
                .category(FindingCategory.SECURITY)
                .severity(Severity.HIGH)
                .description("XML parser configured to resolve external entities")
                .title("Disable external entity resolution")
                .message("External entity resolution is explicitly enabled here (`%s`). A "
                        + "submitted document can then make the parser read local files or issue "
                        + "requests from inside your network.")
                .suggestion("Set the disallow-doctype-decl feature to true, or at minimum disable "
                        + "external general and parameter entities. Only these two lines match - "
                        + "a parser left at its defaults is not reported, so also confirm the "
                        + "hardening is present wherever XML is parsed.")
                .patterns(List.of(
                        Pattern.compile("(?i)setFeature\\s*\\(\\s*[\"']http://apache\\.org/xml/features/"
                                + "(disallow-doctype-decl)[\"']\\s*,\\s*false"),
                        Pattern.compile("(?i)setFeature\\s*\\(\\s*[\"'][^\"']*"
                                + "(external-general-entities|external-parameter-entities)[\"']\\s*,\\s*true"),
                        Pattern.compile("(?i)(setExpandEntityReferences\\s*\\(\\s*true)"),
                        Pattern.compile("(?i)(IS_SUPPORTING_EXTERNAL_ENTITIES\\s*,\\s*(?:true|Boolean\\.TRUE))"),
                        Pattern.compile("(?i)(resolve_entities\\s*=\\s*True)")))
                .confidence(90)
                .effortMinutes(30)
                .cweId("CWE-611")
                .owaspCategory("A05:2021 Security Misconfiguration")
                .vulnerabilityType("XML external entity (XXE)")
                .cvssScore(7.7)
                .build());
    }
}
