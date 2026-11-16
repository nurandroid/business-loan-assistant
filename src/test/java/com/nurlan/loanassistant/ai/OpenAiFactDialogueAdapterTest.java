package com.nurlan.loanassistant.ai;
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
 FactDialogueInput input(int rounds) {
  var history=new ArrayList<FactDialogueInput.Round>();
  for(int i=1;i<=rounds;i++) history.add(new FactDialogueInput.Round(i,"Revenue?","Revenue "+(900000-i*40000)+" RUB monthly."));
  return new FactDialogueInput(OpenAiBusinessFactsExtractorTest.ATTEMPT,7,"Revenue 900000 RUB monthly.",rounds,history);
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
 /** The REAL instruction is versioned: v2 carries the new meaning, v1 stays as history, stored metadata says v2. */
 @Test void instructionV2CarriesTheNewMeaningAndAdapterReportsIt() throws Exception {
  String v1=new String(getClass().getResourceAsStream("/ai/fact-dialogue-instruction-v1.txt").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
  String v2=new String(getClass().getResourceAsStream("/ai/fact-dialogue-instruction-v2.txt").readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
  assertThat(v1).contains("true is forbidden with UNKNOWN or CONFLICT");
  assertThat(v2).doesNotContain("forbidden with UNKNOWN or CONFLICT").contains("True is forbidden with CONFLICT")
   .contains("readiness to end the clarification").contains("not know").contains("Do not end early merely because a fact is UNKNOWN")
   .contains("never means that the financial data are enough for a positive analysis").contains("Never present UNKNOWN as zero");
  assertThat(v2.replace(v1.substring(0,v1.indexOf("Sufficient means")),"")).startsWith("Sufficient means readiness");
  var result=run(wire(false,true),0);
  assertThat(result.metadata().instructionVersion()).isEqualTo("v2");assertThat(result.metadata().schemaVersion()).isEqualTo("v1");
  assertThat(OpenAiFactDialogueAdapter.INSTRUCTION_VERSION).isEqualTo("v2");
  assertThat(stub.requests.getFirst().path("instructions").asText()).isEqualTo(v2);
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
 @Test void requestLimitRejectsBeforeHttpTransmission() {
  var call=new OpenAiExtractionCall(OpenAiExtractionCall.TEST_KEY,stub.url,Duration.ofSeconds(2),Duration.ofSeconds(5),EventListener.NONE,"fact-dialogue-instruction-v1.txt","fact-dialogue-schema-v1.json","fact_dialogue_v1",32768);
  assertThatThrownBy(()->call.execute("x".repeat(1048577),(text,metadata)->text))
   .isInstanceOfSatisfying(ExtractionException.class,e->{
    assertThat(e.kind()).isEqualTo(ExtractionException.Kind.INVALID_RESPONSE);
    assertThat(e.getMessage()).contains("capacity exceeded");
    assertThat(e.metadata().sends()).isEqualTo(1);
    assertThat(e.getCause()).isNull();
   });
  assertThat(stub.requests).isEmpty();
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
}
