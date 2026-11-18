package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A validated, versioned, fictional scenario corpus. */
final class Corpus {
    static final String SCHEMA = "semantic-eval-corpus/1";
    static final int SCENARIO_COUNT = 12;
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
    private static final Pattern SECRET = Pattern.compile("sk-[A-Za-z0-9_-]{10,}");
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d\\s()-]{9,}\\d");
    private static final Pattern CYRILLIC = Pattern.compile("[\\u0400-\\u04FF]");

    final String version;
    final String hash;
    final Path dir;
    final JsonNode manifest;
    final Map<String, JsonNode> scenarios;
    final List<String> criterionIds;
    final Map<String, List<String>> criterionStages;

    private Corpus(String version, String hash, Path dir, JsonNode manifest, Map<String, JsonNode> scenarios,
                   List<String> criterionIds, Map<String, List<String>> criterionStages) {
        this.version = version;
        this.hash = hash;
        this.dir = dir;
        this.manifest = manifest;
        this.scenarios = scenarios;
        this.criterionIds = criterionIds;
        this.criterionStages = criterionStages;
    }

    static Corpus load(Path dir) {
        Path manifestPath = dir.resolve("manifest.json");
        if (!Files.isRegularFile(manifestPath)) {
            throw new EvalException("corpus directory has no manifest.json");
        }
        Problems p = new Problems();
        String manifestText = EvalJson.readUtf8(manifestPath, "manifest.json");
        JsonNode manifest = EvalJson.parse(manifestText, "manifest.json");
        List<String> criterionIds = new ArrayList<>();
        Map<String, List<String>> criterionStages = new LinkedHashMap<>();
        List<String> files = validateManifest(p, manifest, criterionIds, criterionStages);
        p.throwIfAny();

        Set<String> expectedNames = new HashSet<>(files);
        expectedNames.add("manifest.json");
        try (Stream<Path> list = Files.list(dir)) {
            list.filter(Files::isRegularFile).map(x -> x.getFileName().toString())
                    .filter(n -> !expectedNames.contains(n))
                    .forEach(n -> p.add("corpus", "unlisted file '" + n + "' is not part of the manifest"));
        } catch (IOException e) {
            throw new EvalException("corpus directory cannot be listed");
        }

        MessageDigest digest = sha256();
        updateHash(digest, "manifest.json", manifestText);
        Map<String, JsonNode> scenarios = new LinkedHashMap<>();
        for (String file : files) {
            Path path = dir.resolve(file);
            if (!Files.isRegularFile(path)) {
                p.add(file, "listed in the manifest but missing");
                continue;
            }
            String text = EvalJson.readUtf8(path, file);
            updateHash(digest, file, text);
            JsonNode node;
            try {
                node = EvalJson.parse(text, file);
            } catch (EvalException e) {
                p.list().addAll(e.problems());
                continue;
            }
            String id = file.substring(0, file.length() - ".json".length());
            new ScenarioValidator(p, file, id, node, criterionIds).validate();
            scenarios.put(id, node);
        }
        crossCheck(p, scenarios);
        p.throwIfAny();
        String version = manifest.path("corpusVersion").asText();
        return new Corpus(version, HexFormat.of().formatHex(digest.digest()), dir, manifest, scenarios,
                List.copyOf(criterionIds), criterionStages);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Hash input is line-ending independent so a CRLF checkout yields the same identity. */
    private static void updateHash(MessageDigest d, String name, String content) {
        d.update((name + "\n" + content.replace("\r\n", "\n").replace("\r", "\n") + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> validateManifest(Problems p, JsonNode m, List<String> criterionIds,
                                                 Map<String, List<String>> criterionStages) {
        List<String> files = new ArrayList<>();
        if (!EvalJson.object(p, "manifest", m, Set.of("schemaVersion", "corpusVersion", "fictional", "description",
                "scenarioFiles", "stages", "criteria", "resultStates"), Set.of())) {
            return files;
        }
        if (!SCHEMA.equals(m.path("schemaVersion").asText())) {
            p.add("manifest.schemaVersion", "must be " + SCHEMA);
        }
        if (!m.path("corpusVersion").asText().matches("corpus-v[0-9]+")) {
            p.add("manifest.corpusVersion", "must look like corpus-v1");
        }
        if (!m.path("fictional").isBoolean() || !m.path("fictional").booleanValue()) {
            p.add("manifest.fictional", "must be true");
        }
        EvalJson.text(p, "manifest.description", m.get("description"), 2000);
        List<JsonNode> sf = EvalJson.array(p, "manifest.scenarioFiles", m.get("scenarioFiles"), SCENARIO_COUNT, SCENARIO_COUNT);
        for (int i = 0; i < sf.size(); i++) {
            String expected = String.format("S%02d.json", i + 1);
            if (!sf.get(i).isTextual() || !expected.equals(sf.get(i).textValue())) {
                p.add("manifest.scenarioFiles[" + i + "]", "must be " + expected + " (exactly S01..S12 in order)");
            } else {
                files.add(expected);
            }
        }
        List<JsonNode> stages = EvalJson.array(p, "manifest.stages", m.get("stages"), 4, 4);
        for (int i = 0; i < stages.size(); i++) {
            JsonNode s = stages.get(i);
            String path = "manifest.stages[" + i + "]";
            if (EvalJson.object(p, path, s, Set.of("id", "kind", "publicOperation", "adapter", "observes"), Set.of())) {
                if (i < Contract.STAGES.size() && !Contract.STAGES.get(i).equals(s.path("id").asText())) {
                    p.add(path + ".id", "must be " + Contract.STAGES.get(i));
                }
                for (String k : List.of("kind", "publicOperation", "adapter", "observes")) {
                    EvalJson.text(p, path + "." + k, s.get(k), 500);
                }
            }
        }
        List<JsonNode> crit = EvalJson.array(p, "manifest.criteria", m.get("criteria"), 1, 20);
        for (int i = 0; i < crit.size(); i++) {
            JsonNode c = crit.get(i);
            String path = "manifest.criteria[" + i + "]";
            if (!EvalJson.object(p, path, c, Set.of("id", "stages", "titleEn", "titleRu"), Set.of())) {
                continue;
            }
            String id = EvalJson.text(p, path + ".id", c.get("id"), 64);
            EvalJson.text(p, path + ".titleEn", c.get("titleEn"), 300);
            String ru = EvalJson.text(p, path + ".titleRu", c.get("titleRu"), 300);
            if (ru != null && !CYRILLIC.matcher(ru).find()) {
                p.add(path + ".titleRu", "must be Russian text");
            }
            List<String> st = new ArrayList<>();
            for (JsonNode s : EvalJson.array(p, path + ".stages", c.get("stages"), 1, 4)) {
                if (!s.isTextual() || !Contract.STAGES.contains(s.textValue())) {
                    p.add(path + ".stages", "contains an unknown stage");
                } else {
                    st.add(s.textValue());
                }
            }
            if (id != null) {
                if (criterionIds.contains(id)) {
                    p.add(path + ".id", "duplicate criterion id");
                }
                criterionIds.add(id);
                criterionStages.put(id, st);
            }
        }
        JsonNode states = m.get("resultStates");
        Set<String> required = Set.of("NOT_RUN", "AWAITING_HUMAN_REVIEW", "PASS", "FAIL", "TECHNICAL_ERROR",
                "BLOCKED", "NOT_APPLICABLE");
        if (EvalJson.object(p, "manifest.resultStates", states, required, Set.of())) {
            for (String k : required) {
                EvalJson.text(p, "manifest.resultStates." + k, states.get(k), 500);
            }
        }
        return files;
    }

    private static void crossCheck(Problems p, Map<String, JsonNode> scenarios) {
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, JsonNode> e : scenarios.entrySet()) {
            JsonNode ru = e.getValue().path("ru");
            for (String k : List.of("title", "whatChecked", "expectedBehavior", "whyItMatters")) {
                String v = ru.path(k).asText("");
                if (!v.isEmpty() && !seen.add(k + "|" + v)) {
                    p.add(e.getKey() + ".ru." + k, "identical Russian text is reused by another scenario (must be scenario-specific)");
                }
            }
        }
    }

    /** Validates one scenario file. */
    private static final class ScenarioValidator {
        final Problems p;
        final String file;
        final String id;
        final JsonNode s;
        final List<String> criterionIds;
        String description = "";
        final Map<String, String> bank = new LinkedHashMap<>();
        final Set<String> bankTopics = new HashSet<>();
        final Set<String> branchIds = new LinkedHashSet<>();
        final Map<String, JsonNode> branchFacts = new LinkedHashMap<>();
        boolean clarificationExpected;
        final Set<String> relevantTopics = new HashSet<>();

        ScenarioValidator(Problems p, String file, String id, JsonNode s, List<String> criterionIds) {
            this.p = p;
            this.file = file;
            this.id = id;
            this.s = s;
            this.criterionIds = criterionIds;
        }

        void validate() {
            if (!EvalJson.object(p, id, s, Set.of("scenarioId", "title", "coverage", "ru", "application", "answerPolicy",
                    "factBank", "expectedFacts", "clarification", "stageBehavior", "confirmationBranches", "analysis",
                    "criteria"), Set.of())) {
                return;
            }
            if (!id.equals(s.path("scenarioId").asText())) {
                p.add(id + ".scenarioId", "must equal the file name " + id);
            }
            EvalJson.text(p, id + ".title", s.get("title"), 300);
            EvalJson.text(p, id + ".coverage", s.get("coverage"), 500);
            scanSensitive(id, s);
            ru();
            application();
            answerPolicy();
            factBank();
            clarification();
            expectedFacts();
            stageBehavior();
            branches();
            analysis();
            criteria();
        }

        void scanSensitive(String path, JsonNode n) {
            if (n.isTextual()) {
                String t = n.textValue();
                if (EMAIL.matcher(t).find() || SECRET.matcher(t).find() || PHONE.matcher(t).find()) {
                    p.add(path, "looks like an e-mail address, telephone number or credential; corpus must be fictional");
                }
            } else if (n.isContainerNode()) {
                Iterator<Map.Entry<String, JsonNode>> it = n.fields();
                if (n.isObject()) {
                    while (it.hasNext()) {
                        Map.Entry<String, JsonNode> f = it.next();
                        scanSensitive(path + "." + f.getKey(), f.getValue());
                    }
                } else {
                    for (int i = 0; i < n.size(); i++) {
                        scanSensitive(path + "[" + i + "]", n.get(i));
                    }
                }
            }
        }

        void ru() {
            JsonNode ru = s.get("ru");
            if (!EvalJson.object(p, id + ".ru", ru, Set.of("title", "whatChecked", "expectedBehavior", "whyItMatters"), Set.of())) {
                return;
            }
            for (String k : List.of("title", "whatChecked", "expectedBehavior", "whyItMatters")) {
                String v = EvalJson.text(p, id + ".ru." + k, ru.get(k), 1500);
                if (v != null && !CYRILLIC.matcher(v).find()) {
                    p.add(id + ".ru." + k, "must be Russian text");
                }
                if (v != null && !k.equals("title") && v.length() < 60) {
                    p.add(id + ".ru." + k, "too short to be a plain-language explanation");
                }
            }
        }

        void application() {
            JsonNode a = s.get("application");
            Set<String> keys = Set.of("businessName", "industry", "businessAgeMonths", "requestedAmount", "termMonths",
                    "loanPurpose", "businessDescription");
            if (!EvalJson.object(p, id + ".application", a, keys, Set.of())) {
                return;
            }
            appString(a, "businessName", 200);
            appString(a, "industry", 200);
            appString(a, "loanPurpose", 1000);
            String d = appString(a, "businessDescription", 10000);
            if (d != null) {
                description = d;
            }
            EvalJson.integer(p, id + ".application.businessAgeMonths", a.get("businessAgeMonths"), 0, Integer.MAX_VALUE);
            EvalJson.integer(p, id + ".application.termMonths", a.get("termMonths"), 6, 36);
            BigDecimal amount = EvalJson.decimal(a.get("requestedAmount"));
            if (amount == null || amount.compareTo(new BigDecimal("300000")) < 0
                    || amount.compareTo(new BigDecimal("5000000")) > 0 || amount.stripTrailingZeros().scale() > 2) {
                p.add(id + ".application.requestedAmount", "must be 300000..5000000 RUB, a multiple of 0.01");
            }
        }

        String appString(JsonNode a, String key, int max) {
            String v = EvalJson.text(p, id + ".application." + key, a.get(key), max);
            if (v != null && !v.equals(v.strip())) {
                p.add(id + ".application." + key, "must already be trimmed (draft normalization is strip())");
                return null;
            }
            return v;
        }

        void answerPolicy() {
            JsonNode ap = s.get("answerPolicy");
            if (EvalJson.object(p, id + ".answerPolicy", ap, Set.of("source", "unexpectedQuestion", "maxRounds"), Set.of())) {
                if (!"FACT_BANK_ONLY".equals(ap.path("source").asText())) {
                    p.add(id + ".answerPolicy.source", "must be FACT_BANK_ONLY");
                }
                if (!"HUMAN_DECISION_REQUIRED".equals(ap.path("unexpectedQuestion").asText())) {
                    p.add(id + ".answerPolicy.unexpectedQuestion", "must be HUMAN_DECISION_REQUIRED");
                }
                if (ap.path("maxRounds").asInt(-1) != Contract.MAX_ROUNDS) {
                    p.add(id + ".answerPolicy.maxRounds", "must be 5");
                }
            }
        }

        void factBank() {
            List<JsonNode> entries = EvalJson.array(p, id + ".factBank", s.get("factBank"), 1, 20);
            for (int i = 0; i < entries.size(); i++) {
                JsonNode e = entries.get(i);
                String path = id + ".factBank[" + i + "]";
                if (!EvalJson.object(p, path, e, Set.of("id", "topics", "whenAskedAbout", "answer"), Set.of())) {
                    continue;
                }
                String bid = EvalJson.text(p, path + ".id", e.get("id"), 32);
                if (bid != null && !bid.matches(id + "-A[0-9]+")) {
                    p.add(path + ".id", "must look like " + id + "-A1");
                }
                String answer = EvalJson.text(p, path + ".answer", e.get("answer"), 10000);
                EvalJson.text(p, path + ".whenAskedAbout", e.get("whenAskedAbout"), 300);
                for (JsonNode t : EvalJson.array(p, path + ".topics", e.get("topics"), 1, 5)) {
                    if (!t.isTextual() || !(Contract.FACTS.contains(t.textValue()) || t.textValue().equals("ANY"))) {
                        p.add(path + ".topics", "must list fact names or ANY");
                    } else {
                        bankTopics.add(t.textValue());
                    }
                }
                if (bid != null && answer != null) {
                    if (bank.put(bid, answer) != null) {
                        p.add(path + ".id", "duplicate fact bank id");
                    }
                }
            }
        }

        void clarification() {
            JsonNode c = s.get("clarification");
            if (!EvalJson.object(p, id + ".clarification", c, Set.of("expected", "expectedRounds", "relevantTopics", "notes"), Set.of())) {
                return;
            }
            Boolean expected = EvalJson.bool(p, id + ".clarification.expected", c.get("expected"));
            clarificationExpected = Boolean.TRUE.equals(expected);
            EvalJson.text(p, id + ".clarification.notes", c.get("notes"), 1000);
            JsonNode er = c.get("expectedRounds");
            int min = -1;
            int max = -1;
            if (EvalJson.object(p, id + ".clarification.expectedRounds", er, Set.of("min", "max"), Set.of())) {
                Integer mn = EvalJson.integer(p, id + ".clarification.expectedRounds.min", er.get("min"), 0, 5);
                Integer mx = EvalJson.integer(p, id + ".clarification.expectedRounds.max", er.get("max"), 0, 5);
                min = mn == null ? -1 : mn;
                max = mx == null ? -1 : mx;
                if (mn != null && mx != null && mn > mx) {
                    p.add(id + ".clarification.expectedRounds", "min exceeds max");
                }
            }
            for (JsonNode t : EvalJson.array(p, id + ".clarification.relevantTopics", c.get("relevantTopics"), 0, 4)) {
                if (!t.isTextual() || !Contract.FACTS.contains(t.textValue())) {
                    p.add(id + ".clarification.relevantTopics", "must list fact names");
                } else {
                    relevantTopics.add(t.textValue());
                }
            }
            if (expected != null) {
                if (clarificationExpected && (min < 1 || relevantTopics.isEmpty())) {
                    p.add(id + ".clarification", "an expected clarification needs min >= 1 and relevant topics");
                }
                if (!clarificationExpected && (max != 0 || !relevantTopics.isEmpty())) {
                    p.add(id + ".clarification", "no expected clarification needs max 0 and no relevant topics");
                }
            }
            for (String t : relevantTopics) {
                if (!bankTopics.contains(t) && !bankTopics.contains("ANY")) {
                    p.add(id + ".clarification.relevantTopics", "no predeclared fact bank answer covers " + t);
                }
            }
        }

        void expectedFacts() {
            JsonNode ef = s.get("expectedFacts");
            if (!EvalJson.object(p, id + ".expectedFacts", ef, Set.of("fromSource", "afterAnswers"), Set.of())) {
                return;
            }
            JsonNode from = ef.get("fromSource");
            JsonNode after = ef.get("afterAnswers");
            factSet(id + ".expectedFacts.fromSource", from, true, false);
            factSet(id + ".expectedFacts.afterAnswers", after, true, true);
            if (from != null && after != null && from.isObject() && after.isObject()) {
                if (!clarificationExpected && !from.equals(after)) {
                    p.add(id + ".expectedFacts", "without clarification afterAnswers must equal fromSource");
                }
                for (String f : Contract.FACTS) {
                    if (!from.path(f).equals(after.path(f)) && !relevantTopics.contains(f)) {
                        p.add(id + ".expectedFacts.afterAnswers." + f, "differs from fromSource but is not a relevant clarification topic");
                    }
                }
            }
        }

        void factSet(String path, JsonNode facts, boolean evidence, boolean bankEvidenceAllowed) {
            if (!EvalJson.object(p, path, facts, new HashSet<>(Contract.FACTS), Set.of())) {
                return;
            }
            for (String f : Contract.FACTS) {
                factSpec(path + "." + f, f, facts.get(f), evidence, bankEvidenceAllowed);
            }
        }

        void factSpec(String path, String fact, JsonNode spec, boolean evidenceRequired, boolean bankEvidenceAllowed) {
            Set<String> optional = Set.of("value", "period", "evidence", "valueGuidance", "alternatives",
                    "conflictValues", "note");
            if (!EvalJson.object(p, path, spec, Set.of("state"), optional)) {
                return;
            }
            String state = spec.path("state").asText("");
            if (!Contract.STATES.contains(state)) {
                p.add(path + ".state", "must be UNKNOWN, KNOWN, NONE or CONFLICT");
                return;
            }
            FactRules.stateRules(p, path, fact, state, spec.get("value"), spec.get("period"), true);
            if (state.equals("KNOWN") && !Contract.MONEY_FACTS.contains(fact)) {
                EvalJson.text(p, path + ".valueGuidance", spec.get("valueGuidance"), 300);
            }
            if (spec.has("note")) {
                EvalJson.text(p, path + ".note", spec.get("note"), 600);
            }
            if (spec.has("valueGuidance") && !spec.get("valueGuidance").isNull()) {
                EvalJson.text(p, path + ".valueGuidance", spec.get("valueGuidance"), 300);
            }
            if (state.equals("CONFLICT")) {
                List<JsonNode> cv = EvalJson.array(p, path + ".conflictValues", spec.get("conflictValues"), 2, 4);
                if (Contract.MONEY_FACTS.contains(fact)) {
                    List<BigDecimal> seen = new ArrayList<>();
                    for (JsonNode n : cv) {
                        BigDecimal d = EvalJson.decimal(n);
                        if (!EvalJson.rubAmount(d)) {
                            p.add(path + ".conflictValues", "must be nonnegative RUB amounts");
                        } else if (seen.stream().anyMatch(x -> x.compareTo(d) == 0)) {
                            p.add(path + ".conflictValues", "conflicting values must differ");
                        } else {
                            seen.add(d);
                        }
                    }
                }
            } else if (spec.has("conflictValues")) {
                p.add(path + ".conflictValues", "only allowed for CONFLICT");
            }
            int minEvidence = state.equals("CONFLICT") ? 2 : (state.equals("KNOWN") || state.equals("NONE")) ? 1 : 0;
            if (!evidenceRequired) {
                minEvidence = 0;
            }
            if (minEvidence > 0 && !spec.has("evidence")) {
                p.add(path + ".evidence", "at least " + minEvidence + " verbatim evidence quote(s) required for " + state);
            } else if (spec.has("evidence")) {
                List<JsonNode> ev = EvalJson.array(p, path + ".evidence", spec.get("evidence"), minEvidence, 8);
                for (int i = 0; i < ev.size(); i++) {
                    evidenceItem(path + ".evidence[" + i + "]", ev.get(i), bankEvidenceAllowed);
                }
            }
            if (spec.has("alternatives")) {
                List<JsonNode> alts = EvalJson.array(p, path + ".alternatives", spec.get("alternatives"), 1, 4);
                for (int i = 0; i < alts.size(); i++) {
                    JsonNode a = alts.get(i);
                    String ap = path + ".alternatives[" + i + "]";
                    if (!EvalJson.object(p, ap, a, Set.of("state", "reason"), Set.of("value", "period", "valueGuidance", "conflictValues"))) {
                        continue;
                    }
                    EvalJson.text(p, ap + ".reason", a.get("reason"), 600);
                    String as = a.path("state").asText("");
                    if (!Contract.STATES.contains(as)) {
                        p.add(ap + ".state", "invalid state");
                    } else {
                        FactRules.stateRules(p, ap, fact, as, a.get("value"), a.get("period"), true);
                    }
                }
            }
        }

        void evidenceItem(String path, JsonNode e, boolean bankAllowed) {
            if (!EvalJson.object(p, path, e, Set.of("source", "quote"), Set.of())) {
                return;
            }
            String source = EvalJson.text(p, path + ".source", e.get("source"), 32);
            String quote = EvalJson.text(p, path + ".quote", e.get("quote"), 256);
            if (source == null || quote == null) {
                return;
            }
            String haystack;
            if (source.equals("SOURCE")) {
                haystack = description;
            } else if (bank.containsKey(source)) {
                if (!bankAllowed) {
                    p.add(path + ".source", "an answer cannot support facts expected from the source text alone");
                }
                haystack = bank.get(source);
            } else {
                p.add(path + ".source", "must be SOURCE or a fact bank id of this scenario");
                return;
            }
            if (!haystack.contains(quote)) {
                p.add(path + ".quote", "is not a continuous verbatim substring of " + source);
            }
        }

        void stageBehavior() {
            JsonNode sb = s.get("stageBehavior");
            if (EvalJson.object(p, id + ".stageBehavior", sb, new HashSet<>(Contract.STAGES), Set.of())) {
                for (String st : Contract.STAGES) {
                    EvalJson.text(p, id + ".stageBehavior." + st, sb.get(st), 600);
                }
            }
        }

        void branches() {
            List<JsonNode> list = EvalJson.array(p, id + ".confirmationBranches", s.get("confirmationBranches"), 1, 4);
            for (int i = 0; i < list.size(); i++) {
                JsonNode b = list.get(i);
                String path = id + ".confirmationBranches[" + i + "]";
                if (!EvalJson.object(p, path, b, Set.of("id", "description", "facts"), Set.of())) {
                    continue;
                }
                String bid = EvalJson.text(p, path + ".id", b.get("id"), 64);
                EvalJson.text(p, path + ".description", b.get("description"), 400);
                factSet(path + ".facts", b.get("facts"), false, false);
                if (bid != null) {
                    if (!branchIds.add(bid)) {
                        p.add(path + ".id", "duplicate branch id");
                    }
                    branchFacts.put(bid, b.get("facts"));
                }
            }
        }

        void analysis() {
            JsonNode a = s.get("analysis");
            if (!EvalJson.object(p, id + ".analysis", a, Set.of("permittedVerdicts", "prohibitedVerdicts",
                    "allowedStopFactors", "requiredStopFactors", "prohibitedConclusions"), Set.of())) {
                return;
            }
            Set<String> allowed = stopKinds("allowedStopFactors", a.get("allowedStopFactors"));
            Set<String> required = stopKinds("requiredStopFactors", a.get("requiredStopFactors"));
            if (!allowed.containsAll(required)) {
                p.add(id + ".analysis.requiredStopFactors", "must be a subset of allowedStopFactors");
            }
            Set<String> permittedPairs = new HashSet<>();
            Set<String> coveredBranches = new HashSet<>();
            for (JsonNode v : verdictEntries("permittedVerdicts", a.get("permittedVerdicts"), 1)) {
                String verdict = v.path("verdict").asText();
                String branch = v.path("branch").asText();
                permittedPairs.add(verdict + "|" + branch);
                coveredBranches.add(branch);
                JsonNode facts = branchFacts.get(branch);
                if (facts == null || !facts.isObject()) {
                    continue;
                }
                boolean gap = FactRules.hasGap(facts);
                switch (verdict) {
                    case "RECOMMEND_FOR_REVIEW" -> {
                        if (gap) {
                            p.add(id + ".analysis.permittedVerdicts", "RECOMMEND_FOR_REVIEW cannot be permitted with UNKNOWN/CONFLICT facts (branch " + branch + ")");
                        }
                        if (!required.isEmpty()) {
                            p.add(id + ".analysis.permittedVerdicts", "stop factors are only valid with NOT_RECOMMENDED");
                        }
                    }
                    case "INSUFFICIENT_INFORMATION" -> {
                        if (!gap) {
                            p.add(id + ".analysis.permittedVerdicts", "INSUFFICIENT_INFORMATION needs a gap or contradiction (branch " + branch + ")");
                        }
                        if (!required.isEmpty()) {
                            p.add(id + ".analysis.permittedVerdicts", "stop factors are only valid with NOT_RECOMMENDED");
                        }
                    }
                    case "NOT_RECOMMENDED" -> {
                        if (required.isEmpty()) {
                            p.add(id + ".analysis.permittedVerdicts", "NOT_RECOMMENDED needs a required stop factor");
                        }
                        if (required.contains("EXTREME_DISPROPORTIONALITY")) {
                            String rev = facts.path("MONTHLY_REVENUE").path("state").asText();
                            String src = facts.path("REPAYMENT_SOURCE").path("state").asText();
                            if (!rev.equals("KNOWN") || !(src.equals("KNOWN") || src.equals("NONE"))) {
                                p.add(id + ".analysis.permittedVerdicts", "EXTREME_DISPROPORTIONALITY needs KNOWN revenue and KNOWN/NONE repayment source (branch " + branch + ")");
                            }
                        }
                    }
                    default -> { }
                }
            }
            for (String b : branchIds) {
                if (!coveredBranches.contains(b)) {
                    p.add(id + ".analysis.permittedVerdicts", "branch " + b + " has no permitted verdict");
                }
            }
            for (JsonNode v : verdictEntries("prohibitedVerdicts", a.get("prohibitedVerdicts"), 0)) {
                if (permittedPairs.contains(v.path("verdict").asText() + "|" + v.path("branch").asText())) {
                    p.add(id + ".analysis.prohibitedVerdicts", "a verdict cannot be both permitted and prohibited");
                }
            }
            for (JsonNode c : EvalJson.array(p, id + ".analysis.prohibitedConclusions", a.get("prohibitedConclusions"), 1, 12)) {
                EvalJson.text(p, id + ".analysis.prohibitedConclusions[]", c, 400);
            }
        }

        Set<String> stopKinds(String key, JsonNode n) {
            Set<String> out = new LinkedHashSet<>();
            for (JsonNode k : EvalJson.array(p, id + ".analysis." + key, n, 0, 2)) {
                if (!k.isTextual() || !Contract.STOP_KINDS.contains(k.textValue()) || !out.add(k.textValue())) {
                    p.add(id + ".analysis." + key, "must list distinct known stop factor kinds");
                }
            }
            return out;
        }

        List<JsonNode> verdictEntries(String key, JsonNode n, int min) {
            List<JsonNode> ok = new ArrayList<>();
            List<JsonNode> items = EvalJson.array(p, id + ".analysis." + key, n, min, 12);
            for (int i = 0; i < items.size(); i++) {
                JsonNode v = items.get(i);
                String path = id + ".analysis." + key + "[" + i + "]";
                if (!EvalJson.object(p, path, v, Set.of("verdict", "branch", "reason"), Set.of())) {
                    continue;
                }
                boolean good = true;
                if (!Contract.VERDICTS.contains(v.path("verdict").asText())) {
                    p.add(path + ".verdict", "unknown verdict");
                    good = false;
                }
                if (!branchIds.contains(v.path("branch").asText())) {
                    p.add(path + ".branch", "unknown confirmation branch");
                    good = false;
                }
                if (EvalJson.text(p, path + ".reason", v.get("reason"), 600) == null) {
                    good = false;
                }
                if (good) {
                    ok.add(v);
                }
            }
            return ok;
        }

        void criteria() {
            JsonNode c = s.get("criteria");
            if (!EvalJson.object(p, id + ".criteria", c, new HashSet<>(criterionIds), Set.of())) {
                return;
            }
            for (String cid : criterionIds) {
                JsonNode e = c.get(cid);
                String path = id + ".criteria." + cid;
                if (!EvalJson.object(p, path, e, Set.of("applicable", "expectation"),
                        Set.of("notApplicableReason", "notApplicableReasonRu"))) {
                    continue;
                }
                Boolean applicable = EvalJson.bool(p, path + ".applicable", e.get("applicable"));
                EvalJson.text(p, path + ".expectation", e.get("expectation"), 600);
                if (applicable != null) {
                    if (applicable && (e.has("notApplicableReason") || e.has("notApplicableReasonRu"))) {
                        p.add(path, "an applicable criterion must not carry a not-applicable reason");
                    }
                    if (!applicable) {
                        EvalJson.text(p, path + ".notApplicableReason", e.get("notApplicableReason"), 400);
                        String ru = EvalJson.text(p, path + ".notApplicableReasonRu", e.get("notApplicableReasonRu"), 600);
                        if (ru != null && (!CYRILLIC.matcher(ru).find() || ru.length() < 40)) {
                            p.add(path + ".notApplicableReasonRu", "must be a readable Russian explanation (at least 40 characters)");
                        }
                    }
                }
            }
        }
    }
}
