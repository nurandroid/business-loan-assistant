package com.nurlan.loanassistant.credit;

import com.fasterxml.jackson.databind.JsonNode;
import com.nurlan.loanassistant.ai.*;
import com.nurlan.loanassistant.application.ApplicationRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Pure capability projection: no provider, locks, recovery or budget access. */
@Service
public class AnalysisCapability {
    private final ApplicationRepository applications;
    private final LoanTerms active;
    private final AnnuityCalculator calculator;
    private final String mode;
    private final DemoAnalysisAdapter matcher=new DemoAnalysisAdapter();
    public AnalysisCapability(ApplicationRepository applications,LoanTerms active,AnnuityCalculator calculator,
            @Value("${loan.ai.mode:DEMO}")String mode){this.applications=applications;this.active=active;this.calculator=calculator;this.mode=mode;}
    public record Capability(String mode,String productVersion,boolean supported,String reason) {}
    public Capability check(UUID app,UUID attempt,int version,int rounds,JsonNode facts) {
        var v=applications.findVersion(app,version).orElseThrow();
        boolean supported=!"DEMO".equals(mode)||matcher.supports(new AnalysisInput(v.request(),
            new AnalysisInput.Confirmation(new UUID(0,0),attempt,version,rounds,"1970-01-01T00:00:00Z",facts),active,
            calculator.calculate(v.requestedAmount(),v.termMonths(),active)));
        return new Capability(mode,active.productVersion(),supported,supported?null:"DEMO_UNSUPPORTED_INPUT");
    }
}
