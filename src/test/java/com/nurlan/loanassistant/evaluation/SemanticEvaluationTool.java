package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Offline semantic-evaluation tool: validates the corpus, prepares an unexecuted run and builds reports from
 * explicitly supplied observations and human assessments.
 *
 * <p>It performs no network I/O, starts no process, reads no environment variable and has no provider code, so it
 * can never contact a provider whether or not a credential exists in its environment. Outputs always go to a new
 * directory outside the repository; nothing is overwritten.
 */
public final class SemanticEvaluationTool {
    static final String TOOL = "semantic-eval-tool/1";
    static final String RUN_SCHEMA = "semantic-eval-run/1";

    private SemanticEvaluationTool() {
    }

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (EvalException e) {
            System.err.println("REJECTED: " + e.problems().size() + " problem(s)");
            e.problems().forEach(x -> System.err.println(" - " + x));
            code = 1;
        }
        System.exit(code);
    }

    static int run(String[] args) {
        if (args.length == 0) {
            usage();
            return 2;
        }
        Map<String, String> opts = options(args);
        switch (args[0]) {
            case "validate" -> {
                Corpus corpus = Corpus.load(Path.of(require(opts, "corpus")));
                System.out.println("OK corpusVersion=" + corpus.version + " scenarios=" + corpus.scenarios.size()
                        + " corpusHash=" + corpus.hash);
                return 0;
            }
            case "prepare" -> {
                Corpus corpus = Corpus.load(Path.of(require(opts, "corpus")));
                Path out = newOutputDir(corpus, require(opts, "out"));
                String runId = opts.containsKey("run-id") ? opts.get("run-id") : UUID.randomUUID().toString();
                prepare(corpus, runId, out);
                System.out.println("PREPARED runId=" + runId + " mode=" + Evaluation.MODE_UNEXECUTED + " (no provider request made)");
                return 0;
            }
            case "report" -> {
                Corpus corpus = Corpus.load(Path.of(require(opts, "corpus")));
                Path out = newOutputDir(corpus, require(opts, "out"));
                String mode = report(corpus, Path.of(require(opts, "run")), Path.of(require(opts, "observations")),
                        opts.containsKey("assessments") ? Path.of(opts.get("assessments")) : null, out);
                System.out.println("REPORTED mode=" + mode + " (no provider request made)");
                return 0;
            }
            case "synthetic-example" -> {
                Corpus corpus = Corpus.load(Path.of(require(opts, "corpus")));
                Path out = newOutputDir(corpus, require(opts, "out"));
                syntheticExample(corpus, out);
                System.out.println("SYNTHETIC EXAMPLE written (hand-written data, not OpenAI output; no provider request made)");
                return 0;
            }
            default -> {
                usage();
                return 2;
            }
        }
    }

    /** Writes an unexecuted plan plus a clearly synthetic report exercising the states, all in a new directory. */
    static void syntheticExample(Corpus corpus, Path out) {
        createDir(out);
        Path plan = out.resolve("01-unexecuted-plan");
        prepare(corpus, SyntheticExample.RUN_ID, plan);
        Path inputs = out.resolve("02-synthetic-inputs");
        createDir(inputs);
        Path observations = inputs.resolve("SYNTHETIC-observations.json");
        Path assessments = inputs.resolve("SYNTHETIC-assessments.json");
        write(observations, EvalJson.write(SyntheticExample.build(corpus, SyntheticExample.RUN_ID)));
        write(assessments, EvalJson.write(SyntheticExample.assessments(corpus, SyntheticExample.RUN_ID)));
        report(corpus, plan, observations, assessments, out.resolve("03-synthetic-report"));
    }

    private static void usage() {
        System.err.println("usage: validate --corpus DIR | prepare --corpus DIR --out NEWDIR [--run-id UUID]"
                + " | report --corpus DIR --run PREPARED_RUN_DIR --observations FILE [--assessments FILE] --out NEWDIR"
                + " | synthetic-example --corpus DIR --out NEWDIR");
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> m = new HashMap<>();
        for (int i = 1; i < args.length; i += 2) {
            if (!args[i].startsWith("--") || i + 1 >= args.length || m.put(args[i].substring(2), args[i + 1]) != null) {
                throw new EvalException("malformed or duplicate option near '" + args[i] + "'");
            }
        }
        return m;
    }

    private static String require(Map<String, String> o, String key) {
        String v = o.get(key);
        if (v == null || v.isBlank()) {
            throw new EvalException("missing --" + key);
        }
        return v;
    }

    /** The output must be a new directory outside the repository containing the corpus or the working directory. */
    static Path newOutputDir(Corpus corpus, String out) {
        Path abs = Path.of(out).toAbsolutePath().normalize();
        for (Path root : new Path[]{repoRoot(corpus.dir.toAbsolutePath().normalize()), repoRoot(Path.of("").toAbsolutePath().normalize())}) {
            if (root != null && abs.startsWith(root)) {
                throw new EvalException("output directory must be outside the repository (" + root.getFileName() + ")");
            }
        }
        if (Files.exists(abs)) {
            throw new EvalException("output directory already exists; prior runs are never overwritten");
        }
        return abs;
    }

    private static Path repoRoot(Path from) {
        for (Path p = from; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve(".git")) || Files.isRegularFile(p.resolve("pom.xml"))) {
                return p;
            }
        }
        return null;
    }

    static void prepare(Corpus corpus, String runId, Path out) {
        try {
            UUID.fromString(runId);
        } catch (IllegalArgumentException e) {
            throw new EvalException("run id must be a UUID");
        }
        createDir(out);
        ObjectNode manifest = EvalJson.MAPPER.createObjectNode();
        manifest.put("schemaVersion", RUN_SCHEMA);
        manifest.put("runId", runId);
        manifest.put("corpusVersion", corpus.version);
        manifest.put("corpusHash", corpus.hash);
        manifest.put("mode", Evaluation.MODE_UNEXECUTED);
        manifest.put("createdAt", Instant.now().toString());
        manifest.put("tool", TOOL);
        manifest.put("providerRequestsMadeByTool", 0);
        manifest.put("note", "Unexecuted plan: no runtime ids, usage, responses or costs exist. Nothing here is evidence about model behavior.");
        write(out.resolve("run-manifest.json"), EvalJson.write(manifest));
        write(out.resolve("plan.json"), EvalJson.write(plan(corpus)));
        ObjectNode report = Evaluation.evaluate(corpus, runId, null, null);
        write(out.resolve("report.json"), EvalJson.write(report));
        write(out.resolve("report-ru.md"), RussianReport.render(corpus, report, null));
    }

    static String report(Corpus corpus, Path runDir, Path observationsFile, Path assessmentsFile, Path out) {
        JsonNode rm = EvalJson.read(runDir.resolve("run-manifest.json"), "run-manifest.json");
        Problems p = new Problems();
        if (EvalJson.object(p, "run-manifest", rm, java.util.Set.of("schemaVersion", "runId", "corpusVersion", "corpusHash",
                "mode", "createdAt", "tool", "providerRequestsMadeByTool", "note"), java.util.Set.of())) {
            if (!RUN_SCHEMA.equals(rm.path("schemaVersion").asText())) {
                p.add("run-manifest.schemaVersion", "unsupported");
            }
            if (!corpus.hash.equals(rm.path("corpusHash").asText()) || !corpus.version.equals(rm.path("corpusVersion").asText())) {
                p.add("run-manifest", "was prepared for a different corpus version/hash");
            }
            try {
                UUID.fromString(rm.path("runId").asText());
            } catch (IllegalArgumentException e) {
                p.add("run-manifest.runId", "not a UUID");
            }
        }
        p.throwIfAny();
        String runId = rm.path("runId").asText();
        ObservationSet obs = ObservationSet.parse(corpus, runId, EvalJson.read(observationsFile, "observations"));
        AssessmentSet assessments = assessmentsFile == null ? null
                : AssessmentSet.parse(corpus, runId, obs, EvalJson.read(assessmentsFile, "assessments"));
        ObjectNode report = Evaluation.evaluate(corpus, runId, obs, assessments);
        createDir(out);
        ObjectNode inputs = EvalJson.MAPPER.createObjectNode();
        inputs.put("runId", runId);
        inputs.put("origin", obs.origin);
        inputs.put("observationsSha256", sha256(observationsFile));
        if (assessmentsFile != null) {
            inputs.put("assessmentsSha256", sha256(assessmentsFile));
        }
        inputs.put("generatedAt", Instant.now().toString());
        write(out.resolve("inputs.json"), EvalJson.write(inputs));
        write(out.resolve("report.json"), EvalJson.write(report));
        write(out.resolve("report-ru.md"), RussianReport.render(corpus, report, obs));
        return report.path("mode").asText();
    }

    /** Planned (never executed) stages, manual steps and call ceilings for a later separately authorized REAL run. */
    static ObjectNode plan(Corpus corpus) {
        ObjectNode plan = EvalJson.MAPPER.createObjectNode();
        plan.put("schemaVersion", "semantic-eval-plan/1");
        plan.put("corpusVersion", corpus.version);
        plan.put("status", "PLAN_ONLY_NOT_AUTHORIZED");
        plan.put("note", "Documentation of a proposed later REAL run. No provider, model or spending cap is approved; no call is made by this tool.");
        plan.put("maxSendsPerLogicalCall", 2);
        plan.put("retryAllowancePerOperation", 1);
        plan.put("ceilingNote", "Logical call counts are base operations. One explicitly authorized fresh retry of a failed (never uncertain) operation can double them; each operation has at most 2 sends. Uncertain outcomes stop the run and never get an automatic fresh key.");
        plan.put("perOperationReserveUsdDocumented", "0.894912");
        plan.put("reserveNote", "Pinned assumption from docs/ai/integration.md; recheck against the live ledger before any approval. UNKNOWN reserve is never released to fit a cap.");
        ArrayNode scenarios = plan.putArray("scenarios");
        int typicalCalls = 0;
        int worstCalls = 0;
        for (Map.Entry<String, JsonNode> e : corpus.scenarios.entrySet()) {
            JsonNode c = e.getValue().path("clarification");
            int typical = 2 + c.path("expectedRounds").path("max").asInt();
            int worst = 2 + Contract.MAX_ROUNDS;
            typicalCalls += typical;
            worstCalls += worst;
            ObjectNode s = scenarios.addObject();
            s.put("scenarioId", e.getKey());
            ArrayNode stages = s.putArray("stages");
            stages.add("EXTRACTION (model)");
            stages.add("CLARIFICATION rounds 1..5 (model + human/fact-bank answer; only if the model asks)");
            stages.add("CONFIRMATION (explicit human action, no model call)");
            stages.add("ANALYSIS (model, on the confirmed snapshot)");
            s.put("typicalLogicalModelCalls", typical);
            s.put("worstCaseLogicalModelCalls", worst);
            s.put("typicalMaxSendsWithRetry", typical * 2 * 2);
            s.put("worstCaseMaxSendsWithRetry", worst * 2 * 2);
            s.put("manualDecisions", "Answer each question from the fact bank; any unexpected question requires a recorded human decision; confirmation is performed by a human.");
        }
        plan.put("totalTypicalLogicalModelCalls", typicalCalls);
        plan.put("totalWorstCaseLogicalModelCalls", worstCalls);
        plan.put("totalWorstCaseMaxSendsWithRetry", worstCalls * 2 * 2);
        return plan;
    }

    private static void createDir(Path dir) {
        try {
            Files.createDirectories(dir.getParent());
            Files.createDirectory(dir);
        } catch (IOException e) {
            throw new EvalException("cannot create the new output directory (it may already exist)");
        }
    }

    private static void write(Path file, String content) {
        try {
            Files.writeString(file, content.endsWith("\n") ? content : content + "\n", StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new EvalException("cannot write " + file.getFileName());
        }
    }

    private static String sha256(Path file) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(d.digest(Files.readAllBytes(file)));
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new EvalException("cannot hash " + file.getFileName());
        }
    }

    /** Names of all scenarios, used by tests. */
    static List<String> scenarioIds(Corpus corpus) {
        return new ArrayList<>(corpus.scenarios.keySet());
    }
}
