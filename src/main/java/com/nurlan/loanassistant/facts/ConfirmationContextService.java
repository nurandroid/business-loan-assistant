package com.nurlan.loanassistant.facts;

import com.nurlan.loanassistant.application.*;
import com.nurlan.loanassistant.credit.AnalysisCapability;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static com.nurlan.loanassistant.facts.FactAnswerService.error;

@Service
public class ConfirmationContextService {
    private final ApplicationRepository applications;
    private final FactAttemptRepository attempts;
    private final FactConfirmationRepository confirmations;
    private final AnalysisCapability capability;
    private final JdbcTemplate jdbc;
    public ConfirmationContextService(ApplicationRepository applications,FactAttemptRepository attempts,FactConfirmationRepository confirmations,
            AnalysisCapability capability,JdbcTemplate jdbc){this.applications=applications;this.attempts=attempts;this.confirmations=confirmations;this.capability=capability;this.jdbc=jdbc;}
    public record Analysis(UUID analysisOperationId,UUID confirmationId,String status,String productVersion,String reviewStatus) {}
    public record Launch(boolean available,List<String> reasons,AnalysisCapability.Capability capability) {}
    public record Node(UUID confirmationId,UUID supersedesConfirmationId,UUID immediateSuccessorId,boolean superseded,List<Analysis> analyses,Launch analysisLaunch) {}
    public record Context(UUID applicationId,UUID attemptId,int dataVersion,int currentDataVersion,boolean isCurrentDataVersion,
            UUID rootConfirmationId,UUID currentConfirmationId,List<Node> nodes) {}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Context get(UUID app,UUID attempt) {
        var current=applications.find(app).orElseThrow(()->error(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND"));
        var a=attempts.find(app,attempt).orElseThrow(()->error(HttpStatus.NOT_FOUND,"FACT_ATTEMPT_NOT_FOUND"));
        var chain=confirmations.chain(app,attempt);var analyses=analyses(app,attempt);var nodes=new ArrayList<Node>();
        for(int i=0;i<chain.size();i++) {
            var c=chain.get(i);UUID successor=i+1<chain.size()?chain.get(i+1).id():null;
            var linked=analyses.stream().filter(o->o.confirmationId().equals(c.id())).toList();
            var cap=capability.check(app,attempt,c.dataVersion(),c.rounds(),c.facts());var reasons=new ArrayList<String>();
            if(c.dataVersion()!=current.dataVersion())reasons.add("DATA_VERSION_CONFLICT");
            if(successor!=null)reasons.add("CONFIRMATION_SUPERSEDED");
            if(!"DRAFT".equals(current.lifecycleStatus()))reasons.add("INVALID_APPLICATION_STATE");
            if("RUNNING".equals(current.aiStatus()))reasons.add("OPERATION_IN_PROGRESS");
            if(linked.stream().anyMatch(o->o.status().equals("SUCCEEDED")&&o.productVersion().equals(cap.productVersion())))reasons.add("ANALYSIS_ALREADY_COMPLETED");
            if(!cap.supported())reasons.add(cap.reason());
            if("REAL".equals(cap.mode())&&jdbc.queryForObject("SELECT limit_usd-(SELECT coalesce(sum(CASE WHEN accounting_status='SETTLED' THEN estimated_usd ELSE reserved_usd END),0) FROM ai_extractions WHERE mode='REAL') FROM ai_budget WHERE id=1",java.math.BigDecimal.class)
                .compareTo(FactAdvanceService.RESERVE_USD)<0)reasons.add("AI_BUDGET_EXCEEDED");
            nodes.add(new Node(c.id(),c.supersedes(),successor,successor!=null,linked,new Launch(reasons.isEmpty(),List.copyOf(reasons),cap)));
        }
        return new Context(app,attempt,a.dataVersion(),current.dataVersion(),a.dataVersion()==current.dataVersion(),
            chain.isEmpty()?null:chain.getFirst().id(),chain.isEmpty()?null:chain.getLast().id(),List.copyOf(nodes));
    }
    public List<Analysis> analyses(UUID app,UUID attempt) {
        return jdbc.query("""
            SELECT o.operation_id,o.confirmation_id,o.status,o.product_version,
              CASE WHEN o.status='SUCCEEDED' THEN coalesce(a.to_status,'NEW') END AS review_status
            FROM ai_extractions o JOIN fact_confirmations c ON c.confirmation_id=o.confirmation_id
            LEFT JOIN LATERAL (SELECT to_status FROM manager_actions WHERE analysis_operation_id=o.operation_id ORDER BY action_order DESC LIMIT 1) a ON true
            WHERE c.application_id=? AND c.attempt_id=? ORDER BY o.created_at,o.operation_id
            """,(r,n)->new Analysis(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),r.getString(5)),app,attempt);
    }
}
