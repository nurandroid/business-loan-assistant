package com.nurlan.loanassistant.ai;

/** Proposes facts only; never writes drafts, confirmations or manual corrections. */
public interface BusinessFactsExtractor {
    BusinessFactsResult extract(BusinessFactsInput input);
}
