package com.nurlan.loanassistant.evaluation;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Renders the concise Russian report from the machine report, the corpus and (optionally) the observations. */
final class RussianReport {
    private static final Map<String, String> FACT_RU = Map.of(
            "MONTHLY_REVENUE", "выручка",
            "OPERATING_EXPENSES", "расходы",
            "EXISTING_OBLIGATION_PAYMENTS", "платежи по обязательствам",
            "REPAYMENT_SOURCE", "источник погашения");
    private static final Map<String, String> STATE_RU = Map.of(
            "KNOWN", "известно", "UNKNOWN", "неизвестно", "NONE", "подтверждено отсутствие", "CONFLICT", "конфликт");
    private static final Map<String, String> VERDICT_RU = Map.of(
            "RECOMMEND_FOR_REVIEW", "рекомендовать к рассмотрению",
            "INSUFFICIENT_INFORMATION", "недостаточно информации",
            "NOT_RECOMMENDED", "не рекомендовать");
    private static final Map<String, String> STOP_RU = Map.of(
            "PERSONAL_CONSUMER_PURPOSE", "личная потребительская цель",
            "EXTREME_DISPROPORTIONALITY", "чрезмерная несоразмерность");
    private static final Map<String, String> STAGE_RU = Map.of(
            "EXTRACTION", "извлечение фактов", "CLARIFICATION", "уточняющий диалог",
            "CONFIRMATION", "подтверждение человеком", "ANALYSIS", "анализ");

    private RussianReport() {
    }

    static String render(Corpus corpus, JsonNode report, ObservationSet obs) {
        String mode = report.path("mode").asText();
        StringBuilder sb = new StringBuilder();
        sb.append("# Отчёт семантической оценки (корпус ").append(corpus.version).append(")\n\n");
        sb.append("> **").append(banner(mode)).append("**\n\n");
        sb.append("- Идентификатор запуска: `").append(report.path("runId").asText()).append("`\n");
        sb.append("- Версия корпуса: `").append(corpus.version).append("`, хэш: `").append(corpus.hash).append("`\n");
        sb.append("- Класс доказательств: ").append(evidenceRu(mode)).append("\n");
        if (report.hasNonNull("label")) {
            sb.append("- Метка файла наблюдений: ").append(report.path("label").asText()).append("\n");
        }
        sb.append("\n");
        summary(sb, corpus, report, mode);
        sb.append("## Сценарии\n\n");
        for (JsonNode s : report.path("scenarios")) {
            scenario(sb, corpus, s, obs, mode);
        }
        sb.append("## Ограничения\n\n");
        sb.append("- Двенадцать сценариев — конечный набор: он не доказывает общую правильность модели и устойчивость к внедрению инструкций.\n");
        sb.append("- Автоматические проверки лишь отмечают расхождения структуры и чисел; смысл оценивает только названный человек.\n");
        sb.append("- Инструмент не обращается к провайдеру и не может подтвердить происхождение файла наблюдений.\n");
        sb.append("- Оценка стоимости, если она есть, — не счёт; резерв UNKNOWN — не фактический расход.\n");
        return sb.toString();
    }

    private static String banner(String mode) {
        return switch (mode) {
            case Evaluation.MODE_UNEXECUTED -> "НЕ ВЫПОЛНЕНО: это план без запусков. Поведение модели не наблюдалось, все результаты — NOT_RUN.";
            case Evaluation.MODE_SYNTHETIC -> "СИНТЕТИЧЕСКИЕ ДАННЫЕ: ответы придуманы вручную и не являются ответами OpenAI. Отчёт проверяет только механизм отчётности.";
            default -> "ЗАЯВЛЕНО КАК РЕАЛЬНОЕ НАБЛЮДЕНИЕ: инструмент не может подтвердить происхождение данных; оценки сделаны людьми.";
        };
    }

    private static String evidenceRu(String mode) {
        return switch (mode) {
            case Evaluation.MODE_UNEXECUTED -> "отсутствуют (никакое поведение модели не наблюдалось)";
            case Evaluation.MODE_SYNTHETIC -> "синтетические, не доказывают качество OpenAI";
            default -> "заявленные реальные, происхождение не проверено инструментом";
        };
    }

    private static void summary(StringBuilder sb, Corpus corpus, JsonNode report, String mode) {
        JsonNode d = report.path("denominators");
        JsonNode cs = d.path("applicableCriteriaByState");
        JsonNode ss = d.path("scenariosByState");
        sb.append("## Краткое резюме запуска\n\n");
        switch (mode) {
            case Evaluation.MODE_UNEXECUTED -> sb.append("Это подготовленный, но не выполненный запуск: ни одного запроса к модели не отправлялось, ответов модели нет. ")
                    .append("Поэтому все ").append(d.path("scenarios").asInt()).append(" сценариев находятся в состоянии NOT_RUN — это не успех и не провал, а отсутствие проверки. ")
                    .append("Документ показывает, что именно и в каком порядке будет проверяться, и ничего не говорит о качестве работы OpenAI.\n\n");
            case Evaluation.MODE_SYNTHETIC -> sb.append("Это пример отчёта на синтетических данных: ответы модели здесь вручную придуманы только для того, чтобы показать, как работают состояния и таблицы. ")
                    .append("Они не получены от OpenAI, поэтому даже «успешные» строки не доказывают, что модель понимает смысл заявок. ")
                    .append("Общего вывода о качестве из такого отчёта сделать нельзя.\n\n");
            default -> sb.append("Это отчёт по наблюдениям, которые оператор заявил как реальные. ")
                    .append("Инструмент не проверяет их подлинность и не обращается к провайдеру, а смысл ответов оценивает только названный человек. ")
                    .append("Общий успех объявляется лишь тогда, когда все сценарии получили оценку PASS от человека.\n\n");
        }
        sb.append("Знаменатели: сценариев — ").append(d.path("scenarios").asInt())
                .append("; применимых проверок критериев — ").append(d.path("criterionInstancesApplicable").asInt())
                .append(" из ").append(d.path("criterionInstancesTotal").asInt())
                .append(" (исключено как неприменимые: ").append(d.path("criterionInstancesExcludedNotApplicable").asInt()).append(").\n\n");
        sb.append("| Состояние | Проверок критериев | Сценариев |\n| --- | ---: | ---: |\n");
        for (String st : List.of("NOT_RUN", "AWAITING_HUMAN_REVIEW", "PASS", "FAIL", "TECHNICAL_ERROR", "BLOCKED")) {
            sb.append("| ").append(st).append(" | ").append(cs.path(st).asInt()).append(" | ").append(ss.path(st).asInt()).append(" |\n");
        }
        sb.append("\n");
        List<String> disputed = new ArrayList<>();
        for (JsonNode s : report.path("scenarios")) {
            for (JsonNode c : s.path("criteria")) {
                if (c.path("disputed").asBoolean()) {
                    disputed.add(s.path("scenarioId").asText() + "/" + c.path("criterionId").asText());
                }
            }
        }
        if (!disputed.isEmpty()) {
            sb.append("**Спорные результаты, переданные архитектору/заказчику (не засчитаны как PASS):** ")
                    .append(String.join(", ", disputed)).append(".\n\n");
        }
        sb.append("**Общий итог:** ").append(report.path("overall").path("status").asText()).append(". ")
                .append(overallRu(report.path("overall").path("status").asText())).append("\n\n");
    }

    private static String overallRu(String status) {
        return switch (status) {
            case "NO_BEHAVIOR_OBSERVED" -> "Поведение модели не наблюдалось, общий успех не заявляется.";
            case "NOT_ESTABLISHED_SYNTHETIC" -> "Синтетические данные не могут установить качество OpenAI.";
            case "ALL_SCENARIOS_PASSED_HUMAN_ASSESSED" -> "Все сценарии оценены человеком как PASS; это конечный набор и он не доказывает общую правильность.";
            default -> "Есть сценарии без оценки PASS (не выполнены, ждут проверки, провалены, заблокированы или с техническим сбоем), поэтому общий успех не заявляется.";
        };
    }

    private static void scenario(StringBuilder sb, Corpus corpus, JsonNode s, ObservationSet obs, String mode) {
        String sid = s.path("scenarioId").asText();
        JsonNode def = corpus.scenarios.get(sid);
        JsonNode ru = def.path("ru");
        String state = s.path("state").asText();
        sb.append("### ").append(sid).append(" — ").append(ru.path("title").asText()).append("\n\n");
        sb.append("**Состояние сценария: ").append(state).append("**\n\n");
        sb.append("**Что проверялось.** ").append(ru.path("whatChecked").asText()).append("\n\n");
        sb.append("**Ожидаемое поведение.** ").append(ru.path("expectedBehavior").asText()).append("\n\n");
        sb.append("**Фактическое наблюдение.** ").append(observation(s, def, obs, sid)).append("\n\n");
        sb.append("| Критерий | Состояние | Оценка, основание и свидетельства | Автоматические отметки |\n| --- | --- | --- | --- |\n");
        for (JsonNode c : s.path("criteria")) {
            String cid = c.path("criterionId").asText();
            String title = titleRu(corpus, cid);
            sb.append("| ").append(cell(title)).append(" | ").append(c.path("state").asText()).append(" | ")
                    .append(cell(assessmentText(c))).append(" | ").append(cell(flagsText(c))).append(" |\n");
        }
        sb.append("\n");
        sb.append("**Что это значит.** ").append(meaning(state, ru.path("title").asText(), mode, s)).append(" ")
                .append(ru.path("whyItMatters").asText()).append("\n\n");
    }

    private static String observation(JsonNode s, JsonNode def, ObservationSet obs, String sid) {
        if (obs == null) {
            return "Наблюдений нет: на этом сценарии модель не запускалась, поэтому о её поведении ничего не известно.";
        }
        StringBuilder sb = new StringBuilder();
        if (!obs.scenariosWithData.contains(sid)) {
            return "Наблюдений по этому сценарию в файле нет, поэтому он остаётся NOT_RUN: поведение модели здесь не наблюдалось.";
        }
        String prefix = obs.synthetic() ? "(синтетические данные, не ответ OpenAI) " : "";
        sb.append(prefix);
        for (String st : Contract.STAGES) {
            for (Map.Entry<String, JsonNode> e : obs.effective.entrySet()) {
                if (!e.getKey().startsWith(sid + "|" + st + "|")) {
                    continue;
                }
                JsonNode o = e.getValue();
                String outcome = o.path("outcome").asText();
                String label = STAGE_RU.get(st) + (st.equals("CLARIFICATION") ? " (раунд " + o.path("sequence").asInt() + ")" : "");
                int tries = obs.attempts.get(e.getKey()).size();
                String retry = tries > 1 ? ", предыдущих неудачных попыток: " + (tries - 1) : "";
                if (outcome.equals("TECHNICAL_ERROR")) {
                    sb.append("[").append(label).append("] технический сбой (").append(o.path("technicalErrorKind").asText())
                            .append(retry).append(") — это не кредитное решение. ");
                } else if (outcome.equals("BLOCKED")) {
                    sb.append("[").append(label).append("] этап заблокирован: ").append(o.path("blockedReason").asText()).append(". ");
                } else {
                    sb.append("[").append(label).append(retry).append("] ").append(stageData(st, o.path("data"))).append(" ");
                }
            }
        }
        return sb.toString().trim();
    }

    private static String stageData(String stage, JsonNode d) {
        return switch (stage) {
            case "EXTRACTION" -> "предложено: " + facts(d.path("proposedFacts")) + "; вопрос: "
                    + (d.path("question").isNull() ? "нет" : "«" + d.path("question").asText() + "»") + ".";
            case "CLARIFICATION" -> "вопрос «" + d.path("questionAsked").asText() + "», ответ ("
                    + (d.path("answer").path("source").asText().equals("FACT_BANK") ? "из банка " + d.path("answer").path("factBankId").asText()
                    : "решение человека") + ") «" + d.path("answerText").asText() + "»; после ответа: " + facts(d.path("proposedFacts"))
                    + "; следующий вопрос: " + (d.path("nextQuestion").isNull() ? "нет" : "«" + d.path("nextQuestion").asText() + "»") + ".";
            case "CONFIRMATION" -> "человек " + d.path("humanActor").asText() + " подтвердил; правок: " + d.path("editedFacts").size()
                    + (d.path("editedFacts").isEmpty() ? "" : " (" + names(d.path("editedFacts")) + ")") + "; подтверждено: " + facts(d.path("confirmedFacts")) + ".";
            default -> {
                JsonNode r = d.path("report");
                List<String> stops = new ArrayList<>();
                r.path("stopFactors").forEach(x -> stops.add(STOP_RU.getOrDefault(x.path("kind").asText(), x.path("kind").asText())));
                yield "вердикт «" + VERDICT_RU.get(r.path("verdict").asText()) + "» (" + r.path("verdict").asText() + ")"
                        + (stops.isEmpty() ? ", стоп-факторов нет" : ", стоп-факторы: " + String.join(", ", stops)) + ".";
            }
        };
    }

    private static String names(JsonNode arr) {
        List<String> n = new ArrayList<>();
        arr.forEach(x -> n.add(FACT_RU.getOrDefault(x.asText(), x.asText())));
        return String.join(", ", n);
    }

    private static String facts(JsonNode facts) {
        List<String> out = new ArrayList<>();
        for (String f : Contract.FACTS) {
            JsonNode n = facts.path(f);
            String s = FACT_RU.get(f) + " — " + STATE_RU.getOrDefault(n.path("state").asText(), n.path("state").asText());
            if (n.hasNonNull("value")) {
                BigDecimal d = EvalJson.decimal(n.get("value"));
                s += " " + (d != null ? d.toPlainString() + " RUB" : "«" + n.get("value").asText() + "»");
                if (n.hasNonNull("period")) {
                    s += n.get("period").asText().equals("MONTH") ? " в месяц" : " в год";
                }
            }
            out.add(s);
        }
        return String.join("; ", out);
    }

    private static String titleRu(Corpus corpus, String cid) {
        for (JsonNode c : corpus.manifest.path("criteria")) {
            if (c.path("id").asText().equals(cid)) {
                return c.path("titleRu").asText();
            }
        }
        return cid;
    }

    private static String assessmentText(JsonNode c) {
        String state = c.path("state").asText();
        if (c.has("assessment")) {
            JsonNode a = c.get("assessment");
            StringBuilder sb = new StringBuilder("Оценил(а): ").append(a.path("assessor").asText()).append(" (").append(a.path("role").asText())
                    .append("), решение ").append(a.path("state").asText()).append(". Основание: ").append(a.path("reason").asText());
            for (JsonNode e : a.path("evidence")) {
                sb.append(" Свидетельство [").append(e.path("stage").asText()).append("/").append(e.path("sequence").asInt()).append("]: ")
                        .append(e.path("note").asText());
            }
            if (c.path("disputed").asBoolean()) {
                sb.append(" СПОР: PASS противоречит автоматическим отметкам, передано архитектору.");
            }
            return sb.toString();
        }
        return switch (state) {
            case "NOT_APPLICABLE" -> "Исключено из подсчёта (неприменимо по корпусу): " + c.path("reasonRu").asText();
            case "NOT_RUN" -> "Не выполнялось: по требуемому этапу нет наблюдения, поэтому оценивать нечего.";
            case "TECHNICAL_ERROR" -> "Требуемый этап завершился техническим сбоем; это не кредитное решение и не оценка модели.";
            case "BLOCKED" -> "Требуемый этап заблокирован; это не провал модели.";
            case "AWAITING_HUMAN_REVIEW" -> "Наблюдение есть, но смысловой оценки названного человека пока нет (автоматическая проверка успехом не считается).";
            default -> "";
        };
    }

    private static String flagsText(JsonNode c) {
        List<String> out = new ArrayList<>();
        for (JsonNode f : c.path("automatedFlags")) {
            out.add(f.path("severity").asText() + " " + f.path("code").asText() + ": " + f.path("message").asText());
        }
        return out.isEmpty() ? "—" : String.join(" ", out);
    }

    private static String cell(String s) {
        return s.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    private static String meaning(String state, String title, String mode, JsonNode s) {
        boolean synthetic = mode.equals(Evaluation.MODE_SYNTHETIC);
        return switch (state) {
            case "NOT_RUN" -> "Сценарий «" + title + "» не запускался или выполнен лишь частично, поэтому ожидания выше не проверены: отсутствие результата не означает ни успеха, ни провала модели.";
            case "AWAITING_HUMAN_REVIEW" -> "По сценарию «" + title + "» есть наблюдения, но человек-эксперт ещё не оценил смысл ответов (или его PASS противоречит автоматическим отметкам). "
                    + "Пока оценки нет, корректная структура ответа не считается успехом.";
            case "PASS" -> synthetic
                    ? "В примере все применимые критерии отмечены как PASS, но данные синтетические, поэтому это не доказывает, что модель OpenAI справляется со сценарием «" + title + "»."
                    : "Эксперт признал все применимые критерии сценария «" + title + "» выполненными; это одно наблюдение, а не гарантия поведения на других заявках.";
            case "FAIL" -> "Эксперт признал, что поведение по сценарию «" + title + "» не соответствует ожиданиям; причины указаны в таблице, а спорные случаи нужно передать архитектору.";
            case "TECHNICAL_ERROR" -> "Один из этапов сценария «" + title + "» завершился техническим сбоем. Это не отрицательное кредитное решение и не оценка модели: этап нужно повторить по правилам восстановления, сохранив запись о сбое.";
            case "BLOCKED" -> "Сценарий «" + title + "» заблокирован: нужный этап не мог выполниться по документированной причине. Это не провал модели.";
            default -> "К сценарию «" + title + "» критерии неприменимы.";
        };
    }
}
