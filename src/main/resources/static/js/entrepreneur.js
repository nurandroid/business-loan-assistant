import {get, raw, integer, decimal, clone} from './api.js';
import {el,card,text,badge,button,link,field,names,factsView,evidence,dialogue,analysisView,applicationView,money,label,date} from './view.js';
import {readDraft,writeDraft,values,knownIds,remember} from './drafts.js';
export const DEMO = {businessName:'Учебная пекарня',industry:'Производство продуктов',businessAgeMonths:'18',requestedAmount:'600000.00',termMonths:'12',loanPurpose:'Пополнение запасов',businessDescription:'Выручка 900000 рублей в месяц. Расходы 600000 рублей в месяц. Платежи 50000 рублей в месяц.'};
const fields = [['businessName','Название бизнеса'],['industry','Отрасль'],['businessAgeMonths','Возраст бизнеса, месяцев'],['requestedAmount','Сумма кредита, RUB'],['termMonths','Срок кредита, месяцев'],['loanPurpose','Цель кредита'],['businessDescription','Описание бизнеса и финансов']];
export function route(id, attempt, report) {
  const q=new URLSearchParams(); if(attempt)q.set('attempt',attempt);if(report)q.set('report',report);
  return '#/entrepreneur/'+id+(q.size?'?'+q:'');
}
function productView(product) { return product?el('div',{class:'info'},'Активный продукт '+product.productVersion+' · '+raw(product.annualRatePercent)+'% годовых · RUB. Сумма '+money(product.minAmount)+' — '+money(product.maxAmount)+', срок '+raw(product.minTermMonths)+'–'+raw(product.maxTermMonths)+' мес. Платежи ежемесячные, аннуитетные.'):text('Условия продукта не загружены.'); }
function applicationForm(env, application) {
  const key=application?'application.'+application.id:'new';
  const saved=readDraft(key);
  const initial=saved || Object.fromEntries(fields.map(([name])=>[name,raw(application?.[name]) || '']));
  let expected=saved?.expectedDataVersion || (application?raw(application.dataVersion):null);
  const form=el('form',{'data-testid':'application-form'},el('div',{class:'grid'},fields.map(([name,title])=>{
    const area=name==='businessDescription'||name==='loanPurpose';
    const node=field(name,title,initial[name],{area,required:true,...(['requestedAmount','businessAgeMonths','termMonths'].includes(name)?{inputmode:name==='requestedAmount'?'decimal':'numeric'}:{})});
    if(area)node.className='wide'; return node;
  })));
  const persist=()=>writeDraft(key,{...values(form),expectedDataVersion:expected});
  form.addEventListener('input',persist);
  if(application){
    form.prepend(text('Версия на сервере: '+raw(application.dataVersion)+'. Содержательная правка создаёт новую версию; прежние сведения и отчёты остаются в истории.'));
    if(expected!==raw(application.dataVersion))form.append(el('div',{class:'info'},text('Форма основана на версии '+expected+'. Текущие серверные сведения показаны выше. Сравните их с вашим вводом.'),button('Использовать текущую версию для повторения',e=>{expected=raw(application.dataVersion);persist();e.currentTarget.parentElement.replaceChildren(text('Вы выбрали текущую версию '+expected+'. Нажмите «Сохранить изменения», чтобы отправить правку.'));},{id:'accept-current-version',class:'secondary'})));
  }
  const actions=el('div',{class:'row'});
  if(!application)actions.append(button('Подставить учебный пример',()=>{
    fields.forEach(([name])=>form.elements.namedItem(name).value=DEMO[name]);persist();
    env.notice('Пример только заполнил форму. Создайте заявку, затем начните уточнение. Для DEMO ответьте «Источник: бизнес.», после сводки измените выручку на 1500000, расходы на 1000000, обязательства — «Явно отсутствует», источник — «Доход бизнеса».');
  },{id:'fill-demo',class:'secondary',disabled:env.mode!=='DEMO'}));
  actions.append(el('button',{type:'submit',id:application?'save-application':'create-application'},application?'Сохранить изменения':'Создать заявку'));
  form.append(actions);
  form.addEventListener('submit',async e=>{
    e.preventDefault();persist();
    try {
      const v=values(form),body={...v,businessAgeMonths:integer(v.businessAgeMonths),requestedAmount:decimal(v.requestedAmount),termMonths:integer(v.termMonths)};
      if(application)body.expectedDataVersion=integer(expected);
      await env.command({method:application?'PUT':'POST',url:'/api/applications'+(application?'/'+application.id:''),body,context:{kind:application?'edit':'create',app:application?.id,slot:key,draft:key,baseVersion:expected,label:application?'Сохранение заявки':'Создание заявки'}},form);
    } catch(error){env.error(error,form);}
  });return form;
}
export async function home(env) {
  const root=el('div',{},el('h1',{},'Заявка на развитие бизнеса'),el('p',{class:'muted'},'Сведения → уточнение → ваше подтверждение → рекомендация → рассмотрение менеджером'),card(el('h2',{},'Новая заявка'),productView(env.product),applicationForm(env)));
  const open=el('form',{},field('applicationId','Открыть по ID','',{required:true}),el('button',{type:'submit',id:'open-application'},'Открыть заявку'));
  open.addEventListener('submit',async e=>{e.preventDefault();const id=open.elements.applicationId.value.trim();try{const a=await get('/api/applications/'+encodeURIComponent(id));remember(a.id);location.hash=route(a.id);}catch(error){env.error(error,open);}});
  root.append(card(el('h2',{},'Открыть по ID'),open));
  const history=card(el('h2',{},'Заявки этого браузера'),text('Локальная история известных ID, а не полный список базы данных. Статус читается с сервера.'));
  const ids=knownIds();
  if(!ids.length)history.append(el('p',{class:'empty'},'Здесь появятся созданные и открытые заявки.'));
  const entries=await Promise.all(ids.map(async id=>{try{const a=await get('/api/applications/'+id);return el('div',{class:'history'},link(a.businessName,route(id)),text(money(a.requestedAmount)+' · версия '+raw(a.dataVersion)));}catch{return el('div',{class:'history'},link(id,route(id)),text('Не удалось прочитать состояние.'));}}));
  history.append(...entries);root.append(history);return root;
}
function factsForm(env, app, attempt) {
  const key='facts.'+attempt.attemptId;
  const saved=readDraft(key);
  const form=el('form',{'data-testid':'facts-form'});
  for(const [name,title] of Object.entries(names)) {
    const proposal=attempt.facts[name],data=saved?.[name] || {state:proposal.state,value:raw(proposal.value),period:proposal.period || 'MONTH',conflictDescription:proposal.conflictDescription || '',selected:proposal.candidates.map((_,i)=>i)};
    const textFact=name==='repaymentSource';
    const states=['KNOWN','UNKNOWN',...(['existingObligationPayments','repaymentSource'].includes(name)?['NONE']:[]),'CONFLICT'];
    const block=el('fieldset',{class:'fact','data-fact':name},el('legend',{},title),field(name+'-state','Состояние',data.state,{options:states.map(v=>[v,label(v)])}),field(name+'-value',textFact?'Значение':'Значение, RUB (точка для копеек)',data.value,{area:textFact,inputmode:textFact?'text':'decimal'}));
    if(!textFact)block.append(field(name+'-period','Период',data.period,{options:(name==='monthlyRevenue'?['MONTH']:['MONTH','YEAR']).map(v=>[v,label(v)])}));
    block.append(field(name+'-conflict','Пояснение противоречия',data.conflictDescription,{area:true,maxlength:512}),el('span',{'data-error':name,class:'field-error'}));
    const refs=el('details',{},el('summary',{},'Исходные свидетельства: '+proposal.candidates.length));
    proposal.candidates.forEach((c,i)=>refs.append(el('label',{class:'evidence'},el('input',{type:'checkbox',name:name+'-candidate',value:String(i),checked:data.selected.includes(i)}),'Оставить свидетельство '+(i+1),evidence([c]))));
    block.append(refs);
    function update(){
      const state=form.elements.namedItem(name+'-state').value;
      const value=form.elements.namedItem(name+'-value');value.disabled=state!=='KNOWN';value.parentElement.hidden=state!=='KNOWN';
      if(!textFact){const period=form.elements.namedItem(name+'-period');period.disabled=state!=='KNOWN';period.parentElement.hidden=state!=='KNOWN';}
      const conflict=form.elements.namedItem(name+'-conflict');conflict.disabled=state!=='CONFLICT';conflict.parentElement.hidden=state!=='CONFLICT';
    }
    form.append(block);form.elements.namedItem(name+'-state').addEventListener('change',update);update();
  }
  function data(){const result={};for(const name of Object.keys(names))result[name]={state:form.elements.namedItem(name+'-state').value,value:form.elements.namedItem(name+'-value').value,period:name==='repaymentSource'?null:form.elements.namedItem(name+'-period').value,conflictDescription:form.elements.namedItem(name+'-conflict').value,selected:[...form.querySelectorAll('input[name="'+name+'-candidate"]:checked')].map(n=>integer(n.value))};return result;}
  form.addEventListener('input',()=>writeDraft(key,data()));form.addEventListener('change',()=>writeDraft(key,data()));
  form.append(text('Неизвестно не означает ноль. Периоды и валюта не пересчитываются. Сервер проверяет сведения и сам фиксирует ваши правки.'),el('button',{type:'submit',id:'confirm-facts'},'Подтвердить сведения'));
  form.addEventListener('submit',async e=>{e.preventDefault();const input=data();writeDraft(key,input);try{
    const facts=clone(attempt.facts);
    for(const [name,d] of Object.entries(input)) {
      const f=facts[name];f.state=d.state;f.value=d.state==='KNOWN'?(name==='repaymentSource'?d.value:decimal(d.value)):null;
      if(name!=='repaymentSource')f.period=d.state==='KNOWN'?d.period:null;
      f.conflictDescription=d.state==='CONFLICT'?d.conflictDescription:null;
      f.candidates=d.selected.map(i=>clone(attempt.facts[name].candidates[i]));
    }
    await env.command({url:'/api/applications/'+app.id+'/fact-attempts/'+attempt.attemptId+'/confirmations',body:{expectedDataVersion:app.dataVersion,facts},context:{kind:'confirm',app:app.id,attempt:attempt.attemptId,slot:key,draft:key,label:'Подтверждение сведений'}},form);
  }catch(error){env.error(error,form);}});return form;
}
export async function application(env, id, query) {
  const base='/api/applications/'+encodeURIComponent(id);
  const [app,attempts,analyses]=await Promise.all([get(base),get(base+'/fact-attempts'),get(base+'/analyses')]);
  try{remember(app.id);}catch{env.notice('ID не удалось добавить в историю браузера. Ссылка на заявку остаётся доступна.');}
  const chosenAttempt=attempts.find(a=>a.attemptId===query.get('attempt')) || (!query.has('attempt')?attempts.at(-1):null);
  const chosenReport=analyses.find(a=>a.operationId===query.get('report')) || (!query.has('report')?analyses.at(-1):null);
  // Persist default selection into the route without triggering another render.
  if(!query.has('attempt')&&chosenAttempt)query.set('attempt',chosenAttempt.attemptId);
  if(!query.has('report')&&chosenReport)query.set('report',chosenReport.operationId);
  env.canonical(route(id,query.get('attempt'),query.get('report')));
  const root=el('div',{},link('← Заявки', '#/entrepreneur'),el('div',{class:'row between'},el('h1',{},app.businessName),button('Обновить данные',env.refresh,{class:'secondary',id:'refresh-application'})),el('p',{class:'id'},'ID '+app.id+' · версия '+raw(app.dataVersion)),card(el('h2',{},'Текущие сведения на сервере'),applicationView(app),el('details',{},el('summary',{},'Редактировать заявку'),applicationForm(env,app))));
  const attemptSection=card(el('h2',{},'Уточнение сведений'));
  attemptSection.append(el('div',{class:'row'},button('Начать новое уточнение',()=>env.command({url:base+'/fact-attempts',body:{dataVersion:app.dataVersion},context:{kind:'attempt',app:id,slot:'attempt.'+id,label:'Создание попытки'}},attemptSection),{id:'start-attempt',disabled:app.aiStatus==='RUNNING'}),text('Создание попытки не вызывает AI. Обработка — отдельной кнопкой.')));
  if(attempts.length){const choose=field('attempt-select','Выбранная попытка',chosenAttempt?.attemptId || '',{options:[['','Выберите попытку'],...attempts.map(a=>[a.attemptId,'Версия '+raw(a.dataVersion)+' · '+label(a.state)+' · '+date(a.createdAt)+' · '+a.attemptId])]});choose.querySelector('select').addEventListener('change',e=>location.hash=route(id,e.target.value,chosenReport?.operationId));attemptSection.append(choose);}
  if(chosenAttempt){const a=chosenAttempt,current=integer(a.dataVersion)===integer(app.dataVersion)&&a.state!=='SUPERSEDED';
    const running=a.operations.some(o=>o.status==='RUNNING');
    attemptSection.append(badge(a.state),text('Принято ответов: '+raw(a.completedRounds)+' из 5 · обработано: '+raw(a.processedRounds)+' · версия '+raw(a.dataVersion)),dialogue(a));
    const last=a.operations.at(-1);
    if(last?.status==='FAILED')attemptSection.append(el('div',{class:'error-box',role:'alert'},'Техническая ошибка обработки: '+last.error?.code+'. Сохранённые ответы не потеряны. Это не отказ по кредиту. Для новой попытки обработки нажмите кнопку ниже.'));
    if(!current)attemptSection.append(el('p',{class:'info'},'Историческая версия: материалы доступны для чтения.'));
    if(a.state==='COLLECTING'){
      attemptSection.append(text(integer(a.completedRounds)>integer(a.processedRounds)?'Ответ уже сохранён. Теперь обработайте его: AI ещё не включил его в сводку.':'Получите вопрос или сводку по сохранённым сведениям.'),button(running?'Обработка выполняется…':'Обработать сведения / следующий вопрос',()=>env.command({url:base+'/fact-attempts/'+a.attemptId+'/advance',body:{expectedDataVersion:a.dataVersion},context:{kind:'advance',app:id,attempt:a.attemptId,slot:'advance.'+a.attemptId,label:'Обработка уточнения',ai:true}},attemptSection),{id:'advance-attempt',disabled:!current||running||!env.mode}));
    }
    const unanswered=a.dialogue.find(d=>!d.answer);
    if(current&&a.state==='AWAITING_ANSWER'&&unanswered){
      const key='answer.'+a.attemptId+'.'+raw(unanswered.question.round),answerForm=el('form',{},field('answer','Ваш ответ',readDraft(key)?.answer || '',{area:true,required:true,maxlength:10000}),el('button',{type:'submit',id:'save-answer'},'Сохранить ответ'));
      answerForm.addEventListener('input',()=>writeDraft(key,values(answerForm)));
      answerForm.addEventListener('submit',e=>{e.preventDefault();env.command({url:base+'/fact-attempts/'+a.attemptId+'/answers',body:{round:unanswered.question.round,questionId:unanswered.question.questionId,answer:answerForm.elements.answer.value},context:{kind:'answer',app:id,attempt:a.attemptId,slot:key,draft:key,label:'Сохранение ответа'}},answerForm);});attemptSection.append(answerForm);
    }
    if(a.operations.length)attemptSection.append(el('details',{},el('summary',{},'История обработки'),a.operations.map(o=>el('div',{class:'history'},badge(o.status),text('Ответов в обработке: '+raw(o.expectedRound)+' · '+date(o.createdAt)),o.error?el('p',{class:'error'},'Техническая ошибка '+o.error.code+'. Раунд не израсходован обработкой; это не отказ по кредиту.'):null,el('p',{class:'id'},o.operationId)))));
    if(a.facts)attemptSection.append(el('details',{},el('summary',{},'Исходное предложение AI'+(a.state==='COLLECTING'?' — ещё не актуализировано':'')),factsView(a.facts)));
    if(current&&a.state==='SUMMARY_READY'&&integer(a.completedRounds)===integer(a.processedRounds))attemptSection.append(el('h3',{},'Проверьте и исправьте сведения'),factsForm(env,app,a));
    if(a.confirmationId){const context=await get(base+'/fact-attempts/'+a.attemptId+'/confirmations'),currentNode=context.nodes.at(-1),c=await get(base+'/fact-attempts/'+a.attemptId+'/confirmations/'+context.currentConfirmationId);if(!currentNode.analysisLaunch.capability.supported)attemptSection.append(el('p',{class:'info'},'Для этих сведений нет подготовленного учебного анализа. Подтверждение сохранено; результат не подменяется.'));if(context.nodes.length>1&&!currentNode.analyses.some(o=>o.status==='SUCCEEDED'))attemptSection.append(text('Исправления подтверждены. Нового успешного анализа ещё нет.')); attemptSection.append(el('h3',{},'Неизменяемое подтверждение'),text('Подтверждение '+c.confirmationId+' · версия '+raw(c.dataVersion)),factsView(c.facts),button('Получить рекомендацию',()=>env.command({url:base+'/analyses',body:{expectedDataVersion:c.dataVersion,confirmationId:c.confirmationId,expectedProductVersion:env.product.productVersion},context:{kind:'analysis',app:id,attempt:a.attemptId,slot:'analysis.'+c.confirmationId+'.'+env.product?.productVersion,label:'Получение рекомендации',ai:true}},attemptSection),{id:'start-analysis',disabled:!current||!env.mode||!env.product||!currentNode.analysisLaunch.available}));}
  }else attemptSection.append(text(attempts.length?'Выбранная попытка не найдена. Выберите доступную.':'Уточнений пока нет. Начните попытку, затем запросите обработку.'));
  root.append(attemptSection);
  const reports=card(el('h2',{},'Сохранённые анализы'));
  if(analyses.length){const select=field('report-select','Выбранный анализ',chosenReport?.operationId || '',{options:[['','Выберите анализ'],...analyses.map(a=>[a.operationId,'Версия '+raw(a.dataVersion)+' · '+label(a.status)+' · '+a.loanTerms.productVersion+' · подтверждение '+a.confirmationId+' · '+date(a.createdAt)])]});select.querySelector('select').addEventListener('change',e=>location.hash=route(id,chosenAttempt?.attemptId,e.target.value));reports.append(select,analysisView(chosenReport));if(chosenReport?.status==='SUCCEEDED')reports.append(link('Материалы менеджера', '#/manager/'+id+'/'+chosenReport.operationId));}else reports.append(el('p',{class:'empty'},'После подтверждения явно запросите рекомендацию.'));
  root.append(reports);return root;
}
