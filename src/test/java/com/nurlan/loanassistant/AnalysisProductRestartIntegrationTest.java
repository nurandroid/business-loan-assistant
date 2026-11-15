package com.nurlan.loanassistant;

import com.nurlan.loanassistant.ai.*;
import com.nurlan.loanassistant.credit.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
class AnalysisProductRestartIntegrationTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @TestConfiguration static class Fake {
        @Bean @Primary AnalysisAdapter fakeAnalysis() {return in->new AnalysisResult(AnalysisHttpIntegrationTest.report(),AnalysisHttpIntegrationTest.usage(0,null,null));}
    }
    ConfigurableApplicationContext start(boolean legacy,String... extra) {
        var args=new ArrayList<>(List.of("--server.port=0","--loan.ai.mode=DEMO","--spring.datasource.url="+DB.getJdbcUrl(),"--spring.datasource.username="+DB.getUsername(),"--spring.datasource.password="+DB.getPassword()));
        args.addAll(List.of(extra));if(legacy)args.add("--spring.flyway.target=7");
        var builder=new SpringApplicationBuilder(BusinessLoanAssistantApplication.class,Fake.class);
        if(legacy)builder.initializers(ctx->((org.springframework.beans.factory.support.BeanDefinitionRegistry)ctx.getBeanFactory()).registerBeanDefinition("loanProductRegistration",org.springframework.beans.factory.support.BeanDefinitionBuilder.genericBeanDefinition(org.springframework.beans.factory.SmartInitializingSingleton.class,()->()->{}).getBeanDefinition()));
        return builder.run(args.toArray(String[]::new));
    }
    AnalysisHttpIntegrationTest helper(ConfigurableApplicationContext ctx) {
        var h=new AnalysisHttpIntegrationTest();h.port=((ServletWebServerApplicationContext)ctx).getWebServer().getPort();h.active=ctx.getBean(LoanTerms.class);return h;
    }
    @Test void populatedV7UpgradeAndChangedProductRestartPreserveOldReplayAndPermitNewPair()throws Exception {
        AnalysisHttpIntegrationTest.Confirmed c;String confirmationBefore;
        try(var ctx=start(true)) {
            var h=helper(ctx);c=h.confirmed();confirmationBefore=h.send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body();
        }
        String request,key=AnalysisHttpIntegrationTest.key(),saved,location;
        try(var ctx=start(false)) {
            var h=helper(ctx);request=h.request(c);assertThat(h.send("GET",c.attempt()+"/confirmations/"+c.confirmation(),null,null).body()).isEqualTo(confirmationBefore);
            var result=h.send("POST",c.app()+"/analyses",request,key);assertThat(result.statusCode()).as(result.body()).isEqualTo(201);saved=result.body();location=result.headers().firstValue("location").orElseThrow();
            var registry=ctx.getBean(LoanProductRegistry.class);var v=ctx.getBean(LoanTerms.class);
            var another=new LoanTerms("parallel-v1",v.calculationVersion(),v.currency(),v.annualRatePercent(),v.repaymentType(),v.paymentFrequency(),v.minAmount(),v.maxAmount(),v.minTermMonths(),v.maxTermMonths());
            try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
                var gate=new java.util.concurrent.CountDownLatch(1);
                var one=pool.submit(()->{gate.await();registry.register(another);return true;});var two=pool.submit(()->{gate.await();registry.register(another);return true;});gate.countDown();
                assertThat(one.get()).isTrue();assertThat(two.get()).isTrue();
            }
            assertThat(ctx.getBean(JdbcTemplate.class).queryForObject("SELECT count(*) FROM loan_product_versions WHERE version='parallel-v1'",Integer.class)).isEqualTo(1);
        }
        try(var ctx=start(false,"--loan.product.version=working-capital-demo-v2","--loan.product.annual-rate-percent=12.00")) {
            var h=helper(ctx);var replay=h.send("POST",c.app()+"/analyses",request,key);assertThat(replay.body()).isEqualTo(saved);assertThat(replay.headers().firstValue("location").orElseThrow()).isEqualTo(location);
            assertThat(h.send("GET",location,null,null).body()).isEqualTo(saved);
            var next=h.send("POST",c.app()+"/analyses",h.request(c),AnalysisHttpIntegrationTest.key());assertThat(next.statusCode()).as(next.body()).isEqualTo(201);
            assertThat(h.body(next).path("loanTerms").path("annualRatePercent").decimalValue()).isEqualByComparingTo("12");
            assertThat(h.body(next).path("repaymentPlan").path("regularPayment").decimalValue()).isLessThan(new BigDecimal("55008.00"));
            h.code(h.send("POST",c.app()+"/analyses",h.request(c),AnalysisHttpIntegrationTest.key()),409,"ANALYSIS_ALREADY_COMPLETED");
            assertThat(h.body(h.send("GET",c.app()+"/analyses",null,null))).hasSize(2);
        }
        assertThatThrownBy(()->{try(var ignored=start(false,"--loan.product.annual-rate-percent=19.00")) {}}).hasStackTraceContaining("productVersion is already bound to different terms");
    }
}
