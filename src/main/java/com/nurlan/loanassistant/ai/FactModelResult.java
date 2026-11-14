package com.nurlan.loanassistant.ai;
public record FactModelResult(BusinessFacts facts,Question question,boolean sufficient) {
 public record Question(String text) {}
}
