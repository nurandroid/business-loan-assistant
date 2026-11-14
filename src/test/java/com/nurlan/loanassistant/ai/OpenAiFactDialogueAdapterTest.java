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
  invalid(wire(false,false),0);invalid(wire(true,true),0);invalid(wire(true,false),0);invalid(wire(false,true),5);
  var overflow=wire(false,false).put("capacityExceeded",true); invalid(overflow,5);
  overflow.putNull("result");invalid(overflow,5);
  Files.writeString(Path.of("target/fact-dialogue-overflow.json"),overflow.toString());
  overflow.put("capacityExceeded",false);invalid(overflow,5);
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

