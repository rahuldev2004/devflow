package com.devflow.entity;

import java.util.Locale;
import java.util.Map;

/**
 * Source language of a changed file, resolved from its path.
 *
 * <p>The analyser only has a full AST parser for {@link #JAVA}; everything else
 * is handled by line and regex rules, which is why {@link #hasAstSupport()}
 * exists. {@link #OTHER} covers files DevFlow deliberately does not reason
 * about (images, lock files, binaries).
 */
public enum Language {

    JAVA("Java", true),
    KOTLIN("Kotlin", false),
    JAVASCRIPT("JavaScript", false),
    TYPESCRIPT("TypeScript", false),
    PYTHON("Python", false),
    GO("Go", false),
    RUBY("Ruby", false),
    PHP("PHP", false),
    CSHARP("C#", false),
    CPP("C++", false),
    C("C", false),
    RUST("Rust", false),
    SWIFT("Swift", false),
    SQL("SQL", false),
    SHELL("Shell", false),
    HTML("HTML", false),
    CSS("CSS", false),
    YAML("YAML", false),
    JSON("JSON", false),
    XML("XML", false),
    MARKDOWN("Markdown", false),
    OTHER("Other", false);

    private static final Map<String, Language> BY_EXTENSION = Map.ofEntries(
            Map.entry("java", JAVA),
            Map.entry("kt", KOTLIN),
            Map.entry("kts", KOTLIN),
            Map.entry("js", JAVASCRIPT),
            Map.entry("jsx", JAVASCRIPT),
            Map.entry("mjs", JAVASCRIPT),
            Map.entry("cjs", JAVASCRIPT),
            Map.entry("ts", TYPESCRIPT),
            Map.entry("tsx", TYPESCRIPT),
            Map.entry("py", PYTHON),
            Map.entry("go", GO),
            Map.entry("rb", RUBY),
            Map.entry("php", PHP),
            Map.entry("cs", CSHARP),
            Map.entry("cpp", CPP),
            Map.entry("cc", CPP),
            Map.entry("hpp", CPP),
            Map.entry("c", C),
            Map.entry("h", C),
            Map.entry("rs", RUST),
            Map.entry("swift", SWIFT),
            Map.entry("sql", SQL),
            Map.entry("sh", SHELL),
            Map.entry("bash", SHELL),
            Map.entry("zsh", SHELL),
            Map.entry("html", HTML),
            Map.entry("htm", HTML),
            Map.entry("css", CSS),
            Map.entry("scss", CSS),
            Map.entry("sass", CSS),
            Map.entry("less", CSS),
            Map.entry("yml", YAML),
            Map.entry("yaml", YAML),
            Map.entry("json", JSON),
            Map.entry("xml", XML),
            Map.entry("md", MARKDOWN),
            Map.entry("markdown", MARKDOWN)
    );

    private final String label;
    private final boolean astSupport;

    Language(String label, boolean astSupport) {
        this.label = label;
        this.astSupport = astSupport;
    }

    public String getLabel() {
        return label;
    }

    /** True when a real parser is available, not just line-based heuristics. */
    public boolean hasAstSupport() {
        return astSupport;
    }

    /**
     * Whether it is worth running rules over this file at all. Generated
     * bundles, lock files and vendored code produce nothing but noise.
     */
    public boolean isAnalysable() {
        return switch (this) {
            case OTHER, JSON, MARKDOWN, XML -> false;
            default -> true;
        };
    }

    /**
     * Resolves GitHub's own {@code language} field, e.g. {@code "TypeScript"}.
     *
     * <p>GitHub reports the repository's dominant language as a display name, not
     * an extension, so {@link #fromPath} cannot be reused. Unrecognised values -
     * GitHub knows hundreds of languages - fall back to {@link #OTHER}.
     */
    public static Language fromGitHubName(String name) {
        if (name == null || name.isBlank()) {
            return OTHER;
        }
        for (Language language : values()) {
            if (language.label.equalsIgnoreCase(name.trim())) {
                return language;
            }
        }
        return OTHER;
    }

    public static Language fromPath(String path) {
        if (path == null || path.isBlank()) {
            return OTHER;
        }

        String lower = path.toLowerCase(Locale.ROOT);

        // Anything generated or vendored is excluded before the extension is
        // even considered - a 3 MB minified bundle would otherwise trip every
        // long-line and complexity rule at once.
        if (lower.endsWith(".min.js")
                || lower.endsWith(".min.css")
                || lower.endsWith("-lock.json")
                || lower.endsWith(".lock")
                || lower.contains("/node_modules/")
                || lower.contains("/target/")
                || lower.contains("/dist/")
                || lower.contains("/build/")
                || lower.contains("/vendor/")
                || lower.endsWith(".generated.ts")) {
            return OTHER;
        }

        int dot = lower.lastIndexOf('.');
        if (dot < 0 || dot == lower.length() - 1) {
            return OTHER;
        }

        return BY_EXTENSION.getOrDefault(lower.substring(dot + 1), OTHER);
    }
}
