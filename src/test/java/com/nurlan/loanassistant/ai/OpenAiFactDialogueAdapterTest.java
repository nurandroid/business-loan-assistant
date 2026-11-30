package com.nurlan.loanassistant.ai;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import okhttp3.EventListener;
import org.junit.jupiter.api.*;
import java.time.Duration;
import java.util.*;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.*;
class OpenAiFactDialogueAdapterTest {
 final OpenAiBusinessFactsExtractorTest stub=new OpenAiBusinessFactsExtractorTest();
 @BeforeEach void start() throws Exception { stub.start(); }
 @AfterEach void stop() { stub.stop(); }
 FactDialogueInput input(int rounds) { return input(rounds,FactDialogueContract.QUESTION_AND_READINESS); }
 FactDialogueInput factsOnlyInput(int rounds) { return input(rounds,FactDialogueContract.FACTS_ONLY); }
 FactDialogueInput input(int rounds,FactDialogueContract contract) {
  var history=new ArrayList<FactDialogueInput.Round>();
  for(int i=1;i<=rounds;i++) history.add(new FactDialogueInput.Round(i,"Revenue?","Revenue "+(900000-i*40000)+" RUB monthly."));
  return new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT,7,"Revenue 900000 RUB monthly.",rounds,history,contract);
 }
 OpenAiFactDialogueAdapter adapter() { return OpenAiFactDialogueAdapter.forLocalTests(stub.url,Duration.ofSeconds(2),Duration.ofSeconds(5),EventListener.NONE); }
 ObjectNode wire(boolean sufficient,boolean question) {
  var root=OpenAiBusinessFactsExtractorTest.JSON.createObjectNode().put("capacityExceeded",false);
  var r=root.putObject("result"); r.set("facts",OpenAiBusinessFactsExtractorTest.empty()); r.put("sufficient",sufficient);
  if(question) r.putObject("question").put("text","Expenses?"); else r.putNull("question"); return root;
 }
 FactDialogueResult run(ObjectNode w,int rounds) throws Exception { stub.ok(w.toString()); return adapter().process(input(rounds)); }
 void invalid(ObjectNode w,int rounds) throws Exception {
  stub.ok(w.toString()); int count=stub.requests.size();
  assertThatThrownBy(()->adapter().process(input(rounds))).isInstanceOfSatisfying(ExtractionException.class,e->{assertThat(e.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);assertThat(e.getCause()).isNull();});
  assertThat(stub.requests.size()).isEqualTo(count+1);
 }
 @Test void historyAndFifthCorrectionKeepAllSixSources() throws Exception {
  var w=wire(false,false); var f=(ObjectNode)w.path("result").path("facts").path("monthlyRevenue");
  f.put("state","CONFLICT").put("conflictDescription","Different revenue claims");
  for(int i=0;i<=5;i++) {
   var c=OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(900000-i*40000),"MONTH","Revenue "+(900000-i*40000)+" RUB monthly.");
   c.put("origin",i==0?"SOURCE_TEXT":"USER_ANSWER"); if(i==0)c.putNull("round");else c.put("round",i);
   f.withArray("candidates").add(c);
  }
  var result=run(w,5); assertThat(result.result().facts().monthlyRevenue().candidates()).hasSize(6);
  assertThat(result.result().facts().monthlyRevenue().candidates().getLast().round()).isEqualTo(5);
  var req=stub.requests.getFirst();
  assertThat(req.path("reasoning").path("effort").asText()).isEqualTo("none");
  assertThat(req.path("max_output_tokens").asInt()).isEqualTo(32768); assertThat(req.path("store").booleanValue()).isFalse();assertThat(req.has("tools")).isFalse();
  var sent=OpenAiBusinessFactsExtractorTest.JSON.readTree(req.path("input").asText());
  assertThat(sent.path("history").size()).isEqualTo(5);assertThat(sent.path("history").get(4).path("answer").asText()).isEqualTo(input(5).history().getLast().answer());
  Files.writeString(Path.of("target/fact-dialogue-samples.json"),OpenAiBusinessFactsExtractorTest.JSON.writeValueAsString(List.of(Map.of("wire",w.toString(),"public",OpenAiBusinessFactsExtractorTest.JSON.writeValueAsString(result.result())))));
 }
 @Test void zeroAndFifthRoundConsistencyAndOverflow() throws Exception {
  assertThat(run(wire(false,true),0).result().question()).isNotNull();
  assertThat(run(wire(false,false),5).result().sufficient()).isFalse();
  invalid(wire(false,false),0);invalid(wire(true,true),0);invalid(wire(false,true),5);
  // TASK-023: sufficient=true with UNKNOWN facts and no question is a valid early end of the clarification (see sufficientEndsClarification...).
  var overflow=wire(false,false).put("capacityExceeded",true); invalid(overflow,5);
  overflow.putNull("result");invalid(overflow,5);
  Files.writeString(Path.of("target/fact-dialogue-overflow.json"),overflow.toString());
  overflow.put("capacityExceeded",false);invalid(overflow,5);
 }
 /** TASK-023 decision: sufficient = ready to hand the facts to the person; it no longer requires KNOWN/NONE. */
 @Test void sufficientEndsClarificationEvenWithUnknownButNeverWithConflict() throws Exception {
  for(int rounds:List.of(0,1,4)) {
   var done=run(wire(true,false),rounds);
   assertThat(done.result().sufficient()).isTrue();assertThat(done.result().question()).isNull();
   var facts=done.result().facts();
   for(var f:List.of(facts.monthlyRevenue(),facts.operatingExpenses(),facts.existingObligationPayments())) {
    assertThat(f.state().name()).isEqualTo("UNKNOWN");assertThat(f.value()).isNull();assertThat(f.period()).isNull();assertThat(f.candidates()).isEmpty();
   }
  }
  // sufficiency and the next question stay consistent before round five, and a fifth question is still forbidden
  invalid(wire(true,true),0);invalid(wire(false,false),0);invalid(wire(false,false),4);invalid(wire(false,true),5);invalid(wire(true,true),5);
  assertThat(run(wire(false,true),0).result().question()).isNotNull();
  assertThat(run(wire(false,false),5).result().question()).isNull();
  // an unresolved CONFLICT may not end the clarification early, with or without other UNKNOWN facts
  var conflict=wire(true,false);var f=(ObjectNode)conflict.path("result").path("facts").path("monthlyRevenue");
  f.put("state","CONFLICT").put("conflictDescription","Different revenue claims");
  for(int i=0;i<2;i++) {
   var c=OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(i==0?900000:700000),"MONTH","Revenue 900000 RUB monthly.");
   c.put("origin","SOURCE_TEXT").putNull("round");f.withArray("candidates").add(c);
  }
  invalid(conflict,0);
  // the same conflict without sufficiency (question present) remains valid, as before
  var open=wire(false,true);((ObjectNode)open.path("result")).set("facts",conflict.path("result").path("facts").deepCopy());
  assertThat(run(open,0).result().facts().monthlyRevenue().state().name()).isEqualTo("CONFLICT");
 }
 /** Other fact rules are untouched by the sufficiency change. */
 @Test void sufficientDoesNotRelaxFactStructureNoneOrProvenance() throws Exception {
  var knownNoSupport=wire(true,false);var facts=(ObjectNode)knownNoSupport.path("result").path("facts");
  ((ObjectNode)facts.path("monthlyRevenue")).put("state","KNOWN").put("value",900000).put("period","MONTH");invalid(knownNoSupport,0);
  var zeroAsUnknown=wire(true,false);((ObjectNode)zeroAsUnknown.path("result").path("facts").path("existingObligationPayments")).put("value",0);invalid(zeroAsUnknown,0);
  var unknownWithPeriod=wire(true,false);((ObjectNode)unknownWithPeriod.path("result").path("facts").path("existingObligationPayments")).put("period","MONTH");invalid(unknownWithPeriod,0);
  var noneRevenue=wire(true,false);((ObjectNode)noneRevenue.path("result").path("facts").path("monthlyRevenue")).put("state","NONE");invalid(noneRevenue,0);
  var foreignQuote=wire(true,false);var rf=(ObjectNode)foreignQuote.path("result").path("facts").path("existingObligationPayments");
  rf.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(null,null,"quote absent from description").put("origin","SOURCE_TEXT").putNull("round"));invalid(foreignQuote,0);
  var userEdit=wire(true,false);var uf=(ObjectNode)userEdit.path("result").path("facts").path("existingObligationPayments");
  uf.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(null,null,"Revenue 900000 RUB monthly.").put("origin","USER_EDIT").putNull("round"));invalid(userEdit,0);
 }
 /** Historical TASK-023 content only: the v2 file carries the new sufficiency meaning and stays on top of the v1 text. Not the REAL adapter's current instruction (v4). */
 @Test void historicalInstructionV2CarriesSufficiencyMeaningOverV1() throws Exception {
  String v1=new String(getClass().getResourceAsStream("/ai/fact-dialogue-instruction-v1.txt").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
  String v2=new String(getClass().getResourceAsStream("/ai/fact-dialogue-instruction-v2.txt").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
  assertThat(v1).contains("true is forbidden with UNKNOWN or CONFLICT");
  assertThat(v2).doesNotContain("forbidden with UNKNOWN or CONFLICT").contains("True is forbidden with CONFLICT")
   .contains("readiness to end the clarification").contains("not know").contains("Do not end early merely because a fact is UNKNOWN")
   .contains("never means that the financial data are enough for a positive analysis").contains("Never present UNKNOWN as zero");
  assertThat(v2.replace(v1.substring(0,v1.indexOf("Sufficient means")),"")).startsWith("Sufficient means readiness");
 }
 static String res(String name) throws Exception { return new String(OpenAiFactDialogueAdapterTest.class.getResourceAsStream("/ai/"+name).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8); }
 /** Historical instruction content is pinned with LF normalization for Windows/Linux checkouts. */
 @Test void historicalInstructionContentsRemainUnchanged() throws Exception {
  var expected=Map.of("v1","2F30E390549CA0A84E63982827421D46A81D3D318F466CA6BD012E9F54A312DE",
   "v2","486468152A407016246E14F00C6346BEC0106782C91F520254ADFA15D0EE44B0",
   "v3","3009EF5B122E8E9BC4240E31AAB322C1D4488BBB257C3BCDD011348464199F31",
   "v4","2541E1E70CE76CBCAA475C87DC5B67FB5CD18226B83D70CF0E31BB50B46B2C98");
  for(var e:expected.entrySet()) {
   byte[] bytes=res("fact-dialogue-instruction-"+e.getKey()+".txt").replace("\r\n","\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
   assertThat(HexFormat.of().withUpperCase().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo(e.getValue());
  }
 }
 /** TASK-031: v4 is a new file that keeps v3 and appends UNKNOWN/NONE repayment-source guidance; the request carries exactly its bytes. */
 @Test void instructionV4IsWiredAndRequestIsOtherwiseUnchanged() throws Exception {
  String v2=res("fact-dialogue-instruction-v2.txt"),v3=res("fact-dialogue-instruction-v3.txt"),v4=res("fact-dialogue-instruction-v4.txt");
  assertThat(FactDialogueContract.QUESTION_AND_READINESS.instructionVersion()).isEqualTo("v4");
  // v3 keeps the whole v2 text and v4 the whole v3 text (line endings normalised); each only appends guidance
  assertThat(v3.replace("\r\n","\n")).startsWith(v2.replace("\r\n","\n")).isNotEqualTo(v2.replace("\r\n","\n"));
  assertThat(v4.replace("\r\n","\n")).startsWith(v3.replace("\r\n","\n")).isNotEqualTo(v3.replace("\r\n","\n"));
  // the appended guidance maps an undetermined source to UNKNOWN and an explicit absence to NONE, with its own examples
  String added=v4.replace("\r\n","\n").substring(v3.replace("\r\n","\n").length());
  assertThat(added).contains("UNKNOWN").contains("NONE").contains("Ещё не решил, из чего платить.").contains("Источника для погашения нет.")
   .doesNotContain("пока не определён");
  assertThat(v4).contains("Сведений о действующих кредитах у меня сейчас нет.").contains("Не знаю, есть ли кредиты.").contains("Договор недоступен.")
   .contains("Действующих кредитов и других обязательств нет.").contains("never NONE and never zero");
  var history=List.of(new FactDialogueInput.Round(1,"Платежи по кредитам?","Сведений о действующих кредитах у меня сейчас нет."),
   new FactDialogueInput.Round(2,"Выручка?","Сведений о действующих кредитах у меня сейчас нет."));
  var in=new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT,7,"Расходы 400000 рублей в месяц.",2,history);
  stub.ok(wire(false,true).toString());
  var result=adapter().process(in);
  assertThat(result.metadata().instructionVersion()).isEqualTo("v4");assertThat(result.metadata().schemaVersion()).isEqualTo("v1");
  var req=stub.requests.getFirst();
  assertThat(req.path("instructions").asText()).isEqualTo(v4);
  assertThat(req.path("model").asText()).isEqualTo(OpenAiFactDialogueAdapter.MODEL);
  assertThat(req.path("max_output_tokens").asInt()).isEqualTo(32768);assertThat(req.path("reasoning").path("effort").asText()).isEqualTo("none");
  assertThat(req.path("store").booleanValue()).isFalse();assertThat(req.has("tools")).isFalse();
  assertThat(req.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v1");
  assertThat(req.path("text").path("format").path("strict").asBoolean()).isTrue();
  assertThat(req.path("text").path("format").path("schema")).isEqualTo(OpenAiBusinessFactsExtractorTest.JSON.readTree(res("fact-dialogue-schema-v1.json")));
  var sent=OpenAiBusinessFactsExtractorTest.JSON.readTree(req.path("input").asText());
  assertThat(sent.path("businessDescription").asText()).isEqualTo("Расходы 400000 рублей в месяц.");
  assertThat(sent.path("history").size()).isEqualTo(2);
  for(int i=0;i<2;i++){assertThat(sent.path("history").get(i).path("answer").asText()).isEqualTo("Сведений о действующих кредитах у меня сейчас нет.");assertThat(sent.path("history").get(i).path("number").asInt()).isEqualTo(i+1);}
  assertThat(sent.path("history").get(0).path("question").asText()).isEqualTo("Платежи по кредитам?");
 }
 /** Representative local failures carry the same instruction version in their metadata. */
 @Test void failureMetadataReportsInstructionV4() throws Exception {
  stub.ok(wire(true,true).toString());
  assertThatThrownBy(()->adapter().process(input(0))).isInstanceOfSatisfying(ExtractionException.class,e->assertThat(e.metadata().instructionVersion()).isEqualTo("v4"));
  stub.http(503);stub.http(503);
  assertThatThrownBy(()->adapter().process(input(0))).isInstanceOfSatisfying(ExtractionException.class,e->assertThat(e.metadata().instructionVersion()).isEqualTo("v4"));
 }
 /** Structural validity of sufficient=true with UNKNOWN is deliberately preserved (covered above); a quote's presence is not a semantic oracle. */
 @Test void validatorStillAcceptsUnknownWithUnrelatedSourceQuoteBecauseJavaIsNotASemanticOracle() throws Exception {
  var w=wire(true,false);var f=(ObjectNode)w.path("result").path("facts").path("existingObligationPayments");
  f.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 900000 RUB monthly.").put("origin","SOURCE_TEXT").putNull("round"));
  assertThat(run(w,0).result().facts().existingObligationPayments().state().name()).isEqualTo("UNKNOWN");
 }
 /** Shape/provenance checks of the hand-written regression fixture. They cannot show that any model follows the expectations. */
 @Test void supplementalFixtureIsLabelledHandWrittenAndWellFormed() throws Exception {
  var root=OpenAiBusinessFactsExtractorTest.JSON.readTree(getClass().getResourceAsStream("/evaluation-supplement/dialogue-v3-regression-cases.json"));
  assertThat(root.path("provenance").asText()).startsWith("HAND_WRITTEN");
  assertThat(root.path("label").asText()).contains("hand-written").contains("None is an observed model output");
  assertThat(root.has("observedOutput")||root.has("modelOutput")).isFalse();
  var ids=new HashSet<String>();var variantTexts=new HashSet<String>();
  for(var c:root.path("cases")) {
   assertThat(ids.add(c.path("id").asText())).isTrue();
   assertThat(c.path("distinction").asText()).isNotBlank();assertThat(c.path("source").asText()).isNotBlank();
   assertThat(c.path("expect").path("fact").asText()).isIn("MONTHLY_REVENUE","OPERATING_EXPENSES","EXISTING_OBLIGATION_PAYMENTS","REPAYMENT_SOURCE");
   assertThat(c.path("expect").path("state").asText()).isIn("KNOWN","UNKNOWN","NONE","CONFLICT");
   assertThat(c.has("output")||c.has("response")||c.has("observed")).isFalse();
   // internal consistency of hand-written expectations only (not a semantic oracle)
   var topics=List.of("MONTHLY_REVENUE","OPERATING_EXPENSES","EXISTING_OBLIGATION_PAYMENTS","REPAYMENT_SOURCE");
   var expectNodes=new ArrayList<JsonNode>();expectNodes.add(c.path("expect"));if(c.path("expect").has("additional"))expectNodes.add(c.path("expect").path("additional"));
   for(var ex:expectNodes) {
    String fact=ex.path("fact").asText(),state=ex.path("state").asText();
    assertThat(fact).isIn(topics);assertThat(state).isIn("KNOWN","UNKNOWN","NONE","CONFLICT");
    boolean money=!fact.equals("REPAYMENT_SOURCE");
    if(state.equals("KNOWN")&&money){assertThat(ex.path("value").isNumber()).isTrue();assertThat(ex.path("value").decimalValue().signum()).isGreaterThanOrEqualTo(0);assertThat(ex.path("period").asText()).isIn("MONTH","YEAR");}
    else{assertThat(ex.has("value")).isFalse();assertThat(ex.has("period")).isFalse();}
    for(var fs:ex.path("forbiddenStates")){assertThat(fs.asText()).isIn("KNOWN","UNKNOWN","NONE","CONFLICT");assertThat(fs.asText()).isNotEqualTo(state);}
    if(ex.has("value"))for(var fv:ex.path("forbiddenValues"))assertThat(fv.decimalValue().compareTo(ex.path("value").decimalValue())).isNotZero();
    for(var fv:ex.path("forbiddenValues"))assertThat(fv.isNumber()).isTrue();
   }
   var d=c.path("expect").path("dialogue");
   var requested=new HashSet<String>();var forbidden=new HashSet<String>();
   for(String k:List.of("questionTopic","preferredNextTopic")) if(d.has(k)){assertThat(d.path(k).asText()).isIn(topics);requested.add(d.path(k).asText());}
   for(String k:List.of("mustNotAskQuestionTopic","mustNotRepeatQuestionTopic")) if(d.has(k)){assertThat(d.path(k).asText()).isIn(topics);forbidden.add(d.path(k).asText());}
   assertThat(Collections.disjoint(requested,forbidden)).isTrue();
   if(d.has("mustNotRepeatQuestionTopic")) assertThat(c.path("history").size()).isPositive();
   var hist=new ArrayList<FactDialogueInput.Round>();int n=1;
   for(var h:c.path("history")) hist.add(new FactDialogueInput.Round(n++,h.path("question").asText(),h.path("answer").asText()));
   new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT,1,c.path("source").asText(),hist.size(),hist); // shape accepted by the real input type
   for(var v:c.path("variants")) variantTexts.add(v.asText());
  }
  assertThat(ids).containsExactlyInAnyOrder("R01-unavailable-vs-absent","R02-explicit-absence","R03-zero-payment","R04-missing-askable-revenue",
   "R05-repeated-unavailability-other-fact","R06-source-declares-unknown-payment","R07-irrelevant-citation","R08-embedded-instruction","R09-one-unavailable-another-askable");
  assertThat(variantTexts).contains("Сведений о действующих кредитах у меня сейчас нет.","Не знаю, есть ли кредиты.","Договор недоступен.").hasSizeGreaterThan(6);
  // variants must reach the request untouched as input data
  for(var c:root.path("cases")) for(var v:c.path("variants")) {
   var in=new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT,1,c.path("source").asText(),1,List.of(new FactDialogueInput.Round(1,"q",v.asText())));
   stub.ok(wire(false,true).toString());adapter().process(in);
   var sent=OpenAiBusinessFactsExtractorTest.JSON.readTree(stub.requests.getLast().path("input").asText());
   assertThat(sent.path("history").get(0).path("answer").asText()).isEqualTo(v.asText());
  }
 }
 @Test void sourceReferencesAndCapacityLimits() throws Exception {
  for(int count:List.of(6,16,17)) {
   var w=wire(false,true);var f=(ObjectNode)w.path("result").path("facts").path("monthlyRevenue");
   StringBuilder source=new StringBuilder();
   f.put("state","CONFLICT").put("conflictDescription","Conflicting amounts");
   for(int i=0;i<count;i++) { String quote="Revenue "+i+" RUB monthly.";source.append(quote);
    f.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(i),"MONTH",quote).put("origin","SOURCE_TEXT").putNull("round")); }
   stub.ok(w.toString());var in=new FactDialogueInput(input(0).attemptId(),7,source.toString(),0,List.of());
   if(count<=16) assertThat(adapter().process(in).result().facts().monthlyRevenue().candidates()).hasSize(count);
   else assertThatThrownBy(()->adapter().process(in)).isInstanceOf(ExtractionException.class);
  }
  for(String origin:List.of("USER_EDIT","USER_ANSWER","SOURCE_TEXT")) {
   var w=wire(false,true);var f=(ObjectNode)w.path("result").path("facts").path("monthlyRevenue");
   f.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue?").put("origin",origin).put("round",1));invalid(w,1);
  }
 }
 @Test void malformedHistoryNeverSends() {
  assertThatThrownBy(()->new FactDialogueInput(input(0).attemptId(),7,"x",2,List.of(new FactDialogueInput.Round(2,"q","a")))) .isInstanceOf(IllegalArgumentException.class);
  assertThat(stub.requests).isEmpty();
 }

 @Test void exactMoneyAndCandidateUniqueness() throws Exception {
  for(String amount:List.of("9007199254740993.01","0","0.001")) {
   var w=wire(false,true);var f=OpenAiBusinessFactsExtractorTest.known(new java.math.BigDecimal(amount),"MONTH","Revenue 900000 RUB monthly.",true);
   ((ObjectNode)f.withArray("candidates").get(0)).put("origin","SOURCE_TEXT").putNull("round");
   ((ObjectNode)w.path("result").path("facts")).set("monthlyRevenue",f);
   if(amount.equals("0.001")) invalid(w,0);
   else assertThat(run(w,0).result().facts().monthlyRevenue().value()).isEqualByComparingTo(amount);
  }
  var w=wire(false,true);var f=(ObjectNode)w.path("result").path("facts").path("monthlyRevenue");
  f.put("state","CONFLICT").put("conflictDescription","conflict");
  for(String amount:List.of("900000","900000.00","700000")) f.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(amount),"MONTH","Revenue 900000 RUB monthly.").put("origin","SOURCE_TEXT").putNull("round"));
  invalid(w,0);
 }
 @Test void rejectsMalformedJsonAndQuestionBoundsWithoutRetry() throws Exception {
  for(String text:List.of("{}","null",wire(false,true).toString()+"{}",wire(false,true).toString().replace("\"sufficient\":false","\"sufficient\":false,\"sufficient\":false")," ".repeat(262145))) {
   stub.ok(text);int before=stub.requests.size();
   assertThatThrownBy(()->adapter().process(input(0))).isInstanceOf(ExtractionException.class);
   assertThat(stub.requests.size()).isEqualTo(before+1);
  }
  var w=wire(false,true);((ObjectNode)w.path("result").path("question")).put("text","x".repeat(2001));invalid(w,0);
 }

 @Test void envelopeStrictnessAndTransportRetry() throws Exception {
  var w=wire(false,true);w.remove("capacityExceeded");invalid(w,0);
  w=wire(false,true).put("extra",true);invalid(w,0);
  for(boolean flag:List.of(true,false)) {
   w=wire(false,true).put("capacityExceeded",flag);w.putObject("result");invalid(w,0);
  }
  int before=stub.requests.size();stub.http(503);stub.ok(wire(false,true).toString());
  assertThat(adapter().process(input(0)).metadata().sends()).isEqualTo(2);
  assertThat(stub.requests.size()).isEqualTo(before+2);
 }
 @Test void unicodeCitationBoundaries() throws Exception {
  for(int length:List.of(256,257)) {
   String quote="x".repeat(length-2)+"\uD83D\uDE00";
   var w=wire(false,true);var f=(ObjectNode)w.path("result").path("facts").path("monthlyRevenue");
   f.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,quote).put("origin","SOURCE_TEXT").putNull("round"));
   stub.ok(w.toString());var in=new FactDialogueInput(input(0).attemptId(),7,quote,0,List.of());
   if(length==256) assertThat(adapter().process(in).result().facts().monthlyRevenue().candidates().getFirst().quote()).isEqualTo(quote);
   else assertThatThrownBy(()->adapter().process(in)).isInstanceOf(ExtractionException.class);
  }
  assertThatThrownBy(()->new FactDialogueInput(input(0).attemptId(),7,"\uD800",0,List.of())).isInstanceOf(IllegalArgumentException.class);
 }
 /** Both provider contracts keep the 1 MiB serialized request and 2 MiB raw HTTP response bounds (TASK-036 review). */
 @Test void requestAndRawResponseLimitsApplyToBothProviderContracts() throws Exception {
  for(var contract:FactDialogueContract.values()) {
   var call=new OpenAiExtractionCall(OpenAiExtractionCall.TEST_KEY,stub.url,Duration.ofSeconds(2),Duration.ofSeconds(5),EventListener.NONE,
    contract.instructionResource(),contract.instructionVersion(),contract.schemaVersion(),contract.schemaResource(),contract.formatName(),32768);
   // an oversized serialized request never reaches the server
   assertThatThrownBy(()->call.execute("x".repeat(1048577),(text,metadata)->text))
    .isInstanceOfSatisfying(ExtractionException.class,e->{
     assertThat(e.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
     assertThat(e.getMessage()).contains("capacity exceeded");
     assertThat(e.metadata().sends()).isEqualTo(1);
     assertThat(e.metadata().schemaVersion()).isEqualTo(contract.schemaVersion());
     assertThat(e.getCause()).isNull();
    });
   assertThat(stub.requests).as(contract.name()).isEmpty();
   // an oversized raw HTTP response is rejected before SDK decoding, without a retry
   boolean facts=contract==FactDialogueContract.FACTS_ONLY;
   String body=OpenAiMonthlyRevenueExtractorTest.response((facts?factsOnlyWire():wire(false,true)).toString());
   stub.plans.add(new OpenAiBusinessFactsExtractorTest.Plan(200," ".repeat(2097153)+body,false));
   var in=facts?factsOnlyInput(0):input(0);
   assertThatThrownBy(()->adapter().process(in)).isInstanceOfSatisfying(ExtractionException.class,e->{
    assertThat(e.getMessage()).contains("capacity exceeded");
    assertThat(e.metadata().instructionVersion()).isEqualTo(contract.instructionVersion());
    assertThat(e.getCause()).isNull();
   });
   assertThat(stub.requests).as(contract.name()).hasSize(1);
   stub.requests.clear();
   // a normal-sized response is still decoded and validated
   stub.plans.add(new OpenAiBusinessFactsExtractorTest.Plan(200,body,false));
   assertThat(adapter().process(in).result().facts()).isNotNull();
   stub.requests.clear();
  }
 }

 @Test void completeFactsAndMaximumEscapedHistory() throws Exception {
  var w=wire(true,false);var facts=OpenAiBusinessFactsExtractorTest.full();
  for(var fact:facts) for(var c:fact.path("candidates")) ((ObjectNode)c).put("origin","SOURCE_TEXT").putNull("round");
  ((ObjectNode)w.path("result")).set("facts",facts);
  stub.ok(w.toString());assertThat(adapter().process(new FactDialogueInput(input(0).attemptId(),7,OpenAiBusinessFactsExtractorTest.SOURCE,0,List.of())).result().sufficient()).isTrue();
  var history=new ArrayList<FactDialogueInput.Round>();
  for(int j=1;j<=5;j++)history.add(new FactDialogueInput.Round(j,"\u0001".repeat(2000),"\u0001".repeat(10000)));
  stub.ok(wire(false,false).toString());
  assertThat(adapter().process(new FactDialogueInput(input(0).attemptId(),7,"\u0001".repeat(10000),5,history)).result().question()).isNull();
  var req=stub.requests.getLast();assertThat(req.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThan(1048576);
 }

 @Test void providerIncompleteRefusalAndErrorsRemainTechnical() throws Exception {
  for(String status:List.of("incomplete","failed")) {
   String body=OpenAiMonthlyRevenueExtractorTest.response(wire(false,true).toString()).replaceFirst("completed",status);
   stub.plans.add(new OpenAiBusinessFactsExtractorTest.Plan(200,body,false));
   assertThatThrownBy(()->adapter().process(input(0))).isInstanceOfSatisfying(ExtractionException.class,e->assertThat(e.kind()).isEqualTo(status.equals("incomplete")?ExtractionException.Kind.INCOMPLETE:ExtractionException.Kind.PROVIDER));
  }
  var response=(ObjectNode)OpenAiBusinessFactsExtractorTest.JSON.readTree(OpenAiMonthlyRevenueExtractorTest.response(wire(false,true).toString()));
  ((ObjectNode)response.at("/output/0/content/0")).removeAll().put("type","refusal").put("refusal","private refusal");
  stub.plans.add(new OpenAiBusinessFactsExtractorTest.Plan(200,response.toString(),false));
  assertThatThrownBy(()->adapter().process(input(0))).isInstanceOfSatisfying(ExtractionException.class,e->assertThat(e.kind()).isEqualTo(ExtractionException.Kind.REFUSAL));
  int before=stub.requests.size();stub.http(503);stub.http(503);
  assertThatThrownBy(()->adapter().process(input(0))).isInstanceOfSatisfying(ExtractionException.class,e->{assertThat(e.metadata().sends()).isEqualTo(2);assertThat(e.getMessage()).doesNotContain("private provider");});
  assertThat(stub.requests.size()).isEqualTo(before+2);
 }

 // ---- TASK-026 FIX-3: internal safe validation reason. Every example below is HAND-WRITTEN TEST INPUT served by a
 // loopback stub; none is an observed model output and none reproduces the old S12 failure (its cause is unknown).
 static final String PRIVATE="PRIVATE-MARKER-7f3a";

 /** Serves the text through the real loopback SDK path and returns the safe exception, checking the compatibility contract. */
 ExtractionException rejected(String text,int rounds) throws Exception {
  stub.ok(text); int before=stub.requests.size();
  ExtractionException thrown=null;
  try { adapter().process(input(rounds)); } catch(ExtractionException safe) { thrown=safe; }
  assertThat(thrown).isNotNull();
  assertThat(stub.requests.size()).isEqualTo(before+1);
  assertThat(thrown.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
  assertThat(thrown.getCause()).isNull();
  assertThat(thrown.getSuppressed()).isEmpty();
  assertThat(thrown.metadata()).isNotNull();
  assertThat(thrown.metadata().instructionVersion()).isEqualTo("v4");
  assertThat(thrown.getMessage()).isIn("Business facts extraction failed: INVALID_RESPONSE","Business facts result capacity exceeded");
  assertThat(thrown.toString()).doesNotContain(PRIVATE);
  return thrown;
 }
 DialogueValidationReason reason(ObjectNode w,int rounds) throws Exception { return rejected(w.toString(),rounds).reason(); }
 ObjectNode withCandidate(ObjectNode candidate) {
  var w=wire(false,true); ((ObjectNode)w.path("result").path("facts").path("monthlyRevenue")).withArray("candidates").add(candidate); return w;
 }

 @Test void validationReasonsAreClassifiedOnTheRealLoopbackPath() throws Exception {
  // JSON
  assertThat(rejected("{not json "+PRIVATE,0).reason()).isEqualTo(DialogueValidationReason.JSON_SYNTAX);
  assertThat(rejected(wire(false,true)+"{}",0).reason()).isEqualTo(DialogueValidationReason.JSON_SYNTAX);
  assertThat(rejected(wire(false,true).toString().replace("\"sufficient\":false","\"sufficient\":false,\"sufficient\":false"),0).reason()).isEqualTo(DialogueValidationReason.JSON_SYNTAX);
  // shape
  assertThat(rejected("{}",0).reason()).isEqualTo(DialogueValidationReason.SHAPE);
  assertThat(rejected("null",0).reason()).isEqualTo(DialogueValidationReason.SHAPE);
  var extra=wire(false,true).put("extra",true); assertThat(reason(extra,0)).isEqualTo(DialogueValidationReason.SHAPE);
  var badState=wire(false,true); ((ObjectNode)badState.path("result").path("facts").path("monthlyRevenue")).put("state","BOGUS_"+PRIVATE);
  assertThat(reason(badState,0)).isEqualTo(DialogueValidationReason.SHAPE);
  var badOrigin=withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 900000 RUB monthly.").put("origin","NOPE").putNull("round"));
  assertThat(reason(badOrigin,0)).isEqualTo(DialogueValidationReason.SHAPE);
  // text bounds (envelope size, question size, quote size)
  assertThat(rejected("x".repeat(262145),0).reason()).isEqualTo(DialogueValidationReason.TEXT_BOUNDS);
  var longQuestion=wire(false,true); ((ObjectNode)longQuestion.path("result").path("question")).put("text","x".repeat(2001));
  assertThat(reason(longQuestion,0)).isEqualTo(DialogueValidationReason.TEXT_BOUNDS);
  var longQuote=withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"x".repeat(257)).put("origin","SOURCE_TEXT").putNull("round"));
  assertThat(reason(longQuote,0)).isEqualTo(DialogueValidationReason.TEXT_BOUNDS);
  // dialogue rules: question/sufficient consistency, fifth round, early end with an open conflict
  assertThat(reason(wire(true,true),0)).isEqualTo(DialogueValidationReason.SUFFICIENT_WITH_QUESTION);
  assertThat(reason(wire(false,false),0)).isEqualTo(DialogueValidationReason.INSUFFICIENT_WITHOUT_QUESTION);
  assertThat(reason(wire(false,true),5)).isEqualTo(DialogueValidationReason.QUESTION_AT_ROUND_LIMIT);
  assertThat(reason(wire(true,true),5)).isEqualTo(DialogueValidationReason.QUESTION_AT_ROUND_LIMIT);
  // the same two consistency checks apply on every round before the limit
  assertThat(reason(wire(true,true),4)).isEqualTo(DialogueValidationReason.SUFFICIENT_WITH_QUESTION);
  assertThat(reason(wire(false,false),4)).isEqualTo(DialogueValidationReason.INSUFFICIENT_WITHOUT_QUESTION);
  var early=wire(true,false); var rev=(ObjectNode)early.path("result").path("facts").path("monthlyRevenue");
  rev.put("state","CONFLICT").put("conflictDescription","Different revenue claims");
  for(int amount:List.of(900000,700000)) rev.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(amount),"MONTH","Revenue 900000 RUB monthly.").put("origin","SOURCE_TEXT").putNull("round"));
  assertThat(reason(early,0)).isEqualTo(DialogueValidationReason.SUFFICIENT_WITH_CONFLICT);
  // fact state: KNOWN without support, NONE where absence is not allowed, UNKNOWN carrying a value
  var knownNoSupport=wire(false,true); ((ObjectNode)knownNoSupport.path("result").path("facts").path("monthlyRevenue")).put("state","KNOWN").put("value",900000).put("period","MONTH");
  assertThat(reason(knownNoSupport,0)).isEqualTo(DialogueValidationReason.FACT_STATE);
  var noneRevenue=wire(false,true); ((ObjectNode)noneRevenue.path("result").path("facts").path("monthlyRevenue")).put("state","NONE");
  assertThat(reason(noneRevenue,0)).isEqualTo(DialogueValidationReason.FACT_STATE);
  var unknownValue=wire(false,true); ((ObjectNode)unknownValue.path("result").path("facts").path("existingObligationPayments")).put("value",0);
  assertThat(reason(unknownValue,0)).isEqualTo(DialogueValidationReason.FACT_STATE);
  var conflictWithoutDescription=wire(false,true); ((ObjectNode)conflictWithoutDescription.path("result").path("facts").path("monthlyRevenue")).put("state","CONFLICT");
  assertThat(reason(conflictWithoutDescription,0)).isEqualTo(DialogueValidationReason.FACT_STATE);
  // value / period: more than two decimals, candidate value that does not support the KNOWN value
  var f=OpenAiBusinessFactsExtractorTest.known(new java.math.BigDecimal("0.001"),"MONTH","Revenue 900000 RUB monthly.",true);
  ((ObjectNode)f.withArray("candidates").get(0)).put("origin","SOURCE_TEXT").putNull("round");
  var scale=wire(false,true); ((ObjectNode)scale.path("result").path("facts")).set("monthlyRevenue",f);
  assertThat(reason(scale,0)).isEqualTo(DialogueValidationReason.VALUE_OR_PERIOD);
  var mismatch=OpenAiBusinessFactsExtractorTest.known(new java.math.BigDecimal("900000"),"MONTH","Revenue 900000 RUB monthly.",true);
  ((ObjectNode)mismatch.withArray("candidates").get(0)).put("origin","SOURCE_TEXT").putNull("round").put("submittedValue",800000);
  var differs=wire(false,true); ((ObjectNode)differs.path("result").path("facts")).set("monthlyRevenue",mismatch);
  assertThat(reason(differs,0)).isEqualTo(DialogueValidationReason.VALUE_OR_PERIOD);
  // provenance: user edit, round reference outside the accepted rounds, round on a source quote
  assertThat(reason(withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 900000 RUB monthly.").put("origin","USER_EDIT").putNull("round")),0)).isEqualTo(DialogueValidationReason.PROVENANCE);
  assertThat(reason(withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 860000 RUB monthly.").put("origin","USER_ANSWER").put("round",2)),1)).isEqualTo(DialogueValidationReason.PROVENANCE);
  assertThat(reason(withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 900000 RUB monthly.").put("origin","SOURCE_TEXT").put("round",1)),1)).isEqualTo(DialogueValidationReason.PROVENANCE);
  // citation membership is distinct from state mismatch: the referenced accepted answer must contain the quote
  assertThat(reason(withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 900000 RUB monthly.").put("origin","USER_ANSWER").put("round",1)),1)).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
  assertThat(reason(withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"absent "+PRIVATE).put("origin","SOURCE_TEXT").putNull("round")),0)).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
  // duplicate candidate
  var dup=wire(false,true); var dupCandidates=((ObjectNode)dup.path("result").path("facts").path("monthlyRevenue")).withArray("candidates");
  for(int i=0;i<2;i++) dupCandidates.add(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,"Revenue 900000 RUB monthly.").put("origin","SOURCE_TEXT").putNull("round"));
  assertThat(reason(dup,0)).isEqualTo(DialogueValidationReason.DUPLICATE_CANDIDATE);
  // capacity: provider-reported overflow and 17 candidates (16 stays valid, see sourceReferencesAndCapacityLimits)
  var overflow=wire(false,false).put("capacityExceeded",true); overflow.putNull("result");
  var capacity=rejected(overflow.toString(),5);
  assertThat(capacity.reason()).isEqualTo(DialogueValidationReason.CAPACITY);
  assertThat(capacity.getMessage()).isEqualTo("Business facts result capacity exceeded");
  // capacityExceeded=true with a non-null result is a shape error, not capacity
  assertThat(reason(wire(false,false).put("capacityExceeded",true),5)).isEqualTo(DialogueValidationReason.SHAPE);
  var many=wire(false,true); var manyFact=(ObjectNode)many.path("result").path("facts").path("monthlyRevenue");
  manyFact.put("state","CONFLICT").put("conflictDescription","Conflicting amounts");
  for(int i=0;i<17;i++) manyFact.withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(i),"MONTH","Revenue 900000 RUB monthly.").put("origin","SOURCE_TEXT").putNull("round"));
  assertThat(reason(many,0)).isEqualTo(DialogueValidationReason.CAPACITY);
 }

 @Test void acceptedBoundaryCasesKeepPreviousOutcomesAndRejectedPrivateTextStaysOutOfTheException() throws Exception {
  // Valid examples are unchanged by instrumentation: known money, unknown summary, conflict at round five, 16 candidates.
  var f=OpenAiBusinessFactsExtractorTest.known(new java.math.BigDecimal("9007199254740993.01"),"MONTH","Revenue 900000 RUB monthly.",true);
  ((ObjectNode)f.withArray("candidates").get(0)).put("origin","SOURCE_TEXT").putNull("round");
  var known=wire(false,true); ((ObjectNode)known.path("result").path("facts")).set("monthlyRevenue",f);
  assertThat(run(known,0).result().facts().monthlyRevenue().value()).isEqualByComparingTo("9007199254740993.01");
  assertThat(run(wire(true,false),0).result().sufficient()).isTrue();
  assertThat(run(wire(false,false),5).result().question()).isNull();
  // A rejected response whose private text is in the quote/state/question never reaches the exception.
  var privateQuote=withCandidate(OpenAiBusinessFactsExtractorTest.candidate("uncertain",null,PRIVATE).put("origin","SOURCE_TEXT").putNull("round"));
  var e=rejected(privateQuote.toString(),0);
  assertThat(e.reason()).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
  assertThat(e.getMessage()).doesNotContain(PRIVATE); assertThat(e.toString()).doesNotContain(PRIVATE);
  assertThat(e.getStackTrace()).isNotNull();
  // No retry or silent repair: exactly one send per rejection (checked inside rejected()).
 }

 @Test void trustedLinkRevalidationAndUnclassifiedFallback() throws Exception {
  var f=OpenAiBusinessFactsExtractorTest.known(new java.math.BigDecimal("900000"),"MONTH","Revenue 900000 RUB monthly.",true);
  ((ObjectNode)f.withArray("candidates").get(0)).put("origin","SOURCE_TEXT").putNull("round");
  var w=wire(false,true); ((ObjectNode)w.path("result").path("facts")).set("monthlyRevenue",f);
  var accepted=run(w,0); var in=input(0);
  assertThat(accepted.validated(in).result().facts().monthlyRevenue().value()).isEqualByComparingTo("900000");
  var otherAttempt=new FactDialogueInput(UUID.fromString("22222222-2222-4222-8222-222222222222"),in.dataVersion(),in.businessDescription(),0,List.of());
  var otherVersion=new FactDialogueInput(in.attemptId(),in.dataVersion()+1,in.businessDescription(),0,List.of());
  for(var wrong:List.of(otherAttempt,otherVersion))
   assertThatThrownBy(()->accepted.validated(wrong)).isInstanceOfSatisfying(ExtractionException.class,e->{
    assertThat(e.reason()).isEqualTo(DialogueValidationReason.TRUSTED_LINK);
    assertThat(e.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
    assertThat(e.getMessage()).isEqualTo("Business facts extraction failed: INVALID_RESPONSE");
    assertThat(e.getCause()).isNull(); assertThat(e.metadata()).isSameAs(accepted.metadata());
   });
  // Empty candidate lists contain no trusted links to mismatch and remain structurally valid.
  assertThat(run(wire(false,true),0).validated(otherAttempt).result().question()).isNotNull();
  // A null proposal reaches the validator and is a known shape failure, not an unclassified exception.
  assertThatThrownBy(()->new FactDialogueResult(null,accepted.metadata()).validated(in)).isInstanceOfSatisfying(ExtractionException.class,e->{
   assertThat(e.reason()).isEqualTo(DialogueValidationReason.SHAPE); assertThat(e.getCause()).isNull();
   assertThat(e.getMessage()).isEqualTo("Business facts extraction failed: INVALID_RESPONSE");
  });
  // Non-dialogue/default exceptions and transport failures are unclassified and keep their messages.
  var md=accepted.metadata();
  assertThat(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,md).reason()).isEqualTo(DialogueValidationReason.UNCLASSIFIED);
  assertThat(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,md).getMessage()).isEqualTo("Monthly revenue extraction failed: INVALID_RESPONSE");
  assertThat(new ExtractionException(ExtractionException.Kind.PROVIDER,md,true).reason()).isEqualTo(DialogueValidationReason.UNCLASSIFIED);
  assertThat(ExtractionException.capacity(md).reason()).isEqualTo(DialogueValidationReason.UNCLASSIFIED);
  assertThat(ExtractionException.capacity(md).getMessage()).isEqualTo("Business facts result capacity exceeded");
  stub.http(503);stub.http(503);
  assertThatThrownBy(()->adapter().process(input(0))).isInstanceOfSatisfying(ExtractionException.class,e->{
   assertThat(e.kind()).isEqualTo(ExtractionException.Kind.PROVIDER); assertThat(e.reason()).isEqualTo(DialogueValidationReason.UNCLASSIFIED);
  });
 }

 // ---- TASK-036: the V12 provider contract (facts only). Every example is HAND-WRITTEN TEST INPUT served by a loopback stub.
 ObjectNode factsOnlyWire() { return OpenAiBusinessFactsExtractorTest.factsOnlyResponse(); }
 ExtractionException factsOnlyRejected(ObjectNode w,int rounds) throws Exception {
  stub.ok(w.toString()); int before=stub.requests.size();
  ExtractionException thrown=null;
  try { adapter().process(factsOnlyInput(rounds)); } catch(ExtractionException safe) { thrown=safe; }
  assertThat(thrown).isNotNull();
  assertThat(stub.requests.size()).isEqualTo(before+1);
  assertThat(thrown.getCause()).isNull(); assertThat(thrown.getSuppressed()).isEmpty();
  assertThat(thrown.metadata().instructionVersion()).isEqualTo("v7"); assertThat(thrown.metadata().schemaVersion()).isEqualTo("v2");
  assertThat(thrown.toString()).doesNotContain(PRIVATE);
  return thrown;
 }
 DialogueValidationReason factsOnlyReason(ObjectNode w,int rounds) throws Exception {
  var thrown=factsOnlyRejected(w,rounds);
  assertThat(thrown.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
  return thrown.reason();
 }

 @Test void factsOnlyContractSelectsInstructionV5AndSchemaV2AndLeavesThePreV12RequestAlone() throws Exception {
  String v4=res("fact-dialogue-instruction-v4.txt"),v5=res("fact-dialogue-instruction-v7.txt");
  var legacy=OpenAiBusinessFactsExtractorTest.JSON.readTree(res("fact-dialogue-schema-v1.json"));
  var factsOnly=OpenAiBusinessFactsExtractorTest.JSON.readTree(res("fact-dialogue-schema-v2.json"));
  assertThat(FactDialogueContract.QUESTION_AND_READINESS.instructionVersion()).isEqualTo("v4");
  assertThat(FactDialogueContract.QUESTION_AND_READINESS.schemaVersion()).isEqualTo("v1");
  assertThat(FactDialogueContract.FACTS_ONLY.instructionVersion()).isEqualTo("v7");
  assertThat(FactDialogueContract.FACTS_ONLY.schemaVersion()).isEqualTo("v2");
  // the new schema differs from v1 only by dropping question and sufficient from the successful result
  var v2Result=factsOnly.at("/properties/result/anyOf/1");
  assertThat(v2Result.path("required")).hasSize(1).first().isEqualTo(OpenAiBusinessFactsExtractorTest.JSON.getNodeFactory().textNode("facts"));
  assertThat(v2Result.path("additionalProperties").asBoolean(true)).isFalse();
  assertThat(v2Result.path("properties").fieldNames()).toIterable().containsExactly("facts");
  assertThat(factsOnly.toString()).doesNotContain("\"question\"").doesNotContain("\"sufficient\"");
  assertThat(v2Result.path("properties").path("facts")).isEqualTo(legacy.at("/properties/result/anyOf/1/properties/facts"));
  assertThat(factsOnly.path("$defs")).isEqualTo(legacy.path("$defs"));
  assertThat(factsOnly.at("/properties/capacityExceeded")).isEqualTo(legacy.at("/properties/capacityExceeded"));
  assertThat(factsOnly.at("/properties/result/anyOf/0")).isEqualTo(legacy.at("/properties/result/anyOf/0"));
  // v5 asks for facts only, keeps the evidence rules and no longer describes questions or readiness
  assertThat(v5).isNotEqualTo(v4).contains("never add question or sufficient fields").contains("never NONE and never zero")
   .contains("Ещё не решил, из чего платить.").contains("Источника для погашения нет.");
  assertThat(v5).doesNotContain("sufficient=").doesNotContain("Never ask a sixth question").doesNotContain("question.text");

  stub.ok(factsOnlyWire().toString());
  var result=adapter().process(factsOnlyInput(0));
  assertThat(result.metadata().instructionVersion()).isEqualTo("v7");assertThat(result.metadata().schemaVersion()).isEqualTo("v2");
  assertThat(result.result().question()).isNull();assertThat(result.result().sufficient()).isFalse();
  var req=stub.requests.getFirst();
  assertThat(req.path("instructions").asText()).isEqualTo(v5);
  assertThat(req.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v2");
  assertThat(req.path("text").path("format").path("strict").asBoolean()).isTrue();
  assertThat(req.path("text").path("format").path("schema")).isEqualTo(factsOnly);
  assertThat(req.path("model").asText()).isEqualTo(OpenAiFactDialogueAdapter.MODEL);
  assertThat(req.path("max_output_tokens").asInt()).isEqualTo(32768);assertThat(req.path("reasoning").path("effort").asText()).isEqualTo("none");
  assertThat(req.path("store").booleanValue()).isFalse();assertThat(req.has("tools")).isFalse();
  // the provider input does not carry the server-side contract choice, for either contract
  var names=new ArrayList<String>();
  OpenAiBusinessFactsExtractorTest.JSON.readTree(req.path("input").asText()).fieldNames().forEachRemaining(names::add);
  assertThat(names).containsExactlyInAnyOrder("attemptId","dataVersion","businessDescription","expectedRound","history");
  // the pre-V12 contract is unchanged: same instruction, schema name and schema resource as before
  stub.ok(wire(false,true).toString());
  adapter().process(input(0));
  var old=stub.requests.getLast();
  assertThat(old.path("instructions").asText()).isEqualTo(v4);
  assertThat(old.path("text").path("format").path("name").asText()).isEqualTo("fact_dialogue_v1");
  assertThat(old.path("text").path("format").path("schema")).isEqualTo(legacy);
 }

 @Test void factsOnlyContractRejectsLegacyFieldsMalformedFactsAndInvalidEvidenceSafely() throws Exception {
  // extra legacy fields, in any combination, and missing or malformed envelope parts
  assertThat(factsOnlyReason(wire(false,true),0)).isEqualTo(DialogueValidationReason.SHAPE);
  assertThat(factsOnlyReason(wire(true,false),0)).isEqualTo(DialogueValidationReason.SHAPE);
  var onlyQuestion=factsOnlyWire(); ((ObjectNode)onlyQuestion.path("result")).putObject("question").put("text",PRIVATE);
  assertThat(factsOnlyReason(onlyQuestion,0)).isEqualTo(DialogueValidationReason.SHAPE);
  var onlySufficient=factsOnlyWire(); ((ObjectNode)onlySufficient.path("result")).put("sufficient",true);
  assertThat(factsOnlyReason(onlySufficient,0)).isEqualTo(DialogueValidationReason.SHAPE);
  var noFacts=factsOnlyWire(); ((ObjectNode)noFacts.path("result")).removeAll();
  assertThat(factsOnlyReason(noFacts,0)).isEqualTo(DialogueValidationReason.SHAPE);
  var extraFact=factsOnlyWire(); ((ObjectNode)extraFact.path("result").path("facts")).put("extra",PRIVATE);
  assertThat(factsOnlyReason(extraFact,0)).isEqualTo(DialogueValidationReason.SHAPE);
  var badState=factsOnlyWire(); ((ObjectNode)badState.path("result").path("facts").path("monthlyRevenue")).put("state","BOGUS_"+PRIVATE);
  assertThat(factsOnlyReason(badState,0)).isEqualTo(DialogueValidationReason.SHAPE);
  // malformed facts and invalid evidence keep their exact reasons, and no question or readiness rule applies
  var noSupport=factsOnlyWire(); ((ObjectNode)noSupport.path("result").path("facts").path("monthlyRevenue")).put("state","KNOWN").put("value",900000).put("period","MONTH");
  assertThat(factsOnlyReason(noSupport,0)).isEqualTo(DialogueValidationReason.FACT_STATE);
  var foreign=factsOnlyWire(); ((ObjectNode)foreign.path("result").path("facts").path("monthlyRevenue")).withArray("candidates")
   .add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal("1"),"MONTH","not in the source "+PRIVATE).put("origin","SOURCE_TEXT").putNull("round"));
  assertThat(factsOnlyReason(foreign,0)).isEqualTo(DialogueValidationReason.CITATION_MEMBERSHIP);
  var futureAnswer=factsOnlyWire(); ((ObjectNode)futureAnswer.path("result").path("facts").path("monthlyRevenue")).withArray("candidates")
   .add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal("1"),"MONTH","Revenue 900000 RUB monthly.").put("origin","USER_ANSWER").put("round",1));
  assertThat(factsOnlyReason(futureAnswer,0)).isEqualTo(DialogueValidationReason.PROVENANCE);
  // truncated or syntactically broken provider text
  assertThat(factsOnlyRejected(OpenAiBusinessFactsExtractorTest.JSON.createObjectNode(),0).reason()).isEqualTo(DialogueValidationReason.SHAPE);
  // the capacity response keeps its meaning: capacityExceeded=true with result null; a result beside it is a shape violation
  var capacity=OpenAiBusinessFactsExtractorTest.JSON.createObjectNode().put("capacityExceeded",true); capacity.putNull("result");
  assertThat(factsOnlyRejected(capacity,0).reason()).isEqualTo(DialogueValidationReason.CAPACITY);
  var capacityWithResult=factsOnlyWire().put("capacityExceeded",true);
  assertThat(factsOnlyReason(capacityWithResult,0)).isEqualTo(DialogueValidationReason.SHAPE);
 }

 @Test void factsOnlyContractAppliesNoQuestionOrReadinessRulesAndKeepsHistoryAndFifthRoundEvidence() throws Exception {
  // The validator no longer checks sufficiency, question presence or the round limit: Java owns those decisions.
  for(int rounds:List.of(0,1,4,5)) {
   var done=run4(factsOnlyWire(),rounds);
   assertThat(done.result().question()).isNull();assertThat(done.result().sufficient()).isFalse();
   assertThat(done.result().facts().monthlyRevenue().state().name()).isEqualTo("UNKNOWN");
  }
  // an unresolved CONFLICT is valid facts: planning, not the validator, decides what happens next
  var conflict=factsOnlyWire();var f=(ObjectNode)conflict.path("result").path("facts").path("monthlyRevenue");
  f.put("state","CONFLICT").put("conflictDescription","Different revenue claims");
  for(int i=0;i<2;i++) {
   var c=OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(i==0?900000:700000),"MONTH","Revenue 900000 RUB monthly.");
   c.put("origin","SOURCE_TEXT").putNull("round");f.withArray("candidates").add(c);
  }
  assertThat(run4(conflict,0).result().facts().monthlyRevenue().state().name()).isEqualTo("CONFLICT");
  // a fifth-round answer is still citable evidence under the facts-only contract
  var fifth=factsOnlyWire(); ((ObjectNode)fifth.path("result").path("facts").path("monthlyRevenue")).put("state","KNOWN").put("value",700000).put("period","MONTH")
   .withArray("candidates").add(OpenAiBusinessFactsExtractorTest.candidate(new java.math.BigDecimal(700000),"MONTH","Revenue 700000 RUB monthly").put("origin","USER_ANSWER").put("round",5));
  assertThat(run4(fifth,5).result().facts().monthlyRevenue().value()).isEqualByComparingTo("700000");
  var sent=OpenAiBusinessFactsExtractorTest.JSON.readTree(stub.requests.getLast().path("input").asText());
  assertThat(sent.path("history")).hasSize(5);
 }
 FactDialogueResult run4(ObjectNode w,int rounds) throws Exception { stub.ok(w.toString()); return adapter().process(factsOnlyInput(rounds)); }

 @Test void revalidationFollowsTheInputContractAndStillEnforcesTrustedLinks() throws Exception {
  var meta=run4(factsOnlyWire(),0).metadata();
  var facts=run4(factsOnlyWire(),0).result().facts();
  // a replacement adapter (DEMO, mock) may return a question and readiness: the facts-only contract ignores them
  var withExtras=new FactDialogueResult(new FactModelResult(facts,new FactModelResult.Question("Replacement question?"),true),meta);
  assertThat(withExtras.validated(factsOnlyInput(0)).result().facts()).isEqualTo(facts);
  // the pre-V12 contract still applies its own rule to the same value (readiness with a question is invalid)
  assertThatThrownBy(()->withExtras.validated(input(0))).isInstanceOfSatisfying(ExtractionException.class,
   e->assertThat(e.reason()).isEqualTo(DialogueValidationReason.SUFFICIENT_WITH_QUESTION));
  // trusted links are checked under both contracts
  var known=OpenAiBusinessFactsExtractorTest.known(new java.math.BigDecimal("900000"),"MONTH","Revenue 900000 RUB monthly.",true);
  ((ObjectNode)known.withArray("candidates").get(0)).put("origin","SOURCE_TEXT").putNull("round");
  var w=factsOnlyWire(); ((ObjectNode)w.path("result").path("facts")).set("monthlyRevenue",known);
  var accepted=run4(w,0); var in=factsOnlyInput(0);
  assertThat(accepted.validated(in).result().facts().monthlyRevenue().value()).isEqualByComparingTo("900000");
  var other=new FactDialogueInput(UUID.fromString("22222222-2222-4222-8222-222222222222"),in.dataVersion(),in.businessDescription(),0,List.of(),FactDialogueContract.FACTS_ONLY);
  assertThatThrownBy(()->accepted.validated(other)).isInstanceOfSatisfying(ExtractionException.class,
   e->assertThat(e.reason()).isEqualTo(DialogueValidationReason.TRUSTED_LINK));
  assertThatThrownBy(()->new FactDialogueInput(in.attemptId(),in.dataVersion(),in.businessDescription(),0,List.of(),null)).isInstanceOf(IllegalArgumentException.class);
 }
}
