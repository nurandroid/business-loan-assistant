package com.nurlan.loanassistant.credit;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LoanProductController {
    private final LoanTerms terms;
    public LoanProductController(LoanTerms terms) { this.terms = terms; }

    @GetMapping(value = "/api/loan-product", produces = "application/json")
    public LoanTerms get() { return terms; }
}
