package com.nurlan.loanassistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nurlan.loanassistant.ai.*;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.*;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.BrowserWebDriverContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Explicit -Pui-e2e suite: real HTTP, Spring services, PostgreSQL and Docker Chrome. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="loan.ai.mode=DEMO")
@org.testcontainers.junit.jupiter.Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class UiBrowserE2ETest {
    static final String BROWSER_IMAGE="selenium/standalone-chrome:4.27.0-20241204";
    static final ObjectMapper JSON=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.12");
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        // PER_CLASS Spring injection precedes the JUnit container beforeAll callback.
        DB.start();
        p.add("spring.datasource.url",DB::getJdbcUrl);p.add("spring.datasource.username",DB::getUsername);p.add("spring.datasource.password",DB::getPassword);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean FactDialogueAdapter dialogue;
    @MockitoBean MonthlyRevenueExtractor monthly;
    @MockitoSpyBean AnalysisAdapter analysis;
    BrowserWebDriverContainer<?> browser;
    RemoteWebDriver driver;
    WebDriverWait wait;
    String origin;
    String demoApp,demoReport,demoAttempt;

    @BeforeAll void startBrowser() {
        Testcontainers.exposeHostPorts(port);
        var options=new ChromeOptions().addArguments("--headless=new","--no-sandbox","--disable-dev-shm-usage");
        browser=new BrowserWebDriverContainer<>(DockerImageName.parse(BROWSER_IMAGE)).withCapabilities(options).withSharedMemorySize(2L*1024*1024*1024);
        browser.start();
        driver=new RemoteWebDriver(browser.getSeleniumAddress(),options);
        driver.manage().timeouts().scriptTimeout(Duration.ofSeconds(45));
        driver.manage().window().setSize(new Dimension(1360,1000));
        wait=new WebDriverWait(driver,Duration.ofSeconds(30));
        origin="http://host.testcontainers.internal:"+port;
    }
    @AfterAll void stopBrowser(){if(driver!=null)driver.quit();if(browser!=null)browser.stop();}
    @BeforeEach void configure() {
        reset(dialogue,monthly,analysis);
        doAnswer(a->new DemoFactDialogueAdapter().process(a.getArgument(0))).when(dialogue).process(any());
        driver.get(origin+"/");ready();
        driver.executeScript("localStorage.clear();sessionStorage.clear()");
        driver.navigate().refresh();ready();
    }
    @AfterEach void noPaidProvider(TestInfo info)throws Exception {
        screenshot(info.getTestMethod().orElseThrow().getName());
        verifyNoInteractions(monthly);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE mode <> 'DEMO'",Integer.class)).isZero();
    }
    void screenshot(String name)throws Exception {
        var dir=Path.of("target/ui-screenshots");Files.createDirectories(dir);
        Files.writeString(dir.resolve(name+".txt"),driver.findElement(By.tagName("body")).getText());
        Files.writeString(dir.resolve(name+".html"),driver.getPageSource());
        Files.writeString(dir.resolve(name+"-aria.txt"),(String)driver.executeScript("return [...document.querySelectorAll('label,button,[aria-current],[aria-invalid],[role]')].map(e=>e.tagName+' '+e.textContent+' '+[...e.attributes].filter(a=>a.name.startsWith('aria-')||a.name==='role'||a.name==='for').map(a=>a.name+'='+a.value).join(' ')).join('\\n')"));
        Files.write(dir.resolve(name+".png"),driver.getScreenshotAs(OutputType.BYTES));
    }
    void ready(){wait.until(d->d.findElement(By.id("main")).getAttribute("aria-busy")==null && !d.findElements(By.cssSelector("#main h1")).isEmpty());var checks=driver.findElements(By.linkText("Проверить сведения"));if(!checks.isEmpty()){checks.getFirst().click();wait.until(d->!d.findElements(By.id("confirm-facts")).isEmpty());}}
    WebElement find(String id){if(id.equals("confirm-facts")){wait.until(d->!d.findElements(By.id(id)).isEmpty()||!d.findElements(By.linkText("Проверить сведения")).isEmpty());var checks=driver.findElements(By.linkText("Проверить сведения"));if(!checks.isEmpty()){checks.getFirst().click();ready();}}return wait.until(d->{try{var found=d.findElement(By.id(id));((JavascriptExecutor)d).executeScript("for(let p=arguments[0].parentElement;p;p=p.parentElement)if(p.tagName==='DETAILS')p.open=true",found);var visible=d.findElement(By.id(id));return visible.isDisplayed()?visible:null;}catch(StaleElementReferenceException retryOnDomReplacement){return null;}});}
    void type(String id,String value){if(id.equals("applicationId")){driver.executeScript("const f=document.getElementById('applicationId');for(let p=f?.parentElement;p;p=p.parentElement)if(p.tagName==='DETAILS')p.open=true");}openFact(id);var input=find(id);input.clear();input.sendKeys(value);}
    void choose(String id,String value){openFact(id);new Select(find(id)).selectByValue(value);}
    void openFact(String id){String name=id.split("-")[0];var buttons=driver.findElements(By.cssSelector("[data-edit-fact=\""+name+"\"]"));if(!buttons.isEmpty()&&!driver.findElement(By.id(id)).isDisplayed())buttons.getFirst().click();}
    void click(String id){wait.until(ExpectedConditions.elementToBeClickable(By.id(id))).click();}
    void changes(String id){var old=find(id);old.click();wait.until(ExpectedConditions.stalenessOf(old));ready();}
    void bodyContains(String value){wait.until(d->d.findElement(By.tagName("body")).getText().contains(value));}
    void go(String hash){driver.get(origin+"/"+hash);ready();}
    String currentApp(){return driver.getCurrentUrl().split("/entrepreneur/")[1].split("[?#]")[0];}
    JsonNode get(String path)throws Exception{return JSON.readTree(send("GET",path,null).body());}
    HttpResponse<String> send(String method,String path,String body)throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path));
        if(body!=null)request.header("Content-Type","application/json").header("Idempotency-Key",UUID.randomUUID().toString());
        return HttpClient.newHttpClient().send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    ObjectNode applicationBody(String source){return FactAttemptHttpIntegrationTest.draft().put("requestedAmount",600000).put("termMonths",12).put("businessDescription",source);}
    String createByHttp(String source)throws Exception{return JSON.readTree(send("POST","/api/applications",applicationBody(source).toString()).body()).path("id").asText();}
    void fillDemo(){click("fill-demo");var replace=driver.findElements(By.id("confirm-example-replace"));if(!replace.isEmpty())replace.getFirst().click();}
    void createDemo(){fillDemo();changes("create-application");}
    void start(){if(!driver.findElements(By.id("start-attempt")).isEmpty())changes("start-attempt");}
    void answer(String value){type("answer",value);changes("save-answer");}
    /** Test-only one-shot fault injection, run once between the select lookup and its read in {@link #attemptId()}. */
    Runnable afterAttemptSelectLookup;
    /** One bounded wait covers lookup, details opening, visibility and the selected-value read; DOM replacement repeats only this read. */
    String attemptId(){return wait.until(d->{try{var select=d.findElement(By.id("attempt-select"));((JavascriptExecutor)d).executeScript("for(let p=arguments[0].parentElement;p;p=p.parentElement)if(p.tagName==='DETAILS')p.open=true",select);if(!select.isDisplayed())return null;var inject=afterAttemptSelectLookup;afterAttemptSelectLookup=null;if(inject!=null)inject.run();return new Select(select).getFirstSelectedOption().getAttribute("value");}catch(StaleElementReferenceException retryOnDomReplacement){return null;}});}
    String reportId(){return new Select(find("report-select")).getFirstSelectedOption().getAttribute("value");}
    void editDetails(){driver.executeScript("document.querySelectorAll('details').forEach(d=>{if(d.querySelector('#save-application'))d.open=true;})");}
    void confirmPreparedSummary(){
        type("monthlyRevenue-value","1500000");type("operatingExpenses-value","1000000");
        choose("existingObligationPayments-state","NONE");type("repaymentSource-value","Доход бизнеса");changes("confirm-facts");
    }
    void preparedConfirmation(){createDemo();start();answer(DemoFactDialogueAdapter.ANSWER);confirmPreparedSummary();}


    @Test @Order(32) void fix1CommittedLostTakeAndCloseRefreshReplayOwnOnly()throws Exception {
        for(String action:List.of("take","close"))for(String fresh:List.of("","Новый ввод","Отправленный текст")){
            go("#/entrepreneur");preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId(),base="/api/manager/applications/"+id+"/reviews/"+op;
            go("#/manager/"+id+"/"+op);type("comment","Отправленный текст");loseNext(base+"/"+action);click(action+"-review");bodyContains("Повторить сохранённый запрос");
            var before=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));
            JsonNode command=null;for(var item:before)if(item.path("context").path("report").asText().equals(op))command=item;
            assertThat(command).isNotNull();String key=command.path("key").asText(),body=command.path("body").asText(),context=command.path("context").toString();
            String foreign="{\"comment\":\"Копия другой команды\",\"sourceSnapshot\":\"other-generation\",\"commandKey\":\"other-command\"}";
            driver.executeScript("localStorage.setItem(arguments[0],arguments[1]);localStorage.setItem(arguments[2],JSON.stringify([JSON.parse(arguments[1])]))","bla.draft.v2.managerUnsent.other-material",foreign,"bla.draft.v2.managerUnsent."+op);
            if(!fresh.isEmpty())type("comment",fresh);
            driver.navigate().refresh();ready();assertThat(get(base).path("actions")).hasSize(1);
            assertThat((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')")).contains("\"state\":\"pending\"");
            driver.findElement(By.cssSelector("[data-replay='"+key+"']")).click();wait.until(d->d.findElements(By.cssSelector("[data-replay='"+key+"']")).isEmpty());ready();
            assertThat(driver.getCurrentUrl()).contains(op);assertThat(get(base).path("actions")).hasSize(1);assertThat(get(base).path("actions").get(0).path("comment").asText()).isEqualTo("Отправленный текст");
            var copies=JSON.readTree((String)driver.executeScript("return localStorage.getItem(arguments[0])","bla.draft.v2.managerUnsent."+op));
            assertThat(copies).hasSize(fresh.isEmpty()?1:2);assertThat(copies.toString()).doesNotContain(key);assertThat(copies.toString()).contains("Копия другой команды");assertThat((String)driver.executeScript("return localStorage.getItem('bla.draft.v2.managerUnsent.other-material')")).isEqualTo(foreign);
            if(fresh.isEmpty())assertThat(copies.toString()).doesNotContain("Отправленный текст");else {assertThat(copies.toString()).contains(fresh);bodyContains("Ваш несохранённый комментарий");}
            var after=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));for(var item:after)if(item.path("key").asText().equals(key)){assertThat(item.path("body").asText()).isEqualTo(body);assertThat(item.path("context").toString()).isEqualTo(context);}
            if(fresh.isEmpty()){driver.findElement(By.xpath("//summary[normalize-space()='История действий']")).click();bodyContains("Отправленный текст");}
            screenshot("fix1-"+action+"-"+(fresh.isEmpty()?"sent-only":fresh.equals("Отправленный текст")?"fresh-equal":"fresh-different"));
        }
    }

    @Test @Order(33) void fix1RealBasePendingSnapshotRetainedTruthfully()throws Exception {
        for(String action:List.of("take","close")){
            go("#/entrepreneur");preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId(),base="/api/manager/applications/"+id+"/reviews/"+op;
            String old="{\"comment\":\"Текст из BASE\",\"expectedReviewStatus\":\"NEW\"}";
            driver.executeScript("sessionStorage.setItem(arguments[0],arguments[1])","bla.draft.manager."+op,old);loseNext(base+"/"+action);
            var outcome=driver.executeAsyncScript("const done=arguments[arguments.length-1],app=arguments[0],report=arguments[1],action=arguments[2],snapshot=arguments[3];import('/js/commands.js').then(m=>m.execute({url:'/api/manager/applications/'+app+'/reviews/'+report+'/'+action,body:{expectedDataVersion:1,expectedReviewStatus:'NEW',comment:'Текст из BASE'},context:{kind:'manager',app,report,slot:'manager.'+report,draft:'manager.'+report,draftSnapshot:snapshot,label:'BASE manager action'}})).then(()=>done('unexpected response'),()=>done('lost after commit'));",id,op,action,old);
            assertThat(outcome).isEqualTo("lost after commit");var journal=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));JsonNode command=null;for(var c:journal)if(c.path("context").path("report").asText().equals(op))command=c;assertThat(command).isNotNull();assertThat(command.path("context").path("draftSnapshot").asText()).isEqualTo(old);String key=command.path("key").asText(),body=command.path("body").asText(),context=command.path("context").toString();
            go("#/manager/"+id+"/"+op);driver.navigate().refresh();ready();assertThat(get(base).path("actions")).hasSize(1);
            driver.findElement(By.cssSelector("[data-replay='"+key+"']")).click();wait.until(d->d.findElements(By.cssSelector("[data-replay='"+key+"']")).isEmpty());bodyContains("Действие сохранено. Локальный текст оставлен для проверки");
            assertThat(driver.findElement(By.id("main")).getText()).doesNotContain("Ваш несохранённый комментарий");bodyContains("Текст из BASE");assertThat(get(base).path("actions")).hasSize(1);assertThat(driver.getCurrentUrl()).contains(op);
            journal=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));for(var c:journal)if(c.path("key").asText().equals(key)){assertThat(c.path("body").asText()).isEqualTo(body);assertThat(c.path("context").toString()).isEqualTo(context);assertThat(c.path("method").asText()).isEqualTo("POST");assertThat(c.path("url").asText()).isEqualTo(base+"/"+action);}
            driver.navigate().refresh();ready();bodyContains("Действие сохранено. Локальный текст оставлен для проверки");screenshot("fix1-base-"+action);
        }
    }

    @Test @Order(31) void managerMigrationFailureRetainsSourceAndNewCopyWins()throws Exception {
        preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId();String key="manager."+op,hash="#/manager/"+id+"/"+op;
        String legacy="{\"comment\":\"Старый менеджерский текст\",\"expectedReviewStatus\":\"NEW\"}";
        driver.executeScript("sessionStorage.setItem(arguments[0],arguments[1]);Storage.prototype.setItem=function(){throw new DOMException('Injected failure','QuotaExceededError')}","bla.draft."+key,legacy);
        go(hash);bodyContains("Черновик не сохранён в браузере");assertThat(find("comment").getAttribute("value")).isEqualTo("Старый менеджерский текст");
        assertThat(driver.executeScript("return sessionStorage.getItem(arguments[0])","bla.draft."+key)).isEqualTo(legacy);assertThat(driver.executeScript("return localStorage.getItem(arguments[0])","bla.draft.v2."+key)).isNull();
        driver.navigate().refresh();ready();type("comment","Новая копия важнее старой");driver.navigate().refresh();ready();assertThat(find("comment").getAttribute("value")).isEqualTo("Новая копия важнее старой");
        type("comment","Совпадающий новый ввод");String path="/api/manager/applications/"+id+"/reviews/"+op+"/close";
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const r=await original(url,init);if(url===arguments[0]&&init?.method==='POST')await new Promise(resolve=>setTimeout(resolve,1600));return r;}",path);
        click("close-review");type("comment","Совпадающий новый ввод");bodyContains("Ваш несохранённый комментарий");
        assertThat((String)driver.executeScript("return localStorage.getItem(arguments[0])","bla.draft.v2."+key)).contains("Совпадающий новый ввод");
    }
    @Test @Order(30) void managerRelatedChainReadFailureAndTerminalSuccess()throws Exception {
        preparedConfirmation();String id=currentApp(),aid=attemptId();changes("start-analysis");String rootOp=reportId();
        String confirmations="/api/applications/"+id+"/fact-attempts/"+aid+"/confirmations";
        String root=get(confirmations).path("currentConfirmationId").asText();
        ObjectNode facts=get(confirmations+"/"+root).path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",1500001);
        var correction=send("POST",confirmations+"/"+root+"/corrections",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString());assertThat(correction.statusCode()).isEqualTo(201);
        String middle=JSON.readTree(correction.body()).path("confirmationId").asText();
        facts=get(confirmations+"/"+middle).path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",1500000);
        correction=send("POST",confirmations+"/"+middle+"/corrections",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString());assertThat(correction.statusCode()).isEqualTo(201);
        String terminal=JSON.readTree(correction.body()).path("confirmationId").asText();String hash="#/manager/"+id+"/"+rootOp;
        go(hash);bodyContains("Готового успешного результата по действующим сведениям ещё нет");
        driver.executeScript("const original=fetch;window.fetch=(url,init)=>{if(url===arguments[0]){window.fetch=original;return Promise.reject(new TypeError('Injected chain read failure'));}return original(url,init);}",confirmations);
        changes("refresh-materials");bodyContains("Не удалось прочитать связи");driver.findElement(By.xpath("//button[normalize-space()='Повторить чтение связей']")).click();bodyContains("Готового успешного результата по действующим сведениям ещё нет");
        go("#/entrepreneur/"+id+"?attempt="+aid+"&confirmation="+terminal);changes("start-analysis");String updated=reportId();go(hash);
        assertThat(driver.findElement(By.linkText("Открыть обновлённые материалы")).getAttribute("href")).contains(updated);assertThat(driver.findElements(By.id("close-review"))).isEmpty();narrowCapture("manager-historical-chain");
        // Isolated projection preparation: exercise multiple product results without changing providers or production fixtures.
        String extra=UUID.randomUUID().toString(),material="/api/manager/applications/"+id+"/reviews/"+rootOp;
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const response=await original(url,init);if(url===arguments[0]){const value=await response.json();value.eligibility.linkedSuccessfulReviews.push({analysisOperationId:arguments[1],confirmationId:arguments[2],productVersion:'test-second-product',reviewStatus:'NEW'});return new Response(JSON.stringify(value),{status:200,headers:{'Content-Type':'application/json'}});}return response;}",material,extra,terminal);
        changes("refresh-materials");bodyContains("Выберите конкретный результат по действующим сведениям");
        assertThat(driver.findElements(By.cssSelector("#main a[href*='"+updated+"']"))).hasSize(1);assertThat(driver.findElements(By.cssSelector("#main a[href*='"+extra+"']"))).hasSize(1);
    }
    @Test @Order(29) void managerLateCloseKeepsNewInputAndSeparateRole()throws Exception {
        preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId();String path="/api/manager/applications/"+id+"/reviews/"+op;
        go("#/manager/"+id+"/"+op);type("comment","Сохранённое заключение");
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const r=await original(url,init);if(url===arguments[0]&&init?.method==='POST')await new Promise(resolve=>setTimeout(resolve,1600));return r;}",path+"/close");
        click("close-review");type("comment","Другой текст во время отправки");bodyContains("Комментарий при завершении рассмотрения");bodyContains("Ваш несохранённый комментарий");bodyContains("Другой текст во время отправки");
        assertThat(get(path).path("actions").get(0).path("comment").asText()).isEqualTo("Сохранённое заключение");assertThat(driver.findElements(By.id("comment"))).isEmpty();
        narrowCapture("manager-unsent-after-close");
        driver.executeScript("document.querySelector('aside').scrollIntoView({block:'start'})");screenshot("manager-unsent-visible");
        driver.findElement(By.linkText("Предприниматель")).click();ready();bodyContains("Сохранённое заключение");
        assertThat(driver.findElement(By.id("main")).getText()).doesNotContain("Другой текст во время отправки");
    }
    @Test @Order(28) void managerDraftSurvivesTabCloseAndSnapshotFailureBlocksPost()throws Exception {
        preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId();String hash="#/manager/"+id+"/"+op;
        go(hash);type("comment","Черновик после закрытия вкладки <b>текст</b>");
        String oldWindow=driver.getWindowHandle();driver.switchTo().newWindow(WindowType.TAB);String newWindow=driver.getWindowHandle();
        driver.switchTo().window(oldWindow).close();driver.switchTo().window(newWindow);go(hash);
        assertThat(find("comment").getAttribute("value")).isEqualTo("Черновик после закрытия вкладки <b>текст</b>");
        narrowCapture("manager-open");
        int before=jdbc.queryForObject("SELECT count(*) FROM manager_actions",Integer.class);
        driver.executeScript("const original=Storage.prototype.setItem;Storage.prototype.setItem=function(k,v){if(k==='bla.commands.v1')throw new DOMException('Injected snapshot failure','QuotaExceededError');return original.call(this,k,v)}");
        click("close-review");bodyContains("Отправка остановлена");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM manager_actions",Integer.class)).isEqualTo(before);
        assertThat(find("comment").getAttribute("value")).contains("Черновик после закрытия");
        driver.navigate().refresh();ready();loseNext("/api/manager/applications/"+id+"/reviews/"+op+"/close");click("close-review");bodyContains("Повторить сохранённый запрос");
        assertThat(get("/api/manager/applications/"+id+"/reviews/"+op).path("reviewStatus").asText()).isEqualTo("CLOSED");
        driver.findElement(By.cssSelector("[data-replay]")).click();bodyContains("Комментарий при завершении рассмотрения");
        wait.until(d->d.findElements(By.cssSelector("[data-replay]")).isEmpty());assertThat(driver.findElements(By.id("comment"))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM manager_actions",Integer.class)).isEqualTo(before+1);
        narrowCapture("manager-closed-replay");
    }
    @Test @Order(11) void managerDraftMigrationFiltersAndTakeText()throws Exception {
        preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId();
        driver.executeScript("sessionStorage.setItem(arguments[0],JSON.stringify({comment:'Старый черновик',expectedReviewStatus:'NEW'}))","bla.draft.manager."+op);
        go("#/manager/"+id+"/"+op);assertThat(find("comment").getAttribute("value")).isEqualTo("Старый черновик");
        assertThat((String)driver.executeScript("return localStorage.getItem(arguments[0])","bla.draft.v2.manager."+op)).contains("Старый черновик");
        type("comment","Отправлено с TAKE");driver.navigate().refresh();ready();assertThat(find("comment").getAttribute("value")).isEqualTo("Отправлено с TAKE");changes("take-review");driver.findElement(By.xpath("//summary[normalize-space()='История действий']")).click();bodyContains("Отправлено с TAKE");
        assertThat(find("comment").getAttribute("value")).isEmpty();assertThat(driver.findElements(By.id("take-review"))).isEmpty();
        driver.navigate().refresh();ready();assertThat(find("comment").getAttribute("value")).isEmpty();
        type("comment","Заключение после TAKE");changes("close-review");assertThat(driver.findElements(By.id("comment"))).isEmpty();bodyContains("Заключение после TAKE");
        screenshot("manager-closed");
        go("#/manager?scope=all&confirmationScope=all&status=CLOSED");
        driver.findElement(By.cssSelector("[data-review='"+op+"'] a")).click();ready();
        driver.findElement(By.linkText("← К списку")).click();ready();
        assertThat(new Select(find("scope")).getFirstSelectedOption().getAttribute("value")).isEqualTo("all");
        assertThat(new Select(find("confirmationScope")).getFirstSelectedOption().getAttribute("value")).isEqualTo("all");
        assertThat(new Select(find("status")).getFirstSelectedOption().getAttribute("value")).isEqualTo("CLOSED");
    }
    @Test @Order(9) void correctedUnanalyzedContextSurvivesWithoutBrowserJournal()throws Exception {
        preparedConfirmation();String id=currentApp(),attempt=attemptId();changes("start-analysis");String op=reportId();
        var root=get("/api/applications/"+id+"/fact-attempts/"+attempt).path("confirmationId").asText();
        String path="/api/applications/"+id+"/fact-attempts/"+attempt+"/confirmations/"+root;
        ObjectNode facts=get(path).path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",1500001);
        var response=send("POST",path+"/corrections",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);String current=JSON.readTree(response.body()).path("confirmationId").asText();
        driver.executeScript("localStorage.clear();sessionStorage.clear()");go("#/entrepreneur/"+id);
        bodyContains("Исправления подтверждены. Нового успешного анализа ещё нет.");assertThat(new Select(find("confirmation-select")).getFirstSelectedOption().getAttribute("value")).isEqualTo(current);assertThat(find("start-analysis").isEnabled()).isFalse();
        assertThat(get("/api/applications/"+id+"/fact-attempts/"+attempt).path("confirmationId").asText()).isEqualTo(root);
        go("#/manager/"+id+"/"+op);bodyContains("подтверждённые сведения заменены");assertThat(driver.findElements(By.id("take-review"))).isEmpty();assertThat(driver.findElements(By.id("close-review"))).isEmpty();
    }

    void settled(){wait.until(d->d.findElement(By.id("main")).getAttribute("aria-busy")==null&&!d.findElements(By.cssSelector("#main h1")).isEmpty());}
    WebElement namedButton(String name){return wait.until(ExpectedConditions.elementToBeClickable(By.xpath("//button[normalize-space()='"+name+"']")));}
    void namedAction(String name){var old=namedButton(name);old.click();wait.until(ExpectedConditions.stalenessOf(old));settled();}
    void namedLink(String name){var old=driver.findElement(By.linkText(name));old.click();wait.until(ExpectedConditions.stalenessOf(old));settled();}
    @Test @Order(1) void emptyManagerAndFullPreparedDemo()throws Exception {
        driver.get(origin+"/");settled();
        namedButton("Быстрый пример: пекарня").click();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isZero();
        namedAction("Продолжить с помощником");
        bodyContains("Из какого источника вы планируете погашать новый кредит?");
        assertThat(driver.findElements(By.xpath("//*[normalize-space(text())='Из какого источника вы планируете погашать новый кредит?']")).stream().filter(WebElement::isDisplayed).count()).isEqualTo(1);
        assertThat(driver.findElements(By.xpath("//h2[normalize-space()='Предварительный результат']"))).isEmpty();
        namedButton("Подставить учебный ответ").click();
        assertThat(driver.findElement(By.cssSelector("textarea[name='answer']")).getAttribute("value")).isEqualTo("Источник: бизнес.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_answers",Integer.class)).isZero();
        screenshot("fix1-question-desktop");namedAction("Отправить ответ");
        namedLink("Проверить сведения");
        bodyContains("Если всё верно — подтвердите");
        assertThat(driver.findElement(By.cssSelector("[data-fact='monthlyRevenue']")).getText()).contains("900000");
        assertThat(driver.findElement(By.cssSelector("[data-fact='existingObligationPayments']")).getText()).contains("50000");
        narrowCapture("fix1-primary-check");
        namedAction("Подтвердить сведения");verify(analysis,never()).analyze(any());
        narrowCapture("fix1-analysis-action");namedAction("Получить предварительный результат");
        bodyContains("Рекомендуется к рассмотрению");bodyContains("подготовленный учебный анализ");
        assertThat(driver.findElements(By.cssSelector("[aria-label='График платежей'] tbody tr"))).hasSize(12);
        narrowCapture("fix1-result");
        String resultHash=driver.getCurrentUrl();demoApp=currentApp();demoAttempt=attemptId();demoReport=reportId();
        var stored=get("/api/applications/"+demoApp+"/analyses/"+demoReport);
        assertThat(stored.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(stored.path("repaymentPlan").path("totalRepayment").decimalValue()).isEqualByComparingTo("660095.96");
        driver.findElement(By.linkText("Менеджер")).click();settled();
        namedLink("Учебная пекарня");
        namedAction("Взять в работу");type("comment","Сведения и график рассмотрены. Учебное рассмотрение завершено.");namedAction("Завершить рассмотрение");
        driver.findElement(By.linkText("Предприниматель")).click();settled();
        assertThat(driver.getCurrentUrl()).isEqualTo(resultHash);
        namedAction("Обновить статус рассмотрения");bodyContains("Комментарий при завершении рассмотрения");bodyContains("Сведения и график рассмотрены. Учебное рассмотрение завершено.");
        assertThat(jdbc.queryForObject("SELECT original_answer FROM fact_answers WHERE application_id=?::uuid",String.class,demoApp)).isEqualTo("Источник: бизнес.");
        verify(analysis,times(1)).analyze(any());screenshot("entrepreneur-closed-review");
    }
    @Test @Order(2) void lostRealCreateResponseRefreshAndExactExplicitReplay()throws Exception {
        int before=jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class);
        fillDemo();loseNext("/api/applications");click("create-application");
        bodyContains("Повторить сохранённый запрос");
        var snapshot=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')")).get(0);
        assertThat(snapshot.path("state").asText()).isEqualTo("pending");
        String exact=snapshot.path("body").asText(),key=snapshot.path("key").asText();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isEqualTo(before+1);
        driver.navigate().refresh();ready();
        assertThat(JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')")).get(0).path("body").asText()).isEqualTo(exact);
        var repeat=driver.findElement(By.cssSelector("[data-replay='"+key+"']"));repeat.click();wait.until(d->d.getCurrentUrl().contains("/entrepreneur/"));ready();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isEqualTo(before+1);
        assertThat(JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')")).get(0).path("key").asText()).isEqualTo(key);
        find("start-attempt");driver.navigate().refresh();ready();find("start-attempt");
        go("#/entrepreneur");type("applicationId",getLastCreatedId());changes("open-application");find("start-attempt");
    }
    String getLastCreatedId(){return jdbc.queryForObject("SELECT id::text FROM application_drafts ORDER BY created_at DESC LIMIT 1",String.class);}
    void loseNext(String path){driver.executeScript("const original=window.fetch;window.fetch=async(...args)=>{const response=await original(...args);if(args[0]===arguments[0]&&args[1]?.method==='POST'){window.fetch=original;throw new TypeError('Injected lost response after real server commit');}return response;}",path);}

    @Test @Order(3) void precisionAndUnchangedCandidateNumbersSurviveConfirmation()throws Exception {
        final String huge="9007199254740993.27";
        final String source="Выручка "+huge+" рублей в месяц. Расходы 1.25 рублей в месяц. Платежи отсутствуют. Источник: бизнес.";
        doAnswer(a->largePrepared(a.getArgument(0),huge)).when(dialogue).process(any());
        fillDemo();type("requestedAmount","600000.27");type("businessDescription",source);changes("create-application");String id=currentApp();start();
        openFact("monthlyRevenue-value");assertThat(find("monthlyRevenue-value").getAttribute("value")).isEqualTo(huge);
        driver.findElement(By.cssSelector("[data-fact='monthlyRevenue'] > details > summary")).click();bodyContains("Заявлено: "+huge);
        type("operatingExpenses-value","1.25e0");
        changes("confirm-facts");
        String aid=attemptId();JsonNode attempt=get("/api/applications/"+id+"/fact-attempts/"+aid);
        JsonNode c=get("/api/applications/"+id+"/fact-attempts/"+aid+"/confirmations/"+attempt.path("confirmationId").asText());
        assertThat(c.path("facts").path("monthlyRevenue").path("value").decimalValue()).isEqualByComparingTo(huge);
        assertThat(c.path("facts").path("monthlyRevenue").path("candidates")).hasSize(1);
        assertThat(c.path("facts").path("operatingExpenses").path("candidates")).hasSize(1);
        assertThat(c.path("facts").path("monthlyRevenue").path("candidates").get(0).path("submittedValue").decimalValue()).isEqualByComparingTo(huge);
        assertThat(get("/api/applications/"+id).path("requestedAmount").decimalValue()).isEqualByComparingTo("600000.27");
        var journal=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));
        var body=JSON.readTree(journal.get(journal.size()-1).path("body").asText());
        assertThat(body.path("facts").path("monthlyRevenue").path("value").isNumber()).isTrue();
        assertThat(body.path("facts").path("monthlyRevenue").path("candidates").get(0).path("submittedValue").isNumber()).isTrue();
    }
    FactDialogueResult largePrepared(FactDialogueInput input,String amount) throws Exception {
        var wire=JSON.createObjectNode().put("capacityExceeded",false);var result=wire.putObject("result").put("sufficient",true).putNull("question");var facts=result.putObject("facts");
        for(String name:List.of("monthlyRevenue","operatingExpenses","existingObligationPayments","repaymentSource")) {
            var f=facts.putObject(name).put("state","UNKNOWN").putNull("value").putNull("conflictDescription");if(!name.equals("repaymentSource"))f.putNull("period");f.putArray("candidates");
        }
        var f=(ObjectNode)facts.get("monthlyRevenue");f.put("state","KNOWN").put("value",new BigDecimal(amount)).put("period","MONTH");
        f.withArray("candidates").addObject().put("origin","SOURCE_TEXT").putNull("round").put("quote","Выручка "+amount+" рублей в месяц.").put("submittedValue",new BigDecimal(amount)).put("period","MONTH").put("attemptId",input.attemptId().toString()).put("dataVersion",input.dataVersion());
        var expenses=(ObjectNode)facts.get("operatingExpenses");expenses.put("state","KNOWN").put("value",new BigDecimal("1.25")).put("period","MONTH");
        expenses.withArray("candidates").addObject().put("origin","SOURCE_TEXT").putNull("round").put("quote","Расходы 1.25 рублей в месяц.").put("submittedValue",new BigDecimal("1.25")).put("period","MONTH").put("attemptId",input.attemptId().toString()).put("dataVersion",input.dataVersion());
        var obligations=(ObjectNode)facts.get("existingObligationPayments");obligations.put("state","NONE");
        obligations.withArray("candidates").addObject().put("origin","SOURCE_TEXT").putNull("round").put("quote","Платежи отсутствуют.").putNull("submittedValue").putNull("period").put("attemptId",input.attemptId().toString()).put("dataVersion",input.dataVersion());
        var repayment=(ObjectNode)facts.get("repaymentSource");repayment.put("state","KNOWN").put("value","бизнес");
        repayment.withArray("candidates").addObject().put("origin","SOURCE_TEXT").putNull("round").put("quote","Источник: бизнес.").put("submittedValue","бизнес").putNull("period").put("attemptId",input.attemptId().toString()).put("dataVersion",input.dataVersion());
        return new FactDialogueResult(JSON.treeToValue(result,FactModelResult.class),new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null));
    }

    @Test @Order(4) void fifthAnswerFailureCannotConfirmOrPublishSixthQuestion()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.CONFLICT_SOURCE);go("#/entrepreneur/"+id);start();
        for(int round=1;round<=4;round++){
            if(round==4)doThrow(new IllegalStateException("Explicit test provider failure")).when(dialogue).process(any());
            if(round<3){
                namedButton("Не знаю").click();
                assertThat(driver.findElement(By.cssSelector("textarea[name='answer']")).getAttribute("value")).isEqualTo("Не знаю.");
                assertThat(get("/api/applications/"+id+"/fact-attempts/"+attemptId()).path("completedRounds").asInt()).isEqualTo(round-1);
                namedAction("Отправить ответ");ready();
            }else answer(round==3?DemoFactDialogueAdapter.THIRD_CONFLICT:"Не знаю.");
            if(round==4){bodyContains("Техническая ошибка");assertThat(driver.findElements(By.id("confirm-facts"))).isEmpty();
                doAnswer(a->new DemoFactDialogueAdapter().process(a.getArgument(0))).when(dialogue).process(any());changes("advance-attempt");
            }else assertThat(driver.findElements(By.id("confirm-facts"))).isEmpty();
        }        find("confirm-facts");choose("monthlyRevenue-state","CONFLICT");type("monthlyRevenue-conflict","Сохраняю противоречие исходного текста и третьего ответа.");changes("confirm-facts");
        var a=get("/api/applications/"+id+"/fact-attempts/"+attemptId());
        assertThat(a.path("dialogue")).hasSize(4);assertThat(a.path("processedRounds").asInt()).isEqualTo(4);
        assertThat(a.path("completedRounds").asInt()).isEqualTo(4);assertThat(driver.findElements(By.id("save-answer"))).isEmpty();
        for(int i=0;i<4;i++)assertThat(a.path("dialogue").get(i).path("answer").path("text").asText()).isEqualTo(i==2?DemoFactDialogueAdapter.THIRD_CONFLICT:"Не знаю.");
    }

    @Test @Order(5) void failedAnalysisIsTechnicalAndAllVerdictsAreVisible()throws Exception {
        doThrow(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null))).when(analysis).analyze(any());
        preparedConfirmation();changes("start-analysis");
        assertThat(driver.findElement(By.cssSelector("[data-analysis-status]")).getAttribute("data-analysis-status")).isEqualTo("FAILED");
        assertThat(driver.findElements(By.cssSelector("[data-verdict]"))).isEmpty();bodyContains("Техническая ошибка");
        // Explicit test provider returns contract-valid saved reports through the real analysis service.
        var original=AnalysisHttpIntegrationTest.report();
        for(var verdict:AnalysisReport.Verdict.values()){
            var stops=verdict==AnalysisReport.Verdict.NOT_RECOMMENDED?List.of(new AnalysisReport.StopFactor(AnalysisReport.StopKind.PERSONAL_CONSUMER_PURPOSE,"Учебная личная цель",List.of("/application/loanPurpose"))):List.<AnalysisReport.StopFactor>of();
            var missing=verdict==AnalysisReport.Verdict.INSUFFICIENT_INFORMATION?List.of(new AnalysisReport.Finding("Тестовый пробел",List.of("/application/businessDescription"))):List.<AnalysisReport.Finding>of();
            doReturn(new AnalysisResult(new AnalysisReport(verdict,original.summary(),original.rationale(),List.of(),List.of(),List.of(),missing,stops,original.limitations()),new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null))).when(analysis).analyze(any());
            go("#/entrepreneur");preparedConfirmation();String id=currentApp();changes("start-analysis");
            assertThat(driver.findElement(By.cssSelector("[data-verdict]")).getAttribute("data-verdict")).isEqualTo(verdict.name());
            String op=reportId();
            if(verdict==AnalysisReport.Verdict.INSUFFICIENT_INFORMATION){click("clarify-application");assertThat(driver.switchTo().activeElement().getAttribute("id")).isEqualTo("businessDescription");bodyContains("Сохранить изменения");}
            go("#/manager/"+id+"/"+op);
            assertThat(driver.findElement(By.cssSelector("[data-verdict]")).getAttribute("data-verdict")).isEqualTo(verdict.name());
            go("#/manager?scope=all");assertThat(driver.findElements(By.cssSelector("[data-review='"+op+"']"))).hasSize(1);
        }
    }

    @Test @Order(6) void historicalMaterialsAndDraftConflictKeepUserInput()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE);go("#/entrepreneur/"+id);editDetails();type("industry","Мой несохранённый ввод");
        var update=applicationBody(DemoFactDialogueAdapter.COMPLETE).put("expectedDataVersion",1).put("industry","Внешнее изменение");
        assertThat(send("PUT","/api/applications/"+id,update.toString()).statusCode()).isEqualTo(200);
        click("save-application");bodyContains("Версия заявки изменилась");ready();editDetails();find("accept-current-version");
        assertThat(find("industry").getAttribute("value")).isEqualTo("Мой несохранённый ввод");
        click("accept-current-version");changes("save-application");
        assertThat(get("/api/applications/"+id).path("dataVersion").asInt()).isEqualTo(3);
        // No-op does not invent another version.
        editDetails();changes("save-application");bodyContains("Изменений нет");
        String path="/api/applications/"+demoApp;
        ObjectNode current=(ObjectNode)get(path);ObjectNode newFields=JSON.createObjectNode().put("expectedDataVersion",current.path("dataVersion").asInt());
        for(String name:List.of("businessName","industry","businessAgeMonths","requestedAmount","termMonths","loanPurpose","businessDescription"))newFields.set(name,current.get(name));
        newFields.put("industry","Исторический отчёт");assertThat(send("PUT",path,newFields.toString()).statusCode()).isEqualTo(200);
        go("#/manager/"+demoApp+"/"+demoReport);find("historical-review");
        assertThat(driver.findElements(By.id("take-review"))).isEmpty();assertThat(driver.findElements(By.id("close-review"))).isEmpty();
        assertThat(driver.findElements(By.cssSelector("[aria-label='График платежей'] tbody tr"))).hasSize(12);driver.findElement(By.xpath("//summary[normalize-space()='Дополнительные материалы']")).click();driver.findElement(By.xpath("//summary[normalize-space()='Полный разговор']")).click();bodyContains("Источник: бизнес.");
        go("#/entrepreneur/"+demoApp+"?report="+demoReport);assertThat(attemptId()).isEqualTo(demoAttempt);find("confirmation-select");bodyContains("Исторические материалы: новые действия менеджера недоступны.");
    }

    @Test @Order(7) void managerConflictRetainsCommentAndReplayTakeDoesNotUndoClose()throws Exception {
        doReturn(new AnalysisResult(AnalysisHttpIntegrationTest.report(),new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null))).when(analysis).analyze(any());
        preparedConfirmation();String id=currentApp();changes("start-analysis");String op=reportId();
        go("#/manager/"+id+"/"+op);type("comment","Сохранить мой комментарий");
        String base="/api/manager/applications/"+id+"/reviews/"+op;
        assertThat(send("POST",base+"/take","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"NEW\",\"comment\":null}").statusCode()).isEqualTo(201);
        click("take-review");bodyContains("Состояние рассмотрения изменилось");bodyContains("Ваш несохранённый комментарий");
        assertThat(find("comment").getAttribute("value")).isEmpty();bodyContains("Сохранить мой комментарий");
        type("comment","Новое заключение после проверки");changes("close-review");bodyContains("Рассмотрение завершено");
        // A second review loses TAKE's response after commit, then closes externally before explicit replay.
        go("#/entrepreneur/"+id);changes("new-attempt");answer(DemoFactDialogueAdapter.ANSWER);confirmPreparedSummary();changes("start-analysis");op=reportId();base="/api/manager/applications/"+id+"/reviews/"+op;
        go("#/manager/"+id+"/"+op);loseNext(base+"/take");click("take-review");bodyContains("Повторить сохранённый запрос");
        assertThat(send("POST",base+"/close","{\"expectedDataVersion\":1,\"expectedReviewStatus\":\"IN_PROGRESS\",\"comment\":\"Закрыто извне\"}").statusCode()).isEqualTo(201);
        driver.navigate().refresh();ready();driver.findElement(By.cssSelector("[data-replay]")).click();bodyContains("Рассмотрение завершено");
        wait.until(d->d.findElements(By.cssSelector("[data-replay]")).isEmpty());
        assertThat(get(base).path("reviewStatus").asText()).isEqualTo("CLOSED");assertThat(get(base).path("actions")).hasSize(2);
    }

    @Test @Order(8) void fieldErrorsHtmlTextStorageFailureAndNarrowScreen()throws Exception {
        fillDemo();type("requestedAmount","1");click("create-application");bodyContains("Проверьте отмеченные поля");
        assertThat(find("requestedAmount-error").getText()).isEqualTo("Проверьте значение, допустимые границы и связанные свидетельства.");assertThat(find("businessName").getAttribute("value")).isEqualTo("Учебная пекарня");
        type("requestedAmount","600000.00");type("businessName","<img src=x onerror=alert(1)>");changes("create-application");
        bodyContains("<img src=x onerror=alert(1)>");assertThat(driver.findElements(By.cssSelector("#main img"))).isEmpty();
        driver.manage().window().setSize(new Dimension(390,844));
        assertThat((Boolean)driver.executeScript("return document.documentElement.scrollWidth<=innerWidth")).isTrue();
        screenshot("narrow-application");
        go("#/entrepreneur");fillDemo();
        int before=jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class);
        driver.executeScript("Storage.prototype.setItem=function(){throw new DOMException('Injected quota failure','QuotaExceededError')}");
        click("create-application");bodyContains("Отправка остановлена");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isEqualTo(before);
        driver.manage().window().setSize(new Dimension(1360,1000));
        driver.navigate().refresh();ready();type("applicationId","00000000-0000-0000-0000-000000000000");click("open-application");bodyContains("Заявка с этим ID не найдена.");
    }

    @Test @Order(9) void unknownModeBlocksAiAndDelayedGetCannotReplaceAnotherRoute()throws Exception {
        driver.executeScript("const original=fetch;window.fetch=(url,init)=>url==='/api/ui/config'?Promise.reject(new TypeError('config unavailable')):original(url,init);import('/js/app.js?config-check')");
        bodyContains("Режим неизвестен");
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE);go("#/entrepreneur/"+id);
        assertThat(find("start-attempt").isEnabled()).isFalse();
        driver.navigate().refresh();ready();
        String other=createByHttp(DemoFactDialogueAdapter.INCOMPLETE);
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const r=await original(url,init);if(url===arguments[0])await new Promise(resolve=>setTimeout(resolve,600));return r;}","/api/applications/"+id);
        driver.executeScript("location.hash=arguments[0]","#/entrepreneur/"+id);
        driver.executeScript("location.hash=arguments[0]","#/entrepreneur/"+other);
        wait.until(d->d.getCurrentUrl().contains(other));ready();
        driver.findElement(By.xpath("//summary[normalize-space()='О заявке']")).click();
        new WebDriverWait(driver,Duration.ofSeconds(3)).until(d->d.findElement(By.id("main")).getText().contains(other));
        Thread.sleep(800);
        assertThat(driver.getCurrentUrl()).contains(other);assertThat(driver.findElement(By.id("main")).getText()).contains(other);
    }

    @Test @Order(10) void runningReplayKeepsOperationLinkWithoutAutomaticPostRetries()throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        doAnswer(a->{entered.countDown();assertThat(release.await(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();return new DemoFactDialogueAdapter().process(a.getArgument(0));}).when(dialogue).process(any());
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE);String aid=JSON.readTree(send("POST","/api/applications/"+id+"/fact-attempts","{\"dataVersion\":1}").body()).path("attemptId").asText();go("#/entrepreneur/"+id+"?attempt="+aid);
        try {
            click("advance-attempt");assertThat(entered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            driver.navigate().refresh();ready();
            driver.findElement(By.cssSelector("[data-replay]")).click();
            wait.until(d->((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')")).contains("\"state\":\"running\""));
            var journal=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));
            JsonNode running=null;for(var c:journal)if(c.path("state").asText().equals("running"))running=c;
            assertThat(running).isNotNull();assertThat(running.path("location").asText()).isEqualTo("/api/applications/"+id+"/fact-attempts/"+aid);
            assertThat(running.path("operationId").asText()).isNotBlank();verify(dialogue,times(1)).process(any());
            release.countDown();
            ready();find("confirm-facts");
            assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid).path("operations")).hasSize(1);
            wait.until(d->d.findElements(By.cssSelector("[data-replay]")).isEmpty());
            verify(dialogue,times(1)).process(any());
        } finally {release.countDown();}
    }

    void openCorrection(){driver.findElement(By.linkText("Исправить финансовые сведения")).click();wait.until(d->!d.findElements(By.id("confirm-correction")).isEmpty());ready();}
    void previewCorrection(){click("preview-correction");wait.until(d->d.findElement(By.id("confirm-correction")).isEnabled());}
    void assertLinksSeparated(String first,String second){
        var a=driver.findElement(By.linkText(first)).getRect();var b=driver.findElement(By.linkText(second)).getRect();
        boolean otherRow=b.getY()>=a.getY()+a.getHeight();boolean gap=b.getX()>=a.getX()+a.getWidth()+8;
        assertThat(otherRow||gap).as("links '"+first+"' and '"+second+"' are visually separated").isTrue();
    }
    void narrowCapture(String name)throws Exception {
        for(int width:List.of(1360,390,320)){
            driver.manage().window().setSize(new Dimension(width,900));
            assertThat((Boolean)driver.executeScript("return document.documentElement.scrollWidth<=innerWidth")).as(name+" at "+width).isTrue();
            driver.executeScript("window.scrollTo(0,0)");
            screenshot(name+"-"+width);
            var detail=driver.findElements(By.cssSelector("[data-testid='application-form'],[data-testid='facts-form'],[data-analysis-status],#answer")).stream().filter(WebElement::isDisplayed).toList();
            if(detail.isEmpty()){var actions=driver.findElements(By.id("start-analysis")).stream().filter(WebElement::isDisplayed).toList();if(!actions.isEmpty())detail=List.of(actions.getFirst().findElement(By.xpath("ancestor::section[1]")));}
            if(!detail.isEmpty()){driver.executeScript("(arguments[0].id==='answer'?arguments[0].closest('form'):arguments[0]).scrollIntoView({block:'start'})",detail.getFirst());screenshot(name+"-"+width+"-detail");}
            if(!detail.isEmpty()&&detail.getFirst().getTagName().equals("form")){var submit=detail.getFirst().findElement(By.cssSelector("button[type='submit']"));driver.executeScript("arguments[0].scrollIntoView({block:'center'})",submit);screenshot(name+"-"+width+"-action");}
            if(name.equals("result-with-review")){var schedule=driver.findElement(By.cssSelector(".table-wrap"));driver.executeScript("arguments[0].scrollIntoView({block:'start'})",schedule);screenshot(name+"-"+width+"-schedule");}
        }
        driver.manage().window().setSize(new Dimension(1360,1000));
    }

    @Test @Order(11) void correctionPreviewNoopUnsupportedAndServerRestoration()throws Exception {
        preparedConfirmation();String id=currentApp(),aid=attemptId();changes("start-analysis");String op=reportId();
        openCorrection();assertThat(find("confirm-correction").isEnabled()).isFalse();previewCorrection();click("confirm-correction");bodyContains("Изменений финансовых сведений нет");
        type("monthlyRevenue-value","1500001.27");assertThat(find("confirm-correction").isEnabled()).isFalse();previewCorrection();bodyContains("нет подготовленного учебного анализа");
        narrowCapture("correction-unsupported");
        changes("confirm-correction");bodyContains("Обновлённые сведения подтверждены");
        assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid+"/confirmations").path("nodes")).hasSize(2);
        verify(analysis,times(1)).analyze(any());
        driver.executeScript("localStorage.clear();sessionStorage.clear()");go("#/entrepreneur/"+id);bodyContains("Исправления подтверждены. Нового успешного анализа ещё нет.");assertThat(find("start-analysis").isEnabled()).isFalse();
        narrowCapture("correction-confirmed-no-analysis");
        go("#/entrepreneur/"+id+"?report="+op);bodyContains("Исторические материалы: новые действия менеджера недоступны.");
        assertThat(driver.findElements(By.linkText("Исправить финансовые сведения"))).isEmpty();
    }

    @Test @Order(12) void staleCorrectionKeepsItsBaseAndDraftWithoutRebase()throws Exception {
        preparedConfirmation();String id=currentApp(),aid=attemptId();changes("start-analysis");openCorrection();
        String root=get("/api/applications/"+id+"/fact-attempts/"+aid).path("confirmationId").asText();
        type("monthlyRevenue-value","1500002");previewCorrection();
        String path="/api/applications/"+id+"/fact-attempts/"+aid+"/confirmations/"+root;
        ObjectNode facts=get(path).path("facts").deepCopy();((ObjectNode)facts.path("monthlyRevenue")).put("value",1500003);
        assertThat(send("POST",path+"/corrections",JSON.createObjectNode().put("expectedDataVersion",1).set("facts",facts).toString()).statusCode()).isEqualTo(201);
        changes("confirm-correction");bodyContains("Финансовые сведения заменены");
        assertThat(find("monthlyRevenue-value").getAttribute("value")).isEqualTo("1500002");
        assertThat(new Select(find("confirmation-select")).getFirstSelectedOption().getAttribute("value")).isEqualTo(root);
        assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid+"/confirmations").path("nodes")).hasSize(2);
        narrowCapture("correction-stale");
    }

    @Test @Order(13) void lostIntermediateCommandsCommitOnceAndRequireExplicitContinuation()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.INCOMPLETE),base="/api/applications/"+id;
        go("#/entrepreneur/"+id);loseNext(base+"/fact-attempts");click("start-attempt");bodyContains("Повторить сохранённый запрос");
        assertThat(get(base+"/fact-attempts")).hasSize(1);verifyNoInteractions(dialogue);
        driver.navigate().refresh();ready();verifyNoInteractions(dialogue);
        driver.findElement(By.cssSelector("[data-replay]")).click();find("advance-attempt");String aid=attemptId();
        assertThat(get(base+"/fact-attempts")).hasSize(1);verifyNoInteractions(dialogue);
        changes("advance-attempt");loseNext(base+"/fact-attempts/"+aid+"/answers");type("answer",DemoFactDialogueAdapter.ANSWER);click("save-answer");bodyContains("Повторить сохранённый запрос");
        var stored=get(base+"/fact-attempts/"+aid);assertThat(stored.path("completedRounds").asInt()).isEqualTo(1);assertThat(stored.path("processedRounds").asInt()).isZero();
        driver.navigate().refresh();ready();assertThat(get(base+"/fact-attempts/"+aid).path("processedRounds").asInt()).isZero();
        driver.findElement(By.cssSelector("[data-replay]")).click();find("advance-attempt");changes("advance-attempt");find("confirm-facts");
        assertThat(get(base+"/fact-attempts/"+aid).path("completedRounds").asInt()).isEqualTo(1);
    }

    /** TASK-034 fault injection: the select is replaced between lookup and read (test environment only). */
    @Test @Order(100) void attemptIdReadSurvivesSelectReplacementBetweenLookupAndRead()throws Exception {
        createDemo();start();
        var replace=(Runnable)()->driver.executeScript("const s=document.getElementById('attempt-select');const c=s.cloneNode(true);c.value=s.value;s.replaceWith(c)");
        var previousPath=find("attempt-select");String expected=new Select(previousPath).getFirstSelectedOption().getAttribute("value");
        assertThat(expected).isNotBlank();
        replace.run();
        assertThatThrownBy(()->new Select(previousPath).getFirstSelectedOption().getAttribute("value")).isInstanceOf(StaleElementReferenceException.class);
        afterAttemptSelectLookup=replace;
        assertThat(attemptId()).isEqualTo(expected);
        assertThat(afterAttemptSelectLookup).isNull();
    }

    @Test @Order(14) void localDraftsSurviveClosingTheirTabAndNoPostOnReturn()throws Exception {
        fillDemo();type("businessName","Черновик после закрытия вкладки");
        String previous=driver.getWindowHandle();driver.switchTo().newWindow(WindowType.TAB);driver.get(origin+"/");ready();driver.switchTo().window(previous);driver.close();driver.switchTo().window(driver.getWindowHandles().iterator().next());ready();
        assertThat(find("businessName").getAttribute("value")).isEqualTo("Черновик после закрытия вкладки");verifyNoInteractions(dialogue,analysis);
        fillDemo();changes("create-application");type("answer","Неотправленный ответ <script>draft</script>");String hash=driver.getCurrentUrl();
        driver.navigate().refresh();ready();assertThat(find("answer").getAttribute("value")).isEqualTo("Неотправленный ответ <script>draft</script>");
        assertThat(get("/api/applications/"+currentApp()+"/fact-attempts/"+attemptId()).path("completedRounds").asInt()).isZero();
        narrowCapture("question-with-draft");answer(DemoFactDialogueAdapter.ANSWER);type("monthlyRevenue-value","1500004.27");driver.navigate().refresh();ready();
        assertThat(find("monthlyRevenue-value").getAttribute("value")).isEqualTo("1500004.27");narrowCapture("initial-fact-draft");
    }

    @Test @Order(15) void ambiguousContextAndLateReadOfSameApplicationPreserveSelection()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE),base="/api/applications/"+id;
        String first=JSON.readTree(send("POST",base+"/fact-attempts","{\"dataVersion\":1}").body()).path("attemptId").asText();
        String second=JSON.readTree(send("POST",base+"/fact-attempts","{\"dataVersion\":1}").body()).path("attemptId").asText();
        go("#/entrepreneur/"+id);assertThat(new Select(find("attempt-select")).getFirstSelectedOption().getAttribute("value")).isEmpty();bodyContains("несколько независимых контекстов");
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const response=await original(url,init);if(url===arguments[0])await new Promise(r=>setTimeout(r,700));return response;}",base);
        driver.executeScript("location.hash=arguments[0]","#/entrepreneur/"+id+"?attempt="+first);
        driver.executeScript("location.hash=arguments[0]","#/entrepreneur/"+id+"?attempt="+second);ready();Thread.sleep(900);
        assertThat(new Select(find("attempt-select")).getFirstSelectedOption().getAttribute("value")).isEqualTo(second);assertThat(driver.getCurrentUrl()).contains(second).doesNotContain(first);
    }

    @Test @Order(16) void resultAndErrorLayoutsAndAiTextAreSafe()throws Exception {
        find("businessName").click();find("businessName").sendKeys(Keys.TAB);assertThat(driver.switchTo().activeElement().getAttribute("id")).isEqualTo("industry");
        narrowCapture("new-application");fillDemo();type("requestedAmount","1");click("create-application");bodyContains("Проверьте отмеченные поля");assertThat(driver.switchTo().activeElement().getAttribute("id")).isEqualTo("requestedAmount");narrowCapture("application-field-error");
        type("requestedAmount","600000.00");changes("create-application");answer(DemoFactDialogueAdapter.ANSWER);confirmPreparedSummary();
        var r=AnalysisHttpIntegrationTest.report();String hostile="<img src=x onerror=alert(1)> <script>window.injected=true</script>";
        doReturn(new AnalysisResult(new AnalysisReport(r.verdict(),hostile,r.rationale(),r.positiveFactors(),r.riskFactors(),r.contradictions(),r.missingInformation(),r.stopFactors(),r.limitations()),new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null))).when(analysis).analyze(any());
        changes("start-analysis");bodyContains(hostile);assertThat(driver.findElements(By.cssSelector("#main img,#main script"))).isEmpty();assertThat(driver.executeScript("return window.injected===true")).isEqualTo(false);
        narrowCapture("result-with-review");
        assertThat(driver.findElements(By.id("start-analysis"))).isEmpty();verify(analysis,times(1)).analyze(any());
    }

    @Test @Order(17) void lateSuccessfulEditPreservesNewlyTypedDraft()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE);go("#/entrepreneur/"+id);editDetails();type("industry","Отправленная правка");
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const response=await original(url,init);if(init?.method==='PUT'){window.editCommitted=true;await new Promise(r=>setTimeout(r,1800));}return response;}");
        var old=find("save-application");old.click();wait.until(d->Boolean.TRUE.equals(driver.executeScript("return window.editCommitted===true")));type("industry","Новый ввод после отправки");
        wait.until(ExpectedConditions.stalenessOf(old));ready();editDetails();assertThat(find("industry").getAttribute("value")).isEqualTo("Новый ввод после отправки");
        assertThat(get("/api/applications/"+id).path("industry").asText()).isEqualTo("Отправленная правка");verifyNoInteractions(dialogue,analysis);
        bodyContains("Форма основана на версии 1");
    }

    @Test @Order(18) void latePreviewDoesNotValidateChangedAndRestoredInput()throws Exception {
        preparedConfirmation();changes("start-analysis");openCorrection();openFact("monthlyRevenue-value");
        driver.executeScript("const original=fetch;window.fetch=async(url,init)=>{const response=await original(url,init);if(url.endsWith('/preview')){window.previewReturned=true;await new Promise(r=>setTimeout(r,1400));}return response;}");
        click("preview-correction");wait.until(d->Boolean.TRUE.equals(driver.executeScript("return window.previewReturned===true")));
        type("monthlyRevenue-value","1500001");type("monthlyRevenue-value","1500000");wait.until(d->d.findElement(By.id("preview-correction")).isEnabled());
        assertThat(find("confirm-correction").isEnabled()).isFalse();previewCorrection();assertThat(find("confirm-correction").isEnabled()).isTrue();
    }

    @Test @Order(19) void openByIdDoesNotRequireWritableLocalHistory()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE);type("applicationId",id);
        driver.executeScript("Storage.prototype.setItem=function(){throw new DOMException('Injected quota failure','QuotaExceededError')}");
        changes("open-application");assertThat(currentApp()).isEqualTo(id);find("start-attempt");verifyNoInteractions(dialogue,analysis);
        find("businessName");bodyContains("ID "+id);
    }

    @Test @Order(20) void unsupportedDemoAnswersHaveExplicitRestartAndKeepOriginals()throws Exception {
        for(String bad:List.of("бизнес","Не знаю.")){
            go("#/entrepreneur");namedButton("Быстрый пример: пекарня").click();namedAction("Продолжить с помощником");
            String id=currentApp(),aid=attemptId();
            if(bad.equals("Не знаю.")){namedButton("Не знаю").click();assertThat(find("answer").getAttribute("value")).isEqualTo(bad);}
            else type("answer",bad);
            assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid).path("completedRounds").asInt()).isZero();
            if(bad.equals("бизнес"))loseNext("/api/applications/"+id+"/fact-attempts/"+aid+"/advance");
            namedAction("Отправить ответ");bodyContains("Это ограничение DEMO");
            assertThat(driver.findElements(By.id("advance-attempt"))).isEmpty();
            assertThat(driver.findElement(By.tagName("body")).getText()).doesNotContainPattern("\\bnull\\b|undefined");
            if(bad.equals("бизнес")){
                assertThat(find("restart-demo").isEnabled()).isFalse();
                driver.findElement(By.cssSelector("[data-replay]")).click();wait.until(d->d.findElements(By.cssSelector("[data-replay]")).isEmpty());settled();
            }
            narrowCapture("fix1-blocked-"+(bad.equals("бизнес")?"business":"unknown"));
            namedAction("Начать уточнение заново");namedButton("Подставить учебный ответ").click();
            var old=get("/api/applications/"+id+"/fact-attempts/"+aid);
            assertThat(old.path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(bad);
            assertThat(old.path("processedRounds").asInt()).isZero();assertThat(get("/api/applications/"+id+"/fact-attempts")).hasSize(2);
            assertThat(attemptId()).isNotEqualTo(aid);assertThat(currentApp()).isEqualTo(id);
        }
    }

    @Test @Order(21) void unsupportedUnanalyzedConfirmationOffersCorrectionAndNeverReserves()throws Exception {
        createDemo();answer(DemoFactDialogueAdapter.ANSWER);type("monthlyRevenue-value","900001");changes("confirm-facts");
        String id=currentApp(),aid=attemptId();String cid=get("/api/applications/"+id+"/fact-attempts/"+aid+"/confirmations").path("currentConfirmationId").asText();
        bodyContains("Для этих сведений нет подготовленного учебного анализа");assertThat(find("start-analysis").isEnabled()).isFalse();
        int count=jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class);
        var rejected=send("POST","/api/applications/"+id+"/analyses","{\"expectedDataVersion\":1,\"confirmationId\":\""+cid+"\",\"expectedProductVersion\":\"working-capital-demo-v1\"}");
        assertThat(rejected.statusCode()).isEqualTo(409);assertThat(JSON.readTree(rejected.body()).path("code").asText()).isEqualTo("DEMO_UNSUPPORTED_INPUT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions",Integer.class)).isEqualTo(count);
        namedLink("Исправить финансовые сведения");assertThat(currentApp()).isEqualTo(id);openFact("monthlyRevenue-value");assertThat(find("monthlyRevenue-value").getAttribute("value")).isEqualTo("900001");
        assertThat(get("/api/applications/"+id+"/fact-attempts")).hasSize(1);verify(analysis,never()).analyze(any());
    }

    @Test @Order(22) void roleRoundTripPreservesSelectedApplicationAndSeparateDrafts()throws Exception {
        preparedConfirmation();changes("start-analysis");String hash=driver.getCurrentUrl(),id=currentApp(),op=reportId();editDetails();type("industry","Несохранённая отрасль предпринимателя");
        driver.findElement(By.linkText("Менеджер")).click();settled();
        driver.findElement(By.cssSelector("[data-review='"+op+"'] a")).click();settled();type("comment","Неотправленный комментарий менеджера");String managerHash=driver.getCurrentUrl();
        driver.findElement(By.linkText("Предприниматель")).click();settled();assertThat(driver.getCurrentUrl()).isEqualTo(hash);assertThat(currentApp()).isEqualTo(id);
        editDetails();assertThat(find("industry").getAttribute("value")).isEqualTo("Несохранённая отрасль предпринимателя");
        driver.findElement(By.linkText("Менеджер")).click();settled();assertThat(driver.getCurrentUrl()).isEqualTo(managerHash);assertThat(find("comment").getAttribute("value")).isEqualTo("Неотправленный комментарий менеджера");
        assertThat(get("/api/manager/applications/"+id+"/reviews/"+op).path("actions")).isEmpty();verify(analysis,times(1)).analyze(any());
    }

    @Test @Order(23) void previousBuildV2DraftAndV1UnknownCreateReplayWithoutClearingStorage()throws Exception {
        String exact=applicationBody(DemoFactDialogueAdapter.INCOMPLETE).toString(),key=UUID.randomUUID().toString();
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/applications")).header("Content-Type","application/json").header("Idempotency-Key",key).POST(HttpRequest.BodyPublishers.ofString(exact)).build();
        var committed=HttpClient.newHttpClient().send(request,HttpResponse.BodyHandlers.ofString());assertThat(committed.statusCode()).isEqualTo(201);String id=JSON.readTree(committed.body()).path("id").asText();
        ObjectNode draft=JSON.createObjectNode();var fields=JSON.readTree(exact);fields.fields().forEachRemaining(e->draft.put(e.getKey(),e.getValue().asText()));draft.putNull("expectedDataVersion");String oldDraft=draft.toString();
        var command=JSON.createObjectNode().put("method","POST").put("url","/api/applications").put("body",exact).put("key",key).put("state","pending").put("createdAt","2026-11-16T07:00:00Z");
        command.putObject("context").put("kind","create").put("slot","new").put("draft","new").put("draftSnapshot",oldDraft).put("label","Создание заявки");String journal=JSON.createArrayNode().add(command).toString();
        driver.executeScript("localStorage.setItem('bla.draft.v2.new',arguments[0]);localStorage.setItem('bla.commands.v1',arguments[1]);localStorage.setItem('bla.history.v1',arguments[2])",oldDraft,journal,JSON.createArrayNode().add(id).toString());
        driver.navigate().refresh();settled();assertThat(find("businessName").getAttribute("value")).isEqualTo(draft.path("businessName").asText());
        assertThat(driver.executeScript("return localStorage.getItem('bla.commands.v1')")).isEqualTo(journal);
        int count=jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class);type("businessName","Новый ввод поверх старого черновика");namedButton("Продолжить с помощником").click();bodyContains("неизвестный результат");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isEqualTo(count);
        driver.findElement(By.cssSelector("[data-replay]")).click();wait.until(d->d.getCurrentUrl().contains(id));settled();
        assertThat(currentApp()).isEqualTo(id);assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isEqualTo(count);
        var saved=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')")).get(0);assertThat(saved.path("key").asText()).isEqualTo(key);assertThat(saved.path("body").asText()).isEqualTo(exact);
        assertThat(JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.draft.v2.new')")).path("businessName").asText()).isEqualTo("Новый ввод поверх старого черновика");
        assertThat(get("/api/applications/"+id+"/fact-attempts")).isEmpty();
        String aid=JSON.readTree(send("POST","/api/applications/"+id+"/fact-attempts","{\"dataVersion\":1}").body()).path("attemptId").asText();send("POST","/api/applications/"+id+"/fact-attempts/"+aid+"/advance","{\"expectedDataVersion\":1}");
        String answerKey="bla.draft.v2.answer."+id+".1."+aid+".1",oldAnswer="{\"answer\":\"Неотправленный ответ предыдущей сборки\"}";
        driver.executeScript("localStorage.setItem(arguments[0],arguments[1])",answerKey,oldAnswer);go("#/entrepreneur/"+id+"?attempt="+aid);
        assertThat(find("answer").getAttribute("value")).isEqualTo("Неотправленный ответ предыдущей сборки");assertThat(driver.executeScript("return localStorage.getItem(arguments[0])",answerKey)).isEqualTo(oldAnswer);
        assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid).path("completedRounds").asInt()).isZero();
    }

    @Test @Order(24) void failedAnalysisRetryIsVisibleWithoutExpandingDetailsAndUsesNewKey()throws Exception {
        // This visibility path deliberately never uses ready(), find(), changes()
        // or another helper that opens details or presses the review link.
        driver.get(origin+"/");settled();namedButton("Быстрый пример: пекарня").click();namedAction("Продолжить с помощником");
        namedButton("Подставить учебный ответ").click();namedAction("Отправить ответ");namedLink("Проверить сведения");namedAction("Подтвердить сведения");
        doThrow(new ExtractionException(ExtractionException.Kind.INVALID_RESPONSE,new ExtractionMetadata(null,"v1","v1",Duration.ZERO,0,null,null))).when(analysis).analyze(any());
        namedAction("Получить предварительный результат");
        assertThat(driver.findElement(By.cssSelector("[data-analysis-status]")).getAttribute("data-analysis-status")).isEqualTo("FAILED");
        var retry=driver.findElement(By.xpath("//button[normalize-space()='Повторить предварительный анализ']"));
        assertThat(retry.isDisplayed()).isTrue();assertThat(retry.isEnabled()).isTrue();
        assertThat(driver.executeScript("for(let p=arguments[0].parentElement;p;p=p.parentElement)if(p.tagName==='DETAILS'&&!p.open)return false;return true",retry)).isEqualTo(true);
        String id=currentApp(),failed=(String)driver.executeScript("return new URLSearchParams(location.hash.split('?')[1]).get('report')");
        var oldJournal=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));JsonNode oldCommand=null;for(var c:oldJournal)if(c.path("context").path("kind").asText().equals("analysis"))oldCommand=c;
        assertThat(oldCommand).isNotNull();assertThat(oldCommand.path("state").asText()).isEqualTo("done");
        for(int width:List.of(1360,390)){
            driver.manage().window().setSize(new Dimension(width,900));driver.executeScript("arguments[0].closest('section').scrollIntoView({block:'start'})",retry);
            assertThat((Boolean)driver.executeScript("return document.documentElement.scrollWidth<=innerWidth")).isTrue();screenshot("fix2-failed-visible-action-"+width);
        }
        driver.manage().window().setSize(new Dimension(1360,1000));doCallRealMethod().when(analysis).analyze(any());namedAction("Повторить предварительный анализ");
        String succeeded=(String)driver.executeScript("return new URLSearchParams(location.hash.split('?')[1]).get('report')");assertThat(succeeded).isNotEqualTo(failed);
        assertThat(get("/api/applications/"+id+"/analyses/"+failed).path("status").asText()).isEqualTo("FAILED");assertThat(get("/api/applications/"+id+"/analyses/"+succeeded).path("status").asText()).isEqualTo("SUCCEEDED");
        var commands=JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.commands.v1')"));JsonNode newCommand=null;for(var c:commands)if(c.path("context").path("kind").asText().equals("analysis"))newCommand=c;
        assertThat(newCommand.path("key").asText()).isNotEqualTo(oldCommand.path("key").asText());assertThat(newCommand.path("body")).isEqualTo(oldCommand.path("body"));verify(analysis,times(2)).analyze(any());
    }

    ObjectNode baseFormDraft(String businessName,String expectedVersion)throws Exception {
        ObjectNode result=JSON.createObjectNode();applicationBody(DemoFactDialogueAdapter.INCOMPLETE).fields().forEachRemaining(e->result.put(e.getKey(),e.getValue().asText()));
        result.put("businessName",businessName);if(expectedVersion==null)result.putNull("expectedDataVersion");else result.put("expectedDataVersion",expectedVersion);return result;
    }
    @Test @Order(25) void malformedRoleContextKeepsViewDraftAndUnresolvedRecovery()throws Exception {
        String key=UUID.randomUUID().toString(),exact=applicationBody(DemoFactDialogueAdapter.INCOMPLETE).toString();
        var command=JSON.createObjectNode().put("method","POST").put("url","/api/applications").put("key",key).put("body",exact).put("state","pending").put("createdAt","2026-11-16T07:00:00Z");
        command.putObject("context").put("kind","create").put("slot","new").put("label","Неизвестное создание заявки");String journal=JSON.createArrayNode().add(command).toString(),draft=baseFormDraft("Сохранённый новый ввод",null).toString();
        driver.executeScript("localStorage.setItem('bla.commands.v1',arguments[0]);localStorage.setItem('bla.draft.v2.new',arguments[1])",journal,draft);
        int count=jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class);
        for(String invalid:List.of("\"bad\"","42","true","false","null","[]","{\"entrepreneur\":42,\"manager\":{}}","{\"entrepreneur\":\"javascript:alert(1)\",\"manager\":\"#/entrepreneur/wrong-role\"}")){
            driver.executeScript("localStorage.setItem('bla.draft.v2.navigation.roles',arguments[0])",invalid);driver.navigate().refresh();settled();
            assertThat(driver.findElement(By.cssSelector("#main h1")).getText()).isEqualTo("Заявка на развитие бизнеса");
            assertThat(driver.findElement(By.cssSelector("[data-replay='"+key+"']")).isDisplayed()).isTrue();
            assertThat(driver.findElement(By.name("businessName")).getAttribute("value")).isEqualTo("Сохранённый новый ввод");
            assertThat(driver.executeScript("return localStorage.getItem('bla.commands.v1')")).isEqualTo(journal);assertThat(driver.executeScript("return localStorage.getItem('bla.draft.v2.new')")).isEqualTo(draft);
            assertThat(driver.findElement(By.id("entrepreneur-role")).getDomAttribute("href")).startsWith("#/entrepreneur");assertThat(driver.findElement(By.id("manager-role")).getDomAttribute("href")).startsWith("#/manager");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_drafts",Integer.class)).isEqualTo(count);verifyNoInteractions(dialogue,analysis);
    }

    @Test @Order(26) void publishedBaseNewDraftPriorityAndStorageFailureAreSafe()throws Exception {
        String old=baseFormDraft("Черновик опубликованного BASE",null).toString();
        driver.executeScript("sessionStorage.setItem('bla.draft.new',arguments[0])",old);driver.navigate().refresh();settled();
        assertThat(driver.findElement(By.name("businessName")).getAttribute("value")).isEqualTo("Черновик опубликованного BASE");assertThat(driver.executeScript("return sessionStorage.getItem('bla.draft.new')")).isEqualTo(old);
        assertThat(JSON.readTree((String)driver.executeScript("return localStorage.getItem('bla.draft.v2.new')"))).isEqualTo(JSON.readTree(old));
        String newer=baseFormDraft("Приоритет нового черновика",null).toString();driver.executeScript("localStorage.setItem('bla.draft.v2.new',arguments[0])",newer);driver.navigate().refresh();settled();
        assertThat(driver.findElement(By.name("businessName")).getAttribute("value")).isEqualTo("Приоритет нового черновика");
        // Removing only this isolated test fixture exercises the absent-new case;
        // user storage and the retained BASE source are never cleared.
        driver.executeScript("localStorage.removeItem('bla.draft.v2.new');Storage.prototype.setItem=function(){throw new DOMException('Injected quota failure','QuotaExceededError')};dispatchEvent(new HashChangeEvent('hashchange'))");
        wait.until(d->d.findElement(By.id("main")).getAttribute("aria-busy")==null&&d.findElement(By.name("businessName")).getAttribute("value").equals("Черновик опубликованного BASE"));
        assertThat(driver.executeScript("return localStorage.getItem('bla.draft.v2.new')")).isNull();assertThat(driver.executeScript("return sessionStorage.getItem('bla.draft.new')")).isEqualTo(old);
        assertThat(driver.findElements(By.cssSelector("#notice .success"))).isEmpty();verifyNoInteractions(dialogue,analysis);
        // A successful explicit submit clears only the new copy. Returning home
        // must not resurrect the retained BASE source from the same open tab.
        driver.navigate().refresh();settled();namedAction("Продолжить с помощником");go("#/entrepreneur");
        assertThat(driver.findElement(By.name("businessName")).getAttribute("value")).isEmpty();
        assertThat(driver.executeScript("return localStorage.getItem('bla.draft.v2.new')")).isEqualTo("null");
        assertThat(driver.executeScript("return sessionStorage.getItem('bla.draft.new')")).isEqualTo(old);
    }

    @Test @Order(27) void publishedBaseEditAnswerAndFactsDraftScopesAreRecovered()throws Exception {
        String id=createByHttp(DemoFactDialogueAdapter.COMPLETE),oldEdit=baseFormDraft("Старое название из BASE","1").toString();
        driver.executeScript("sessionStorage.setItem(arguments[0],arguments[1])","bla.draft.application."+id,oldEdit);go("#/entrepreneur/"+id);editDetails();
        assertThat(find("businessName").getAttribute("value")).isEqualTo("Старое название из BASE");
        ObjectNode newer=baseFormDraft("Новый черновик поверх BASE","1");driver.executeScript("localStorage.setItem(arguments[0],arguments[1])","bla.draft.v2.application."+id+".1",newer.toString());
        var update=applicationBody(DemoFactDialogueAdapter.COMPLETE).put("expectedDataVersion",1).put("industry","Новая версия на сервере");assertThat(send("PUT","/api/applications/"+id,update.toString()).statusCode()).isEqualTo(200);
        driver.navigate().refresh();ready();editDetails();assertThat(find("businessName").getAttribute("value")).isEqualTo("Новый черновик поверх BASE");bodyContains("Форма основана на версии 1");
        assertThat(driver.executeScript("return sessionStorage.getItem(arguments[0])","bla.draft.application."+id)).isEqualTo(oldEdit);
        String aid=JSON.readTree(send("POST","/api/applications/"+id+"/fact-attempts","{\"dataVersion\":2}").body()).path("attemptId").asText();
        var summary=JSON.readTree(send("POST","/api/applications/"+id+"/fact-attempts/"+aid+"/advance","{\"expectedDataVersion\":2}").body());ObjectNode oldFacts=JSON.createObjectNode();
        summary.path("facts").fields().forEachRemaining(e->{var f=e.getValue();var d=oldFacts.putObject(e.getKey()).put("state",f.path("state").asText()).put("value",f.path("value").isNull()?"":f.path("value").asText()).put("conflictDescription",f.path("conflictDescription").isNull()?"":f.path("conflictDescription").asText());if(e.getKey().equals("repaymentSource"))d.putNull("period");else d.put("period",f.path("period").isNull()?"MONTH":f.path("period").asText());var selected=d.putArray("selected");for(int i=0;i<f.path("candidates").size();i++)selected.add(i);});
        ((ObjectNode)oldFacts.path("monthlyRevenue")).put("value","900000.27");String oldFactsText=oldFacts.toString();driver.executeScript("sessionStorage.setItem(arguments[0],arguments[1])","bla.draft.facts."+aid,oldFactsText);go("#/entrepreneur/"+id+"?attempt="+aid);
        assertThat(find("monthlyRevenue-value").getAttribute("value")).isEqualTo("900000.27");assertThat(driver.executeScript("return sessionStorage.getItem(arguments[0])","bla.draft.facts."+aid)).isEqualTo(oldFactsText);
        assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid).path("facts").path("monthlyRevenue").path("value").decimalValue()).isEqualByComparingTo("900000");
        String answerApp=createByHttp(DemoFactDialogueAdapter.INCOMPLETE),answerAttempt=JSON.readTree(send("POST","/api/applications/"+answerApp+"/fact-attempts","{\"dataVersion\":1}").body()).path("attemptId").asText();send("POST","/api/applications/"+answerApp+"/fact-attempts/"+answerAttempt+"/advance","{\"expectedDataVersion\":1}");
        String oldAnswer="{\"answer\":\"Ответ из опубликованной вкладки\"}",oldKey="bla.draft.answer."+answerAttempt+".1";driver.executeScript("sessionStorage.setItem(arguments[0],arguments[1]);sessionStorage.setItem(arguments[2],'{\"answer\":\"Другой раунд\"}')",oldKey,oldAnswer,"bla.draft.answer."+answerAttempt+".2");go("#/entrepreneur/"+answerApp+"?attempt="+answerAttempt);
        assertThat(find("answer").getAttribute("value")).isEqualTo("Ответ из опубликованной вкладки");assertThat(driver.executeScript("return sessionStorage.getItem(arguments[0])",oldKey)).isEqualTo(oldAnswer);assertThat(driver.executeScript("return localStorage.getItem(arguments[0])","bla.draft.v2.answer."+answerApp+".1."+answerAttempt+".2")).isNull();
        assertThat(get("/api/applications/"+answerApp+"/fact-attempts/"+answerAttempt).path("completedRounds").asInt()).isZero();
    }

    // ---- TASK-023: guided workshop story. Every step below uses visible controls; nothing is prepared through API/SQL. ----
    int rowCount(String table){return jdbc.queryForObject("SELECT count(*) FROM "+table,Integer.class);}
    String hashParam(String name){return (String)driver.executeScript("return new URLSearchParams(location.hash.split('?')[1]||'').get(arguments[0])",name);}
    String commandJournal(){Object value=driver.executeScript("return localStorage.getItem('bla.commands.v1')");return value==null?"":value.toString();}
    String fieldValue(String name){return driver.findElement(By.cssSelector("textarea[name='"+name+"'],input[name='"+name+"'],select[name='"+name+"']")).getAttribute("value");}
    void fillExample(String button){namedButton(button).click();}
    /** Visible path up to the first saved result: example, question, «Не знаю», check, confirm, separate analysis. */
    void workshopToFirstResult()throws Exception {
        driver.get(origin+"/#/entrepreneur");settled();
        fillExample("Полный пример: мастерская");
        namedAction("Продолжить с помощником");bodyContains("действующие кредиты или другие регулярные платежи по обязательствам");
        assertThat(driver.findElement(By.id("workshop-help")).isDisplayed()).isTrue();
        namedButton("Не знаю").click();assertThat(driver.findElement(By.cssSelector("textarea[name='answer']")).getAttribute("value")).isEqualTo("Не знаю.");
        namedAction("Отправить ответ");
        namedLink("Проверить сведения");
        var payments=driver.findElement(By.cssSelector("[data-fact='existingObligationPayments']"));
        assertThat(payments.getText()).contains("Неизвестно").contains("Значение не указано").doesNotContain("0 RUB");
        namedAction("Подтвердить сведения");
        namedAction("Получить предварительный результат");
        wait.until(d->!d.findElements(By.cssSelector("[data-verdict]")).isEmpty());
    }

    @Test @Order(34) void workshopMainPathThroughVisibleActionsFromUnknownToManagerConclusion()throws Exception {
        driver.get(origin+"/");settled();
        assertThat(driver.findElements(By.id("fill-demo")).getFirst().isDisplayed()).isTrue();assertThat(driver.findElement(By.id("fill-demo-workshop")).isDisplayed()).isTrue();
        int drafts=rowCount("application_drafts"),attempts=rowCount("fact_attempts"),answers=rowCount("fact_answers"),analyses=rowCount("ai_extractions");
        fillExample("Полный пример: мастерская");
        assertThat(fieldValue("businessName")).isEqualTo("Учебная мастерская");assertThat(fieldValue("industry")).isEqualTo("Ремонт бытовой техники");
        assertThat(fieldValue("loanPurpose")).isEqualTo("Закупка запчастей и расходных материалов");assertThat(fieldValue("businessDescription")).contains("Есть действующий кредит.");
        assertThat(rowCount("application_drafts")).isEqualTo(drafts);assertThat(commandJournal()).isEmpty(); // filling creates nothing and sends nothing
        narrowCapture("task023-workshop-form");
        namedAction("Продолжить с помощником");bodyContains("действующие кредиты или другие регулярные платежи по обязательствам");
        String id=currentApp();
        assertThat(rowCount("application_drafts")).isEqualTo(drafts+1);assertThat(rowCount("fact_attempts")).isEqualTo(attempts+1);
        narrowCapture("task023-workshop-question");
        namedButton("Не знаю").click();assertThat(rowCount("fact_answers")).isEqualTo(answers); // filling does not send
        namedAction("Отправить ответ");
        assertThat(jdbc.queryForObject("SELECT original_answer FROM fact_answers WHERE application_id=?::uuid",String.class,id)).isEqualTo("Не знаю.");
        namedLink("Проверить сведения");
        var payments=driver.findElement(By.cssSelector("[data-fact='existingObligationPayments']"));
        assertThat(payments.getText()).contains("Неизвестно").contains("Значение не указано").doesNotContain("0 RUB");
        narrowCapture("task023-workshop-check");
        for(int width:List.of(1360,390,320)){ // the UNKNOWN card itself, visible at every width
            driver.manage().window().setSize(new Dimension(width,900));
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})",payments);
            assertThat(payments.isDisplayed()).isTrue();
            screenshot("task023-workshop-unknown-card-"+width);
        }
        driver.manage().window().setSize(new Dimension(1360,1000));
        namedAction("Подтвердить сведения");verify(analysis,never()).analyze(any());
        assertThat(rowCount("ai_extractions")).isEqualTo(analyses+2); // question + summary only: confirmation starts no analysis
        namedAction("Получить предварительный результат");
        wait.until(d->!d.findElements(By.cssSelector("[data-verdict]")).isEmpty());
        assertThat(driver.findElement(By.cssSelector("[data-verdict]")).getAttribute("data-verdict")).isEqualTo("INSUFFICIENT_INFORMATION");
        bodyContains("Размер платежа");assertThat(driver.findElement(By.id("workshop-correct-help")).isDisplayed()).isTrue();
        String firstReport=hashParam("report");
        narrowCapture("task023-workshop-first-result");
        // the manager may already review this first result; the guided path corrects first
        namedLink("Указать размер платежа");
        namedButton("Подставить 50000 RUB в месяц").click();
        assertThat(fieldValue("existingObligationPayments-value")).isEqualTo("50000");assertThat(fieldValue("existingObligationPayments-state")).isEqualTo("KNOWN");assertThat(fieldValue("existingObligationPayments-period")).isEqualTo("MONTH");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE application_id=?::uuid",Integer.class,id)).isEqualTo(1);
        narrowCapture("task023-workshop-correction");
        previewCorrection();bodyContains("Сведения проверены");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE application_id=?::uuid",Integer.class,id)).isEqualTo(1);
        namedAction("Подтвердить исправления");bodyContains("Обновлённые сведения подтверждены");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fact_confirmations WHERE application_id=?::uuid",Integer.class,id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_extractions WHERE application_id=?::uuid AND purpose='CREDIT_ANALYSIS'",Integer.class,id)).isEqualTo(1); // the correction itself starts no analysis
        // old manager actions are blocked right after the correction, before any new analysis exists
        go("#/manager/"+id+"/"+firstReport);bodyContains("Прежние материалы");assertThat(driver.findElements(By.id("take-review"))).isEmpty();assertThat(driver.findElements(By.id("close-review"))).isEmpty();
        narrowCapture("task023-workshop-old-review-blocked");
        driver.findElement(By.linkText("Предприниматель")).click();settled();
        bodyContains("Исправления подтверждены");
        namedAction("Получить предварительный результат");
        wait.until(d->d.findElements(By.cssSelector("[data-verdict]")).stream().anyMatch(e->e.getAttribute("data-verdict").equals("RECOMMEND_FOR_REVIEW")));
        bodyContains("50000 RUB в месяц");assertThat(driver.findElement(By.id("workshop-manager-help")).isDisplayed()).isTrue();
        String secondReport=hashParam("report");assertThat(secondReport).isNotEqualTo(firstReport);String entrepreneurSecond=driver.getCurrentUrl();
        narrowCapture("task023-workshop-second-result");
        // the manager role returns to its last screen (the blocked old review); the list is one visible step away
        driver.findElement(By.linkText("Менеджер")).click();settled();bodyContains("Прежние материалы");
        wait.until(d->!d.findElements(By.linkText("Открыть обновлённые материалы")).isEmpty());
        for(int width:List.of(1360,390,320)){ // FIX-2: related-material links are separated
            driver.manage().window().setSize(new Dimension(width,900));
            assertLinksSeparated("Открыть обновлённые материалы","К списку материалов");
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})",driver.findElement(By.linkText("К списку материалов")));
            screenshot("task023-fix2-manager-links-"+width);
        }
        driver.manage().window().setSize(new Dimension(1360,1000));
        namedLink("← К списку");
        wait.until(d->!d.findElements(By.cssSelector("[data-review='"+secondReport+"'] a")).isEmpty());
        driver.findElement(By.cssSelector("[data-review='"+secondReport+"'] a")).click();settled();
        bodyContains("Подтверждённые сведения предпринимателя");
        driver.findElement(By.name("comment")).sendKeys("Платёж 50000 RUB в месяц учтён, материалы рассмотрены.");
        narrowCapture("task023-workshop-manager");
        namedAction("Завершить рассмотрение");bodyContains("Платёж 50000 RUB в месяц учтён");
        driver.findElement(By.linkText("Предприниматель")).click();settled();
        assertThat(driver.getCurrentUrl()).isEqualTo(entrepreneurSecond);
        namedAction("Обновить статус рассмотрения");bodyContains("Комментарий при завершении рассмотрения");bodyContains("Платёж 50000 RUB в месяц учтён, материалы рассмотрены.");
        narrowCapture("task023-workshop-employer-conclusion");
        assertThat(driver.findElements(By.id("workshop-manager-help"))).isEmpty(); // FIX-2: the hint ends with the review
        assertThat(driver.findElements(By.linkText("Исправить финансовые сведения"))).hasSize(1);
        for(int width:List.of(1360,390,320)){
            driver.manage().window().setSize(new Dimension(width,900));
            assertLinksSeparated("Исправить финансовые сведения","Материалы менеджера");
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})",driver.findElement(By.linkText("Материалы менеджера")));
            screenshot("task023-fix2-employer-links-"+width);
        }
        driver.manage().window().setSize(new Dimension(1360,1000));
        var conclusion=driver.findElement(By.xpath("//*[contains(text(),'Комментарий при завершении рассмотрения')]"));
        for(int width:List.of(1360,390,320)){ // the manager's closing comment itself, visible at every width
            driver.manage().window().setSize(new Dimension(width,900));
            driver.executeScript("arguments[0].scrollIntoView({block:'start'})",conclusion);
            assertThat(conclusion.isDisplayed()).isTrue();
            assertThat((Boolean)driver.executeScript("return document.documentElement.scrollWidth<=innerWidth")).isTrue();
            screenshot("task023-workshop-manager-comment-"+width);
        }
        driver.manage().window().setSize(new Dimension(1360,1000));
        // the conclusion belongs to this review only; the first result keeps its own state and history
        assertThat(get("/api/manager/applications/"+id+"/reviews/"+firstReport).path("actions")).isEmpty();
        assertThat(get("/api/manager/applications/"+id+"/reviews/"+secondReport).path("actions").get(0).path("comment").asText()).isEqualTo("Платёж 50000 RUB в месяц учтён, материалы рассмотрены.");
        assertThat(get("/api/applications/"+id+"/analyses/"+firstReport).path("report").path("verdict").asText()).isEqualTo("INSUFFICIENT_INFORMATION");
        verify(analysis,times(2)).analyze(any());
    }

    @Test @Order(35) void examplesAndPaymentSubstitutionSendNothingAndReplacementNeedsExplicitChoice()throws Exception {
        driver.get(origin+"/#/entrepreneur");settled();
        int drafts=rowCount("application_drafts");
        fillExample("Быстрый пример: пекарня");type("businessName","Мой собственный ввод");
        fillExample("Полный пример: мастерская");
        assertThat(driver.findElement(By.id("confirm-example-replace")).isDisplayed()).isTrue();assertThat(fieldValue("businessName")).isEqualTo("Мой собственный ввод");
        narrowCapture("task023-replace-example");
        driver.findElement(By.id("cancel-example-replace")).click();assertThat(driver.findElements(By.id("confirm-example-replace"))).isEmpty();assertThat(fieldValue("businessName")).isEqualTo("Мой собственный ввод");
        fillExample("Полный пример: мастерская");driver.findElement(By.id("confirm-example-replace")).click();assertThat(fieldValue("businessName")).isEqualTo("Учебная мастерская");
        // an untouched example is replaced by the other example without a question, because nothing of the user's is lost
        fillExample("Быстрый пример: пекарня");assertThat(driver.findElements(By.id("confirm-example-replace"))).isEmpty();assertThat(fieldValue("businessName")).isEqualTo("Учебная пекарня");
        assertThat(rowCount("application_drafts")).isEqualTo(drafts);assertThat(commandJournal()).isEmpty();
        verify(analysis,never()).analyze(any());verifyNoInteractions(dialogue);
        // the draft survives reload; nothing is posted by the reload
        driver.navigate().refresh();settled();assertThat(fieldValue("businessName")).isEqualTo("Учебная пекарня");assertThat(rowCount("application_drafts")).isEqualTo(drafts);
        // payment helper: replacing a value the user typed needs an explicit choice, and filling saves nothing
        workshopToFirstResult();String id=currentApp();int confirmations=rowCount("fact_confirmations");int analyses=rowCount("ai_extractions");
        namedLink("Указать размер платежа");
        choose("existingObligationPayments-state","KNOWN");type("existingObligationPayments-value","12345");
        namedButton("Подставить 50000 RUB в месяц").click();
        assertThat(driver.findElement(By.id("confirm-payment-replace")).isDisplayed()).isTrue();assertThat(fieldValue("existingObligationPayments-value")).isEqualTo("12345");
        narrowCapture("task023-replace-payment");
        driver.findElement(By.id("cancel-payment-replace")).click();assertThat(fieldValue("existingObligationPayments-value")).isEqualTo("12345");
        namedButton("Подставить 50000 RUB в месяц").click();driver.findElement(By.id("confirm-payment-replace")).click();assertThat(fieldValue("existingObligationPayments-value")).isEqualTo("50000");
        assertThat(rowCount("fact_confirmations")).isEqualTo(confirmations);assertThat(rowCount("ai_extractions")).isEqualTo(analyses);
        // refresh keeps the draft and starts neither a correction nor an analysis
        driver.navigate().refresh();settled();assertThat(rowCount("fact_confirmations")).isEqualTo(confirmations);assertThat(rowCount("ai_extractions")).isEqualTo(analyses);
        assertThat(find("existingObligationPayments-value").getAttribute("value")).isEqualTo("50000");
        // «Новая заявка» leaves the application and its history untouched
        driver.findElement(By.id("new-application")).click();wait.until(d->!d.findElements(By.id("fill-demo-workshop")).isEmpty());
        assertThat(driver.findElement(By.id("fill-demo-workshop")).isDisplayed()).isTrue();assertThat(get("/api/applications/"+id).path("dataVersion").asInt()).isEqualTo(1);
        bodyContains("Учебная мастерская");
    }

    @Test @Order(36) void unsupported30000KeepsHistoryThenSupported50000GivesNewAnalysisAndRefreshStartsNothing()throws Exception {
        workshopToFirstResult();String id=currentApp(),firstReport=hashParam("report");
        namedLink("Указать размер платежа");
        choose("existingObligationPayments-state","KNOWN");type("existingObligationPayments-value","30000");
        previewCorrection();bodyContains("нет подготовленного учебного анализа");
        int analyses=rowCount("ai_extractions");
        namedAction("Подтвердить исправления");bodyContains("Исправления подтверждены");
        bodyContains("Для этих сведений нет подготовленного учебного анализа");
        assertThat(driver.findElement(By.id("start-analysis")).isEnabled()).isFalse();
        narrowCapture("task023-unsupported-30000");
        assertThat(rowCount("ai_extractions")).isEqualTo(analyses);verify(analysis,times(1)).analyze(any());
        driver.navigate().refresh();settled();bodyContains("Исправить финансовые сведения");assertThat(rowCount("ai_extractions")).isEqualTo(analyses);verify(analysis,times(1)).analyze(any());
        assertThat(get("/api/applications/"+id+"/analyses/"+firstReport).path("report").path("verdict").asText()).isEqualTo("INSUFFICIENT_INFORMATION"); // no foreign report, history kept
        namedLink("Исправить размер платежа"); // opens the payment card of the unsupported confirmation
        namedButton("Подставить 50000 RUB в месяц").click();assertThat(fieldValue("existingObligationPayments-value")).isEqualTo("50000"); // unedited base value is replaced without a question
        previewCorrection();namedAction("Подтвердить исправления");bodyContains("Обновлённые сведения подтверждены");
        assertThat(driver.findElement(By.id("start-analysis")).isEnabled()).isTrue();assertThat(rowCount("ai_extractions")).isEqualTo(analyses);
        namedAction("Получить предварительный результат");
        wait.until(d->d.findElements(By.cssSelector("[data-verdict]")).stream().anyMatch(e->e.getAttribute("data-verdict").equals("RECOMMEND_FOR_REVIEW")));
        assertThat(hashParam("report")).isNotEqualTo(firstReport);verify(analysis,times(2)).analyze(any());
        String attempt=hashParam("attempt");assertThat(get("/api/applications/"+id+"/fact-attempts/"+attempt+"/confirmations").path("nodes")).hasSize(3);
    }

    @Test @Order(37) void secondWorkshopRunIsIndependentAndBakeryKeepsItsOwnDialogueAndAnalysis()throws Exception {
        workshopToFirstResult();String one=currentApp(),oneReport=hashParam("report");
        driver.findElement(By.id("new-application")).click();wait.until(d->!d.findElements(By.id("fill-demo-workshop")).isEmpty());
        workshopToFirstResult();String two=currentApp(),twoReport=hashParam("report");
        assertThat(two).isNotEqualTo(one);assertThat(twoReport).isNotEqualTo(oneReport);
        assertThat(get("/api/applications/"+one+"/fact-attempts")).hasSize(1);assertThat(get("/api/applications/"+two+"/fact-attempts")).hasSize(1);
        // history is kept: both applications stay openable from the browser history
        driver.get(origin+"/#/entrepreneur");settled();bodyContains("Недавние заявки");
        assertThat(driver.findElements(By.cssSelector("a[href*='"+one+"']"))).isNotEmpty();assertThat(driver.findElements(By.cssSelector("a[href*='"+two+"']"))).isNotEmpty();
        // the quick bakery example still selects the older dialogue (source question) and the bakery analysis
        driver.get(origin+"/#/entrepreneur");settled();
        fillExample("Быстрый пример: пекарня");
        namedAction("Продолжить с помощником");bodyContains("Из какого источника вы планируете погашать новый кредит?");
        assertThat(driver.findElements(By.id("workshop-help"))).isEmpty();
        namedButton("Подставить учебный ответ").click();namedAction("Отправить ответ");
        namedLink("Проверить сведения");
        assertThat(driver.findElement(By.cssSelector("[data-fact='existingObligationPayments']")).getText()).contains("50000");
        namedAction("Подтвердить сведения");namedAction("Получить предварительный результат");
        wait.until(d->!d.findElements(By.cssSelector("[data-verdict]")).isEmpty());
        assertThat(driver.findElement(By.cssSelector("[data-verdict]")).getAttribute("data-verdict")).isEqualTo("RECOMMEND_FOR_REVIEW");
    }
    @Test @Order(38) void workshopUnsupportedAnswerExplainsDemoLimitAndExplicitNewConversationSucceeds()throws Exception {
        go("#/entrepreneur");fillExample("Полный пример: мастерская");namedAction("Продолжить с помощником");bodyContains("действующие кредиты или другие регулярные платежи по обязательствам");
        String id=currentApp(),aid=attemptId();
        String bad="Около тридцати тысяч";type("answer",bad);
        int analyses=rowCount("ai_extractions");
        namedAction("Отправить ответ");bodyContains("Это ограничение DEMO");
        assertThat(driver.findElements(By.id("advance-attempt"))).isEmpty(); // no automatic retry or advance
        assertThat(find("restart-demo").isEnabled()).isTrue();
        assertThat(driver.findElement(By.tagName("body")).getText()).doesNotContainPattern("\\bnull\\b\\b|undefined"); // no stray literal next to the button
        assertThat(driver.findElements(By.cssSelector(".error-box"))).isEmpty(); // not presented as a technical error
        assertThat(rowCount("ai_extractions")).isEqualTo(analyses+1); // only the failed processing; nothing restarted by itself
        narrowCapture("task023-fix1-workshop-recovery");
        for(int width:List.of(1360,390,320)){ // the explicit restart button is visible without horizontal scrolling at every width
            driver.manage().window().setSize(new Dimension(width,900));
            driver.executeScript("arguments[0].scrollIntoView({block:'center'})",find("restart-demo"));
            assertThat(find("restart-demo").isDisplayed()).isTrue();
            assertThat((Boolean)driver.executeScript("return document.documentElement.scrollWidth<=innerWidth")).isTrue();
            screenshot("task023-fix1-workshop-restart-"+width);
        }
        driver.manage().window().setSize(new Dimension(1360,1000));
        namedAction("Начать уточнение заново");wait.until(d->!d.findElements(By.id("workshop-help")).isEmpty());
        assertThat(attemptId()).isNotEqualTo(aid);assertThat(currentApp()).isEqualTo(id);
        var old=get("/api/applications/"+id+"/fact-attempts/"+aid);
        assertThat(old.path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(bad);
        assertThat(old.path("operations").get(old.path("operations").size()-1).path("status").asText()).isEqualTo("FAILED");
        assertThat(get("/api/applications/"+id+"/fact-attempts")).hasSize(2);
        assertThat(driver.findElement(By.id("unknown-answer")).isDisplayed()).isTrue(); // the standard «Не знаю» is offered again
        namedButton("Не знаю").click();namedAction("Отправить ответ");
        namedLink("Проверить сведения");
        assertThat(driver.findElement(By.cssSelector("[data-fact='existingObligationPayments']")).getText()).contains("Неизвестно");
        assertThat(get("/api/applications/"+id+"/fact-attempts/"+aid).path("dialogue").get(0).path("answer").path("text").asText()).isEqualTo(bad); // old history untouched
        assertThat(jdbc.queryForList("SELECT DISTINCT instruction_version FROM ai_extractions WHERE application_id=?::uuid",String.class,id)).containsExactly("v1"); // DEMO keeps v1
    }
}
