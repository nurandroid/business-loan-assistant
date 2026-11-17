import {get, raw, integer, decimal,managerMaterials} from './api.js';
import {el,card,text,badge,button,link,field,names,factsView,dialogue,analysisView,applicationView,money,label,date} from './view.js';
import {readDraft,writeDraft,values,knownIds,remember,clearDraft,readSelection,saveSelection,applicationDraftVersion} from './drafts.js';
import {factsForm} from './fact-cards.js';
import {journey,startAssistant,sendAnswer} from './journey.js';
import {pending} from './commands.js';
import {DEMO,WORKSHOP} from './demo.js';
export {DEMO};
const fields = [['businessName','Название бизнеса'],['industry','Отрасль'],['businessAgeMonths','Возраст бизнеса, месяцев'],['requestedAmount','Сумма кредита, RUB'],['termMonths','Срок кредита, месяцев'],['loanPurpose','Цель кредита'],['businessDescription','Описание бизнеса и финансов']];
export function route(id, attempt, report, confirmation, screen) {
  const q=new URLSearchParams(); if(attempt)q.set('attempt',attempt);if(report)q.set('report',report);if(confirmation)q.set('confirmation',confirmation);if(screen)q.set('screen',screen);
  return '#/entrepreneur/'+id+(q.size?'?'+q:'');
}
function productView(product) { return product?el('div',{class:'info'},raw(product.annualRatePercent)+'% годовых · RUB. Сумма '+money(product.minAmount)+' — '+money(product.maxAmount)+', срок '+raw(product.minTermMonths)+'–'+raw(product.maxTermMonths)+' мес. Платежи ежемесячные, аннуитетные.'):text('Условия продукта не загружены.'); }
function applicationForm(env, application) {
  const editingVersion=application?applicationDraftVersion(application.id,raw(application.dataVersion)):null;
  const key=application?'application.'+application.id+'.'+editingVersion:'new';
  const saved=readDraft(key,application?{kind:'application',app:application.id,version:editingVersion}:{kind:'new'});
  const initial=saved || Object.fromEntries(fields.map(([name])=>[name,raw(application?.[name]) || '']));
  let expected=saved?.expectedDataVersion || (application?raw(application.dataVersion):null);
  const form=el('form',{'data-testid':'application-form'},el('div',{class:'grid'},fields.map(([name,title])=>{
    const area=name==='businessDescription'||name==='loanPurpose';
    const node=field(name,title,initial[name],{area,required:true,...(['requestedAmount','businessAgeMonths','termMonths'].includes(name)?{inputmode:name==='requestedAmount'?'decimal':'numeric'}:{})});
    if(area)node.className='wide'; return node;
  })));
  const persist=()=>{if(application)writeDraft('editing.'+application.id,{version:editingVersion});if(!writeDraft(key,{...values(form),expectedDataVersion:expected}))env.notice('Черновик не сохранён в браузере. Ваш ввод остаётся на экране.');};
  form.addEventListener('input',persist);
  form.append(text('Расскажите о выручке, расходах, действующих обязательствах и источнике погашения. Можно указать примерные суммы. Если сведений нет — так и напишите'));
  if(application){
    form.prepend(text('После изменения потребуется подготовить сведения по обновлённой заявке. Предыдущий разговор и результаты останутся в истории; ответы автоматически не перенесутся. Новые действия менеджера по прежним материалам станут недоступны'));
    if(expected!==raw(application.dataVersion))form.append(el('div',{class:'info'},text('Форма основана на версии '+expected+'. Текущие серверные сведения показаны выше. Сравните их с вашим вводом.'),button('Использовать текущую версию для повторения',e=>{expected=raw(application.dataVersion);persist();e.currentTarget.parentElement.replaceChildren(text('Вы выбрали текущую версию '+expected+'. Нажмите «Сохранить изменения», чтобы отправить правку.'));},{id:'accept-current-version',class:'secondary'})));
  }
  const actions=el('div',{class:'row'});
  let exampleChoice=null;
  if(!application&&env.mode==='DEMO'){
    // Examples only fill the single existing draft slot. Differing user input is never replaced silently.
    exampleChoice=el('div',{'aria-live':'polite'});
    const apply=example=>{
      fields.forEach(([name])=>form.elements.namedItem(name).value=example[name]);persist();
      env.notice('Пример заполнил форму. Ничего не создано и не отправлено. Нажмите «Продолжить с помощником», когда будете готовы.');
    };
    const offer=(title,example)=>{
      // An untouched prepared example is not the user's own input and may be replaced by another example.
      const untouched=[DEMO,WORKSHOP].some(known=>fields.every(([name])=>form.elements.namedItem(name).value===known[name]));
      const differs=!untouched&&fields.some(([name])=>{const current=form.elements.namedItem(name).value;return current.trim()!==''&&current!==example[name];});
      if(!differs){exampleChoice.replaceChildren();apply(example);return;}
      const replace=button('Заменить примером',()=>{exampleChoice.replaceChildren();apply(example);form.elements.namedItem('businessName').focus();},{id:'confirm-example-replace'});
      exampleChoice.replaceChildren(el('div',{class:'info',role:'group','aria-label':'Заменить введённое примером'},text('В форме уже есть ваш ввод, отличающийся от примера «'+title+'». Заменить его примером?'),replace,button('Оставить мой ввод',()=>exampleChoice.replaceChildren(),{class:'secondary',id:'cancel-example-replace'})));
      replace.focus();
    };
    actions.append(button('Быстрый пример: пекарня',()=>offer('пекарня',DEMO),{id:'fill-demo',class:'secondary'}),button('Полный пример: мастерская',()=>offer('мастерская',WORKSHOP),{id:'fill-demo-workshop',class:'secondary'}));
  }
  actions.append(el('button',{type:'submit',id:application?'save-application':'create-application',disabled:!application&&!env.mode},application?'Сохранить изменения':'Продолжить с помощником'));
  if(application)actions.append(button('Отменить редактирование',()=>{clearDraft(key);clearDraft('editing.'+application.id);env.refresh();},{class:'secondary'}));
  else form.append(text('Сохраним заявку и уточним необходимые сведения. Затем вы сможете всё проверить и исправить'));
  form.append(actions);
  if(exampleChoice)form.append(exampleChoice);
  form.addEventListener('submit',async e=>{
    e.preventDefault();persist();
    try {
      const v=values(form),body={...v};
      for(const [name,parse] of [['businessAgeMonths',integer],['requestedAmount',decimal],['termMonths',integer]])try{body[name]=parse(v[name]);}catch(error){error.body={code:'VALIDATION_FAILED',fieldErrors:[{field:name,message:'invalid number'}]};throw error;}
      if(application)body.expectedDataVersion=integer(expected);
      const spec={method:application?'PUT':'POST',url:'/api/applications'+(application?'/'+application.id:''),body,context:{kind:application?'edit':'create',app:application?.id,slot:key,draft:key,editingVersion,baseVersion:expected,label:application?'Сохраняем изменения':'Сохраняем заявку'}};
      if(application)await env.command(spec,form);else await startAssistant(env,form,null,spec);
    } catch(error){env.error(error,form);}
  });return form;
}
export async function home(env) {
  const root=el('div',{},el('h1',{},'Заявка на развитие бизнеса'),journey('Заявка'),card(el('h2',{},'Новая заявка'),productView(env.product),applicationForm(env)));
  const open=el('form',{},field('applicationId','Номер заявки','',{required:true}),el('button',{type:'submit',id:'open-application'},'Открыть заявку'));
  open.addEventListener('submit',async e=>{e.preventDefault();const id=open.elements.applicationId.value.trim();try{const a=await get('/api/applications/'+encodeURIComponent(id));if(!env.current())return;try{remember(a.id);}catch{env.notice('Номер не добавлен в историю браузера. Серверные материалы доступны по ссылке.');}location.hash=route(a.id);}catch(error){env.error(error,open);}});
  root.append(card(el('details',{},el('summary',{},'Есть номер заявки?'),text('Введите сохранённый номер, чтобы продолжить'),open)));
  const history=card(el('h2',{},'Недавние заявки'),text('Заявки, которые вы открывали в этом браузере'));
  const ids=knownIds();
  if(!ids.length)history.append(el('p',{class:'empty'},'Здесь появятся созданные и открытые заявки.'));
  const entries=await Promise.all(ids.map(async id=>{try{const a=await get('/api/applications/'+id);return el('div',{class:'history'},link(a.businessName,route(id)),text(money(a.requestedAmount)+' · '+raw(a.termMonths)+' мес.'));}catch{return el('div',{class:'history'},link(id,route(id)),text('Не удалось прочитать состояние.'));}}));
  history.append(...entries);root.append(history);return root;
}
export async function application(env, id, query) {
  const base='/api/applications/'+encodeURIComponent(id);
  const [app,attempts,analyses]=await Promise.all([get(base),get(base+'/fact-attempts'),get(base+'/analyses')]);
  if(!env.current())return el('div');
  try{remember(app.id);}catch{env.notice('ID не удалось добавить в историю браузера. Ссылка на заявку остаётся доступна.');}
  const saved=query.size?null:readSelection(id);
  const reportId=query.get('report') || saved?.report;
  const chosenReport=analyses.find(a=>a.operationId===reportId);
  // Analysis bodies identify confirmation, not attempt. Resolve membership through
  // the server's chains rather than guessing from list order or timestamps.
  const reportContexts=chosenReport?await Promise.all(attempts.map(async a=>({attempt:a,context:await get(base+'/fact-attempts/'+a.attemptId+'/confirmations')}))):[];
  const reportAttempt=reportContexts.find(c=>c.context.nodes.some(n=>n.confirmationId===chosenReport.confirmationId));
  const attemptId=reportAttempt?.attempt.attemptId || query.get('attempt') || saved?.attempt;
  const suitable=attempts.filter(a=>raw(a.dataVersion)===raw(app.dataVersion)&&a.state!=='SUPERSEDED');
  const chosenAttempt=(query.get('screen') || saved?.screen)==='application'?null:attemptId?attempts.find(a=>a.attemptId===attemptId):(suitable.length===1?suitable[0]:attempts.length===1?attempts[0]:null);
  let context=null,confirmation=null,node=null;
  if(chosenAttempt){
    context=reportAttempt?.attempt.attemptId===chosenAttempt.attemptId?reportAttempt.context:await get(base+'/fact-attempts/'+chosenAttempt.attemptId+'/confirmations');
    const cid=query.get('confirmation') || chosenReport?.confirmationId || saved?.confirmation || context.currentConfirmationId;
    node=context.nodes.find(n=>n.confirmationId===cid);
    if(node)confirmation=await get(base+'/fact-attempts/'+chosenAttempt.attemptId+'/confirmations/'+cid);
  }
  if(!env.current())return el('div');
  const screen=query.get('screen') || saved?.screen;
  const selection={attempt:chosenAttempt?.attemptId,report:chosenReport?.operationId,confirmation:confirmation?.confirmationId,screen};
  saveSelection(id,selection);
  env.canonical(route(id,selection.attempt,selection.report,selection.confirmation,screen));
  const current=chosenAttempt&&raw(chosenAttempt.dataVersion)===raw(app.dataVersion)&&chosenAttempt.state!=='SUPERSEDED';
  const correction=screen==='correction'&&confirmation;
  const stage=correction?'Проверка':chosenReport?.status==='SUCCEEDED'?'Рассмотрение':confirmation||chosenReport?'Результат':chosenAttempt?.state==='SUMMARY_READY'?'Проверка':chosenAttempt?'Уточнение':'Заявка';
  let unresolved=true;
  try{unresolved=pending().some(c=>c.context.app===id);}catch{/* The existing recovery notice explains unavailable storage. */}
  const about=el('details',{class:'about'},el('summary',{},'О заявке'),text('Сохраните номер, чтобы позже открыть эту заявку'),el('p',{class:'id'},'ID '+app.id+' · версия '+raw(app.dataVersion)),button('Копировать номер заявки',async()=>{try{await navigator.clipboard.writeText(app.id);env.notice('Номер заявки скопирован.');}catch{env.notice('Номер заявки: '+app.id);}},{class:'secondary'}),applicationView(app),el('details',{'data-application-edit':''},el('summary',{},'Редактировать заявку'),applicationForm(env,app)));
  const newApplication=link('Новая заявка','#/entrepreneur');newApplication.id='new-application';
  const root=el('div',{},el('div',{class:'row'},link('← Заявки', '#/entrepreneur'),newApplication),el('h1',{},app.businessName),journey(stage,app),about);
  const attemptSection=card(el('h2',{},confirmation?'Сведения подтверждены':'Уточнение сведений'));
  const extras=el('details',{class:'supporting',...(attempts.length>1&&!chosenAttempt?{open:true}:{})},el('summary',{},'Разговоры и подробности'));
  if(attempts.length){
    const choose=field('attempt-select','Выбранный разговор',chosenAttempt?.attemptId || '',{options:[['','Выберите разговор'],...attempts.map((a,i)=>[a.attemptId,'Разговор '+(i+1)+' · '+(raw(a.dataVersion)===raw(app.dataVersion)?'текущая заявка':'история')+' · '+label(a.state)])]});
    choose.querySelector('select').addEventListener('change',e=>location.hash=route(id,e.target.value));extras.append(choose);
  }
  if(!chosenAttempt){
    attemptSection.append(text(attempts.length?'Выберите разговор: у заявки есть несколько независимых контекстов.':'Сохранили заявку. Продолжите с помощником, чтобы подготовить сведения.'),button('Продолжить с помощником',()=>startAssistant(env,attemptSection,app),{id:'start-attempt',disabled:!env.mode||unresolved}));
  }else{
    const a=chosenAttempt,running=a.operations.some(o=>o.status==='RUNNING');
    const original=raw(a.dataVersion)===raw(app.dataVersion)?app:await get(base+'/versions/'+raw(a.dataVersion));
    if(!env.current())return el('div');
    extras.append(el('details',{},el('summary',{},'Исходная заявка этого разговора'),applicationView(original)));
    if(current)extras.append(el('details',{},el('summary',{},'Другой разговор по этой заявке'),text('Начнётся независимое уточнение по текущей версии. Сохранённые разговоры останутся в истории.'),button('Начать другое уточнение',()=>startAssistant(env,attemptSection,app),{id:'new-attempt',class:'secondary',disabled:!env.mode||unresolved})));
    extras.append(badge(a.state),text('Принято ответов: '+raw(a.completedRounds)+' · обработано: '+raw(a.processedRounds)),el('details',{},el('summary',{},'Диалог этого разговора'),dialogue({...a,dialogue:a.dialogue.filter(d=>d.answer)})));
    if(!current)attemptSection.append(text('Историческая версия: материалы доступны для чтения.'),button('Продолжить с помощником по текущей заявке',()=>startAssistant(env,attemptSection,app),{id:'start-attempt',disabled:!env.mode||unresolved}));
    const last=a.operations.at(-1);
    const preparedDialogue=env.mode==='DEMO'&&original.businessDescription===DEMO.businessDescription;
    const workshopDialogue=env.mode==='DEMO'&&original.businessDescription===WORKSHOP.businessDescription;
    const lastAnswer=a.dialogue.filter(d=>d.answer).at(-1)?.answer?.text.trim();
    const unsupportedWorkshop=workshopDialogue&&last?.status==='FAILED'&&last.error?.code==='INVALID_RESPONSE'&&lastAnswer!==undefined&&lastAnswer!=='Не знаю.'&&lastAnswer!=='Не знаю';
    const unsupportedAnswer=unsupportedWorkshop||(preparedDialogue&&last?.status==='FAILED'&&last.error?.code==='INVALID_RESPONSE'&&a.dialogue.some(d=>d.answer&&d.answer.text.trim()!=='Источник: бизнес.'));
    const restartHint=workshopDialogue?'После запуска нажмите «Не знаю» и отдельно «Отправить ответ».':'После запуска воспользуйтесь подстановкой учебного ответа.';
    if(unsupportedAnswer)attemptSection.append(el('div',{class:'info',role:'status'},'Ответ сохранён, но этот подготовленный учебный сценарий не умеет его обрабатывать. Это ограничение DEMO, а не ошибка ваших сведений.'),text('Начнётся новый разговор по той же заявке. Прежние вопросы и оригинальные ответы сохранятся в истории. '+restartHint),button('Начать уточнение заново',()=>startAssistant(env,attemptSection,app),{id:'restart-demo',disabled:!current||unresolved}),...(unresolved?[text('Сначала проверьте исход сохранённого запроса в блоке восстановления.')]:[]));
    else if(last?.status==='FAILED')attemptSection.append(el('div',{class:'error-box',role:'alert'},'Техническая ошибка обработки: '+last.error?.code+'. Сохранённые ответы не потеряны. Это не отказ по кредиту. Повторная обработка — отдельное действие.'));
    if(current&&a.state==='COLLECTING'&&!unsupportedAnswer&&!running)attemptSection.append(text(integer(a.completedRounds)>integer(a.processedRounds)?'Ответ уже сохранён. Продолжите обработку сохранённого ответа.':'Подготовьте вопрос или сводку по сохранённым сведениям.'),button('Продолжить обработку',()=>env.command({url:base+'/fact-attempts/'+a.attemptId+'/advance',body:{expectedDataVersion:a.dataVersion},context:{kind:'advance',app:id,attempt:a.attemptId,slot:'advance.'+a.attemptId,label:'Обработка уточнения',ai:true}},attemptSection),{id:'advance-attempt',disabled:!env.mode}));
    if(running)attemptSection.append(text('Обработка выполняется на сервере. Обновление только проверяет состояние.'),button('Проверить готовность результата',env.refresh,{class:'secondary'}));
    const unanswered=a.dialogue.find(d=>!d.answer);
    if(current&&a.state==='AWAITING_ANSWER'&&unanswered){
      const key='answer.'+id+'.'+raw(a.dataVersion)+'.'+a.attemptId+'.'+raw(unanswered.question.round);
      const answerForm=el('form',{},el('h3',{},'Текущий вопрос'),text(unanswered.question.text),field('answer','Ваш ответ',readDraft(key,{kind:'answer',app:id,version:raw(a.dataVersion),attempt:a.attemptId,round:raw(unanswered.question.round)})?.answer || '',{area:true,required:true,maxlength:10000}),button('Не знаю',()=>{answerForm.elements.answer.value='Не знаю.';writeDraft(key,values(answerForm));answerForm.elements.answer.focus();},{class:'secondary',id:'unknown-answer'}),el('button',{type:'submit',id:'save-answer',disabled:!env.mode},'Отправить ответ'));
      if(preparedDialogue){
        const help=el('div',{class:'demo-help'},text('Для этого учебного примера подготовлен ответ. Нажмите «Подставить учебный ответ», затем отправьте его.'),text('Ответ «Не знаю» в этом подготовленном сценарии не обрабатывается. Можно подставить учебный ответ; подстановка ничего не отправляет.'),button('Подставить учебный ответ',()=>{answerForm.elements.answer.value='Источник: бизнес.';writeDraft(key,values(answerForm));answerForm.elements.answer.focus();},{id:'fill-demo-answer',class:'secondary'}));
        answerForm.insertBefore(help,answerForm.querySelector('label').parentElement);
      }
      if(workshopDialogue){
        const help=el('div',{class:'demo-help',id:'workshop-help'},text('Это учебный пример «Мастерская»: размер платежа по действующему кредиту неизвестен. Нажмите «Не знаю», затем отдельно «Отправить ответ». Кнопка «Не знаю» только заполняет поле.'),text('Неизвестное значение не превращается в ноль: на следующем шаге платёж будет показан как «Неизвестно».'));
        answerForm.insertBefore(help,answerForm.querySelector('label').parentElement);
      }
      answerForm.addEventListener('input',()=>{if(!writeDraft(key,values(answerForm)))env.notice('Черновик не сохранён в браузере. Ваш ввод остаётся на экране.');});
      answerForm.addEventListener('submit',e=>{e.preventDefault();writeDraft(key,values(answerForm));sendAnswer(env,answerForm,app,a,unanswered.question,key);});attemptSection.append(answerForm);
    }
    if(a.operations.length)extras.append(el('details',{},el('summary',{},'История обработки'),a.operations.map(o=>el('div',{class:'history'},badge(o.status),text('Ответов в обработке: '+raw(o.expectedRound)+' · '+date(o.createdAt)),o.error?text('Техническая ошибка '+o.error.code+'. Раунд не израсходован обработкой.'):null,o.result?el('details',{},el('summary',{},'Сведения этого шага'),factsView(o.result.facts),text(o.result.question?.text)):null,el('p',{class:'id'},o.operationId)))));
    if(a.facts)extras.append(el('details',{},el('summary',{},'Исходное предложение AI'+(a.state==='COLLECTING'?' — ещё не актуализировано':'')),factsView(a.facts)));
    if(current&&a.state==='SUMMARY_READY'&&integer(a.completedRounds)===integer(a.processedRounds)){
      attemptSection.append(text('Можно перейти к проверке собранных сведений'));
      if(screen!=='check'){const check=link('Проверить сведения',route(id,a.attemptId,null,null,'check'));check.className='button';attemptSection.append(check);}
      else {attemptSection.querySelector('h2').textContent='Проверка сведений';attemptSection.append(factsForm(env,app,a));}
    }
    if(confirmation){
      const c=confirmation;
      if(chosenReport?.status==='FAILED'){
        attemptSection.querySelector('h2').textContent='Предварительный анализ не завершён';
        attemptSection.append(el('div',{class:'error-box',role:'alert'},'Техническая ошибка: '+(chosenReport.error?.code||'неизвестная')+'. Это не отказ по кредиту. Можно явно повторить анализ, если обработка сейчас доступна.'));
      }
      const select=field('confirmation-select','Выбранное подтверждение',c.confirmationId,{options:context.nodes.map((n,i)=>[n.confirmationId,'Подтверждение '+(i+1)+' · '+(n.superseded?'история':'действующее')])});
      select.querySelector('select').addEventListener('change',e=>location.hash=route(id,a.attemptId,null,e.target.value));extras.append(select);
      if(node.superseded)attemptSection.append(text('Это подтверждение заменено. Прежние материалы остаются в истории.'),link('Открыть действующие сведения',route(id,a.attemptId,null,context.currentConfirmationId)));
      extras.append(el('h3',{},'Неизменяемое подтверждение'),text('Подтверждение '+c.confirmationId+' · версия '+raw(c.dataVersion)),el('details',{},el('summary',{},'Подтверждённые сведения и источники'),factsView(c.facts)));
      if(correction)attemptSection.append(factsForm(env,app,a,c));
      else{
        if(context.nodes.length>1&&!node.analyses.some(o=>o.status==='SUCCEEDED'))attemptSection.append(text('Исправления подтверждены. Нового успешного анализа ещё нет. Получите новый предварительный результат.'));
        const launch=node.analysisLaunch;
        if(!launch.capability.supported)attemptSection.append(text('Для этих сведений нет подготовленного учебного анализа. Подтверждение сохранено; результат не подменяется.'),current&&!node.superseded?link('Исправить финансовые сведения',route(id,a.attemptId,null,c.confirmationId,'correction')):null,current&&!node.superseded&&workshopDialogue?el('p',{},link('Исправить размер платежа',route(id,a.attemptId,null,c.confirmationId,'correction')+'&fact=existingObligationPayments')):null,el('p',{},link('Начать новую учебную заявку','#/entrepreneur')));
        if(launch.reasons.includes('OPERATION_IN_PROGRESS'))attemptSection.append(text('Ожидаем завершения прежней обработки. Операция не отменяется; новый анализ автоматически не запускается.'),button('Проверить готовность результата',env.refresh,{class:'secondary'}));
        if(launch.reasons.includes('AI_BUDGET_EXCEEDED'))attemptSection.append(text('Сведения сохранены. Обработка сейчас недоступна: недостаточно бюджета приложения.'));
        const success=node.analyses.filter(o=>o.status==='SUCCEEDED'&&o.productVersion===env.product?.productVersion);
        if(success.length===1)attemptSection.append(link('Открыть предварительный результат',route(id,a.attemptId,success[0].analysisOperationId,c.confirmationId)));
        else attemptSection.append(text('После успешного анализа заявка, сведения и результат станут доступны менеджеру.'),...(unresolved?[text('Исход сохранённого запроса ещё не подтверждён. Сначала используйте его точный повтор в блоке восстановления.')]:[]),button(chosenReport?.status==='FAILED'?'Повторить предварительный анализ':'Получить предварительный результат',()=>env.command({url:base+'/analyses',body:{expectedDataVersion:c.dataVersion,confirmationId:c.confirmationId,expectedProductVersion:env.product.productVersion},context:{kind:'analysis',app:id,attempt:a.attemptId,confirmation:c.confirmationId,slot:'analysis.'+c.confirmationId+'.'+env.product?.productVersion,label:'Получаем предварительный результат',ai:true}},attemptSection),{id:'start-analysis',disabled:!current||!env.mode||!env.product||!launch.available||unresolved}));
      }
    }
  }
  root.append(attemptSection);
  const reports=card(el('h2',{},'Предварительный результат'));
  if(analyses.length){
    const select=field('report-select','Выбранный анализ',chosenReport?.operationId || '',{options:[['','Выберите анализ'],...analyses.map((a,i)=>[a.operationId,'Результат '+(i+1)+' · '+(raw(a.dataVersion)===raw(app.dataVersion)?'текущая заявка':'история')+' · '+label(a.status)])]});
    select.querySelector('select').addEventListener('change',e=>{const report=analyses.find(r=>r.operationId===e.target.value);location.hash=route(id,report?.attemptId,report?.operationId,report?.confirmationId);});extras.append(select);if(chosenReport)reports.append(analysisView(chosenReport,{compact:true}));
    if(chosenReport?.status==='RUNNING'&&!confirmation)reports.append(button('Проверить готовность результата',env.refresh,{class:'secondary'}));
    if(chosenReport?.status==='SUCCEEDED'){
      const m=await managerMaterials(id,chosenReport.operationId);
      if(!env.current())return el('div');
      reports.prepend(el('details',{},el('summary',{},'Заявка, по которой получен этот результат'),applicationView(m.applicationVersion)));
      reports.append(el('h2',{},'Рассмотрение'),badge(m.reviewStatus));
      if(!m.isCurrentDataVersion||m.eligibility.confirmationSuperseded)reports.append(text('Исторические материалы: новые действия менеджера недоступны.'));
      const close=m.actions.find(a=>a.action==='CLOSE');
      if(close)reports.append(el('h3',{},'Комментарий при завершении рассмотрения'),text(close.comment));
      reports.append(button('Обновить статус рассмотрения',env.refresh,{class:'secondary',id:'refresh-review'}));
      if(chosenReport.report.verdict==='RECOMMEND_FOR_REVIEW')reports.append(text('Обязательных действий сейчас нет.'));
      else reports.append(text(chosenReport.report.verdict==='NOT_RECOMMENDED'?'Посмотрите причины и исправьте неверные сведения.':'Уточните сведения в соответствующей карточке. Результат после исправлений может измениться.'));
      const workshopResult=env.mode==='DEMO'&&m.applicationVersion.businessDescription===WORKSHOP.businessDescription&&m.isCurrentDataVersion&&!m.eligibility.confirmationSuperseded;
      if(workshopResult&&chosenReport.report.verdict==='INSUFFICIENT_INFORMATION')reports.append(el('div',{class:'demo-help',id:'workshop-correct-help'},text('Учебный шаг: размер платежа неизвестен. Откройте исправление платежа, подставьте 50000 RUB в месяц, проверьте и подтвердите исправление. Новый результат запрашивается отдельным действием. Менеджер может рассмотреть и этот результат до исправления.')));
      if(workshopResult&&m.reviewStatus!=='CLOSED'&&chosenReport.report.verdict==='RECOMMEND_FOR_REVIEW')reports.append(el('div',{class:'demo-help',id:'workshop-manager-help'},text('Следующий учебный шаг: переключитесь вверху в роль «Менеджер», откройте этот материал и сохраните заключение. Ничего не запускается автоматически.')));
      const finalLinks=[];
      if(m.isCurrentDataVersion&&!m.eligibility.confirmationSuperseded){
        const correctionRoute=route(id,m.attempt.attemptId,chosenReport.operationId,m.confirmation.confirmationId,'correction');
        finalLinks.push(link('Исправить финансовые сведения',correctionRoute));
        if(m.confirmation.facts.existingObligationPayments.state==='UNKNOWN')reports.append(text('Размер платежа по действующим обязательствам не указан.'),link('Указать размер платежа',correctionRoute+'&fact=existingObligationPayments'));
        for(const name of Object.keys(names))if(chosenReport.report.missingInformation.some(f=>f.inputRefs.includes('/confirmation/facts/'+name)))reports.append(el('p',{},link('Уточнить: '+names[name],correctionRoute+'&fact='+name)));
        const missingField=fields.find(([name])=>chosenReport.report.missingInformation.some(f=>f.inputRefs.includes('/application/'+name)));
        if(missingField)reports.append(button('Уточнить: '+missingField[1],()=>{const edit=root.querySelector('[data-application-edit]');edit.parentElement.open=true;edit.open=true;edit.querySelector('[name="'+missingField[0]+'"]').focus();},{class:'secondary',id:'clarify-application'}));
      }
      finalLinks.push(link('Материалы менеджера', '#/manager/'+id+'/'+chosenReport.operationId));reports.append(el('div',{class:'row'},...finalLinks));
    }
  }
  if(chosenReport)root.append(reports);
  if(chosenReport?.status==='SUCCEEDED'&&!correction)root.insertBefore(reports,attemptSection);
  if(chosenReport?.status==='SUCCEEDED'&&!correction)extras.append(el('details',{},el('summary',{},'Сведения этого результата'),attemptSection));
  if(chosenReport&&correction)extras.append(el('details',{},el('summary',{},'Предыдущий результат'),reports));
  root.append(extras);
  const editing=root.querySelector('[data-application-edit]');
  editing.addEventListener('toggle',()=>{
    root.querySelector('.steps').replaceWith(journey(editing.open?'Заявка':stage).querySelector('.steps'));
    attemptSection.hidden=editing.open;reports.hidden=editing.open;
  });
  return root;
}
