package com.nurlan.loanassistant.evaluation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Establishes that the evaluation tool has no capability to reach a provider: neither its sources nor its compiled
 * classes reference network, process, environment or SDK APIs, so an API key in the environment cannot be used.
 */
class SemanticEvaluationOfflineGuardTest {
    private static final Path SOURCES = Path.of("src", "test", "java", "com", "nurlan", "loanassistant", "evaluation");
    private static final Path CLASSES = Path.of("target", "test-classes", "com", "nurlan", "loanassistant", "evaluation");
    private static final String SELF = "SemanticEvaluationOfflineGuardTest";
    // Split so this guard does not contain its own forbidden literals.
    private static final List<String> FORBIDDEN_SOURCE = List.of(
            "java" + ".net", "okhttp", "com." + "openai", "Http" + "Client", "Sock" + "et", "Process" + "Builder",
            "Runtime." + "getRuntime", "get" + "env", "OPENAI_" + "API_KEY", "javax." + "net", "WebClient", "RestTemplate");
    private static final List<String> FORBIDDEN_CLASS = List.of(
            "java/" + "net/", "okhttp3", "com/" + "openai", "Process" + "Builder", "get" + "env", "javax/" + "net", "springframework");

    @TempDir
    Path temp;

    private static List<Path> files(Path dir, String suffix) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> out = new ArrayList<>();
            s.filter(p -> p.getFileName().toString().endsWith(suffix) && !p.getFileName().toString().contains(SELF)).forEach(out::add);
            return out;
        }
    }

    @Test
    void sourcesContainNoNetworkProcessEnvironmentOrProviderReferences() throws IOException {
        List<Path> sources = files(SOURCES, ".java");
        assertThat(sources).hasSizeGreaterThanOrEqualTo(8);
        for (Path source : sources) {
            String text = Files.readString(source, StandardCharsets.UTF_8);
            for (String token : FORBIDDEN_SOURCE) {
                assertThat(text).as(source.getFileName() + " must not reference " + token).doesNotContain(token);
            }
        }
    }

    @Test
    void compiledClassesContainNoNetworkProcessEnvironmentOrProviderReferences() throws IOException {
        List<Path> classes = files(CLASSES, ".class");
        assertThat(classes).isNotEmpty();
        for (Path cls : classes) {
            String text = new String(Files.readAllBytes(cls), StandardCharsets.ISO_8859_1);
            for (String token : FORBIDDEN_CLASS) {
                assertThat(text).as(cls.getFileName() + " must not reference " + token).doesNotContain(token);
            }
        }
    }

    @Test
    void commandLinePathsRunWithoutCredentialsAndWriteOnlyToNewDirectoriesOutsideTheRepository() throws IOException {
        Path corpus = SemanticEvaluationCorpusTest.CORPUS;
        assertThat(SemanticEvaluationTool.run(new String[]{"validate", "--corpus", corpus.toString()})).isZero();
        Path prepared = temp.resolve("prepared");
        assertThat(SemanticEvaluationTool.run(new String[]{"prepare", "--corpus", corpus.toString(), "--out", prepared.toString()})).isZero();
        assertThat(Files.readString(prepared.resolve("report-ru.md"), StandardCharsets.UTF_8)).contains("НЕ ВЫПОЛНЕНО");
        Path example = temp.resolve("example");
        assertThat(SemanticEvaluationTool.run(new String[]{"synthetic-example", "--corpus", corpus.toString(), "--out", example.toString()})).isZero();
        assertThat(example.resolve("03-synthetic-report").resolve("report.json")).exists();
    }
}
