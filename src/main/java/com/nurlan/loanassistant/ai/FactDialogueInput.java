package com.nurlan.loanassistant.ai;
import java.util.List;
import java.util.UUID;
/** Saved input from a trusted caller responsible for ownership checks. */
public record FactDialogueInput(UUID attemptId,int dataVersion,String businessDescription,int expectedRound,List<Round> history) {
 public record Round(int number,String question,String answer) {
  public Round { BusinessFactsResponseValidator.safeText(question,2000); BusinessFactsResponseValidator.safeText(answer,10000); }
 }
 public FactDialogueInput {
  if(attemptId==null || dataVersion<1 || expectedRound<0 || expectedRound>5) throw new IllegalArgumentException("Invalid dialogue reference");
  BusinessFactsResponseValidator.safeText(businessDescription,10000);
  history=List.copyOf(history);
  if(history.size()!=expectedRound) throw new IllegalArgumentException("Invalid history");
  for(int i=0;i<history.size();i++) if(history.get(i).number()!=i+1) throw new IllegalArgumentException("Invalid history");
 }
}
